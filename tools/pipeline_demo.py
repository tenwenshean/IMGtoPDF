"""
Desktop mirror of the Android scan pipeline (app/src/main/java/.../imaging/*.kt).
Same algorithms and constants: page detection -> perspective warp -> blur score ->
Richardson-Lucy unblur -> illumination flattening -> filters.

Usage:
  py tools/pipeline_demo.py                 # makes a synthetic blurry phone photo and processes it
  py tools/pipeline_demo.py path/to/photo.jpg
Outputs go to demo/.
"""
import os
import sys

import cv2
import numpy as np
from PIL import Image, ImageDraw, ImageFont

ROOT = os.path.dirname(os.path.dirname(os.path.abspath(__file__)))
OUT = os.path.join(ROOT, "demo")
TARGET_LONG_SIDE = 2400.0


# ---------------------------------------------------------------- QuadDetector.kt
def order(pts):
    pts = np.asarray(pts, dtype=np.float64).reshape(4, 2)
    s = pts.sum(1)
    d = pts[:, 1] - pts[:, 0]
    return np.array([pts[s.argmin()], pts[d.argmin()], pts[s.argmax()], pts[d.argmax()]], dtype=np.float32)


def is_convex(q):
    sign = 0
    for i in range(4):
        a, b, c = q[i], q[(i + 1) % 4], q[(i + 2) % 4]
        cross = (b[0] - a[0]) * (c[1] - b[1]) - (b[1] - a[1]) * (c[0] - b[0])
        s = 1 if cross > 0 else -1 if cross < 0 else 0
        if s == 0:
            return False
        if sign == 0:
            sign = s
        elif s != sign:
            return False
    return True


def find_quad(binary, area, min_frac):
    contours, _ = cv2.findContours(binary.copy(), cv2.RETR_LIST, cv2.CHAIN_APPROX_SIMPLE)
    hulls = []
    for c in contours:
        if len(c) < 4:
            continue
        h = cv2.convexHull(c)
        hulls.append((h, cv2.contourArea(h)))
    hulls.sort(key=lambda t: -t[1])
    for h, a in hulls[:8]:
        if a < area * min_frac:
            break
        if a > area * 0.98:
            continue
        peri = cv2.arcLength(h, True)
        for eps in (0.02, 0.03, 0.045, 0.06):
            approx = cv2.approxPolyDP(h, eps * peri, True)
            if len(approx) == 4:
                q = order(approx.reshape(4, 2))
                if is_convex(q):
                    return q
            if len(approx) < 4:
                break
    return None


def detect(gray, min_frac=0.12):
    scale = min(1.0, 500.0 / max(gray.shape))
    small = cv2.resize(gray, None, fx=scale, fy=scale, interpolation=cv2.INTER_AREA) if scale < 1 else gray.copy()
    small = cv2.GaussianBlur(small, (5, 5), 0)
    area = small.size
    mean = small.mean()
    k3 = cv2.getStructuringElement(cv2.MORPH_RECT, (3, 3))
    for p in range(4):
        if p == 0:
            e = cv2.Canny(small, max(10, 0.5 * mean), min(255, 1.25 * mean))
        elif p == 1:
            e = cv2.Canny(small, 25, 75)
        elif p == 2:
            _, e = cv2.threshold(small, 0, 255, cv2.THRESH_BINARY + cv2.THRESH_OTSU)
        else:
            e = cv2.morphologyEx(small, cv2.MORPH_GRADIENT, cv2.getStructuringElement(cv2.MORPH_ELLIPSE, (5, 5)))
            _, e = cv2.threshold(e, 0, 255, cv2.THRESH_BINARY + cv2.THRESH_OTSU)
        if p < 2:
            e = cv2.dilate(e, k3)
            e = cv2.morphologyEx(e, cv2.MORPH_CLOSE, k3)
        q = find_quad(e, area, min_frac)
        if q is not None:
            return q / scale
    return None


# ---------------------------------------------------------------- DocProcessor.kt
def warp(src, q):
    tl, tr, br, bl = q
    w = max(np.hypot(*(tr - tl)), np.hypot(*(br - bl)))
    h = max(np.hypot(*(bl - tl)), np.hypot(*(br - tr)))
    dst = np.array([[0, 0], [w - 1, 0], [w - 1, h - 1], [0, h - 1]], dtype=np.float32)
    m = cv2.getPerspectiveTransform(q.astype(np.float32), dst)
    return cv2.warpPerspective(src, m, (int(max(w, 8)), int(max(h, 8))), flags=cv2.INTER_CUBIC, borderMode=cv2.BORDER_REPLICATE)


def laplacian_variance(gray):
    return cv2.Laplacian(gray, cv2.CV_64F).std() ** 2


def blur_score(img):
    g = cv2.cvtColor(img, cv2.COLOR_RGB2GRAY) if img.ndim == 3 else img
    s = 1200.0 / max(g.shape)
    g = cv2.resize(g, None, fx=s, fy=s, interpolation=cv2.INTER_AREA if s < 1 else cv2.INTER_LINEAR)
    return laplacian_variance(g)


def sigma_for_score(score):
    if score < 40: return 2.0
    if score < 90: return 1.6
    if score < 180: return 1.2
    if score < 400: return 0.9
    return 0.6


def richardson_lucy(y8, sigma, iters):
    obs = y8.astype(np.float32) / 255.0 + 0.01
    est = obs.copy()
    for _ in range(iters):
        conv = np.maximum(cv2.GaussianBlur(est, (0, 0), sigma), 1e-4)
        ratio = cv2.GaussianBlur(obs / conv, (0, 0), sigma)
        est *= ratio
    return np.clip((est - 0.01) * 255.0, 0, 255).astype(np.uint8)


def unsharp(m, sigma, amount):
    blur = cv2.GaussianBlur(m, (0, 0), sigma)
    return cv2.addWeighted(m, 1 + amount, blur, -amount, 0)


def deblur_rgb(rgb, sigma):
    ycc = cv2.cvtColor(rgb, cv2.COLOR_RGB2YCrCb)
    y, cr, cb = cv2.split(ycc)
    iters = 14 if sigma > 3.0 else 10
    y = richardson_lucy(y, sigma, iters)
    y = unsharp(y, 1.0 * max(1.0, sigma / 2), 0.6)
    return cv2.cvtColor(cv2.merge([y, cr, cb]), cv2.COLOR_YCrCb2RGB)


def prepare(rgb, q, deblur=True):
    page = warp(rgb, q)
    score = blur_score(page)
    up = min(2.5, TARGET_LONG_SIDE / max(page.shape[:2]))
    if up > 1.05 or up < 0.95:
        page = cv2.resize(page, None, fx=up, fy=up, interpolation=cv2.INTER_CUBIC if up > 1 else cv2.INTER_AREA)
    sigma = 0.0
    if deblur:
        sigma = sigma_for_score(score) * max(page.shape[:2]) / 1200.0
        page = deblur_rgb(page, sigma)
    return page, score, sigma


def flatten_illumination(ch):
    small = cv2.resize(ch, None, fx=0.25, fy=0.25, interpolation=cv2.INTER_AREA)
    k = max(small.shape) // 50
    if k % 2 == 0: k += 1
    k = int(np.clip(k, 5, 41))
    small = cv2.dilate(small, cv2.getStructuringElement(cv2.MORPH_ELLIPSE, (k, k)))
    small = cv2.medianBlur(small, min(2 * k + 1, 81))
    small = cv2.GaussianBlur(small, (0, 0), k / 2.0)
    bg = cv2.resize(small, (ch.shape[1], ch.shape[0]), interpolation=cv2.INTER_LINEAR)
    return cv2.divide(ch, bg, scale=255)


def levels_lut(lo, hi, gamma):
    t = np.clip((np.arange(256) - lo) / float(hi - lo), 0, 1)
    return (t ** gamma * 255).astype(np.uint8)


def apply_filter(prep, mode):
    if mode == "ORIGINAL":
        return prep.copy()
    if mode == "MAGIC":
        out = cv2.merge([flatten_illumination(c) for c in cv2.split(prep)])
        return cv2.LUT(out, levels_lut(45, 228, 1.35))
    g = cv2.cvtColor(prep, cv2.COLOR_RGB2GRAY)
    flat = flatten_illumination(g)
    if mode == "GRAY":
        return cv2.LUT(flat, levels_lut(40, 230, 1.4))
    block = max(flat.shape) // 60
    if block % 2 == 0: block += 1
    block = max(block, 15)
    bw = cv2.adaptiveThreshold(flat, 255, cv2.ADAPTIVE_THRESH_GAUSSIAN_C, cv2.THRESH_BINARY, block, 14)
    return cv2.GaussianBlur(bw, (0, 0), 0.7)


# ---------------------------------------------------------------- synthetic test photo
def font(size, bold=False):
    for name in (("arialbd.ttf" if bold else "arial.ttf"), "DejaVuSans.ttf"):
        try:
            return ImageFont.truetype(os.path.join("C:/Windows/Fonts", name), size)
        except OSError:
            pass
    return ImageFont.load_default()


def make_document():
    W, H = 1240, 1754  # A4 @150dpi
    img = Image.new("RGB", (W, H), (250, 249, 245))
    d = ImageDraw.Draw(img)
    d.text((100, 110), "INVOICE  #2026-1142", font=font(54, True), fill=(20, 20, 30))
    d.text((100, 190), "Northwind Supply Co.  ·  12 Harbour Road  ·  Penang", font=font(26), fill=(70, 70, 80))
    d.rectangle((100, 250, W - 100, 254), fill=(30, 94, 255))
    body = [
        "Bill to: Mirai Studio, Level 3, 88 Jalan Ampang, Kuala Lumpur",
        "Date: 2 December 2026        Due: 16 December 2026",
        "",
        "Description                                 Qty      Unit       Amount",
        "Document scanning service (A4)             120      0.50        60.00",
        "OCR text extraction                         120      0.25        30.00",
        "PDF assembly and indexing                     4      5.00        20.00",
        "Archival boxes, acid free                     6      3.75        22.50",
        "",
        "                                              Subtotal          132.50",
        "                                              Tax (6%)            7.95",
        "                                              TOTAL             140.45",
        "",
        "Payment terms: 14 days. Please quote the invoice number on transfer.",
        "Thank you for your business! Questions? support@northwind.example",
    ]
    f = font(27)
    y = 300
    for line in body:
        d.text((100, y), line, font=f, fill=(25, 25, 30))
        y += 52
    # paragraph text
    para = ("The quick brown fox jumps over the lazy dog. Scanned pages are flattened, "
            "unblurred and cleaned so that the final PDF looks like it was printed "
            "directly from a computer, with an invisible OCR text layer for search.")
    words, line, y = para.split(), "", y + 30
    for w in words:
        t = (line + " " + w).strip()
        if d.textlength(t, font=font(24)) > W - 200:
            d.text((100, y), line, font=font(24), fill=(40, 40, 45)); y += 40; line = w
        else:
            line = t
    d.text((100, y), line, font=font(24), fill=(40, 40, 45))
    d.rectangle((W - 360, H - 260, W - 100, H - 150), outline=(200, 40, 40), width=5)
    d.text((W - 335, H - 232), "PAID", font=font(56, True), fill=(200, 40, 40))
    return np.array(img)


def make_phone_photo(doc):
    rng = np.random.default_rng(7)
    H, W = 3000, 2250  # 4:3 portrait phone capture
    # wooden-ish desk background
    base = np.zeros((H, W, 3), np.float32)
    xs = np.linspace(0, 40, W)
    grain = (np.sin(xs[None, :] + 3 * np.sin(np.linspace(0, 6, H))[:, None]) * 0.5 + 0.5)
    base[..., 0] = 120 + 35 * grain
    base[..., 1] = 82 + 25 * grain
    base[..., 2] = 52 + 15 * grain
    base += rng.normal(0, 6, base.shape)
    dh, dw = doc.shape[:2]
    src = np.float32([[0, 0], [dw, 0], [dw, dh], [0, dh]])
    dst = np.float32([[430, 420], [1900, 560], [1980, 2620], [250, 2480]])
    m = cv2.getPerspectiveTransform(src, dst)
    paper = cv2.warpPerspective(doc.astype(np.float32), m, (W, H))
    mask = cv2.warpPerspective(np.ones((dh, dw), np.float32), m, (W, H))[..., None]
    photo = base * (1 - mask) + paper * mask
    # uneven lighting + a hand/phone shadow
    yy, xx = np.mgrid[0:H, 0:W].astype(np.float32)
    light = 0.78 + 0.25 * (xx / W) - 0.12 * (yy / H)
    shadow = 1 - 0.38 * np.exp(-(((xx - 600) / 520) ** 2 + ((yy - 2350) / 650) ** 2))
    photo *= (light * shadow)[..., None]
    photo *= np.array([1.0, 0.97, 0.88])  # warm indoor colour cast
    # camera blur (slight defocus + motion) and sensor noise
    photo = cv2.GaussianBlur(photo, (0, 0), 2.6)
    k = np.zeros((9, 9), np.float32); k[4, :] = 1 / 9
    photo = cv2.filter2D(photo, -1, k)
    photo += rng.normal(0, 3.5, photo.shape)
    photo = np.clip(photo, 0, 255).astype(np.uint8)
    ok, jpg = cv2.imencode(".jpg", cv2.cvtColor(photo, cv2.COLOR_RGB2BGR), [cv2.IMWRITE_JPEG_QUALITY, 82])
    return cv2.cvtColor(cv2.imdecode(jpg, cv2.IMREAD_COLOR), cv2.COLOR_BGR2RGB)


# ---------------------------------------------------------------- demo
def save(name, rgb):
    path = os.path.join(OUT, name)
    if rgb.ndim == 2:
        cv2.imwrite(path, rgb)
    else:
        cv2.imwrite(path, cv2.cvtColor(rgb, cv2.COLOR_RGB2BGR))
    return path


def label(img, text):
    img = img if img.ndim == 3 else cv2.cvtColor(img, cv2.COLOR_GRAY2RGB)
    bar = np.full((70, img.shape[1], 3), 24, np.uint8)
    cv2.putText(bar, text, (18, 48), cv2.FONT_HERSHEY_SIMPLEX, 1.25, (255, 255, 255), 2, cv2.LINE_AA)
    return np.vstack([bar, img])


def fit_h(img, h):
    s = h / img.shape[0]
    return cv2.resize(img, (int(img.shape[1] * s), h), interpolation=cv2.INTER_AREA)


def main():
    os.makedirs(OUT, exist_ok=True)
    if len(sys.argv) > 1:
        rgb = cv2.cvtColor(cv2.imread(sys.argv[1]), cv2.COLOR_BGR2RGB)
    else:
        rgb = make_phone_photo(make_document())
    long = max(rgb.shape[:2])
    if long > 3000:
        s = 3000 / long
        rgb = cv2.resize(rgb, None, fx=s, fy=s, interpolation=cv2.INTER_AREA)
    save("0_input_photo.jpg", rgb)

    gray = cv2.cvtColor(rgb, cv2.COLOR_RGB2GRAY)
    q = detect(gray)
    print("detected quad:", None if q is None else q.round(1).tolist())
    if q is None:
        h, w = gray.shape
        q = np.float32([[w * .04, h * .04], [w * .96, h * .04], [w * .96, h * .96], [w * .04, h * .96]])

    viz = rgb.copy()
    cv2.polylines(viz, [q.astype(np.int32)], True, (30, 144, 255), 12, cv2.LINE_AA)
    for p in q:
        cv2.circle(viz, tuple(int(v) for v in p), 30, (255, 255, 255), -1, cv2.LINE_AA)
        cv2.circle(viz, tuple(int(v) for v in p), 30, (30, 144, 255), 8, cv2.LINE_AA)
    save("1_detected_box.jpg", viz)

    flat_only, score, _ = prepare(rgb, q, deblur=False)
    prep, _, sigma = prepare(rgb, q, deblur=True)
    print(f"blur score {score:.1f} -> unblur sigma {sigma:.2f}px at {prep.shape[1]}x{prep.shape[0]}")

    magic_noblur = apply_filter(flat_only, "MAGIC")
    results = {m: apply_filter(prep, m) for m in ("ORIGINAL", "MAGIC", "GRAY", "BW")}
    for m, img in results.items():
        save(f"2_{m.lower()}.jpg", img)

    H = 1100
    row = np.hstack([
        label(fit_h(rgb, H), "1. Phone photo (blurry, shadow)"),
        np.full((H + 70, 20, 3), 255, np.uint8),
        label(fit_h(viz, H), "2. Auto-detected box"),
        np.full((H + 70, 20, 3), 255, np.uint8),
        label(fit_h(results["MAGIC"], H), "3. Magic clean + unblur"),
        np.full((H + 70, 20, 3), 255, np.uint8),
        label(fit_h(cv2.cvtColor(results["BW"], cv2.COLOR_GRAY2RGB), H), "4. B&W text"),
    ])
    save("demo_overview.jpg", row)

    # close-up: same region before vs after unblur
    ph, pw = prep.shape[:2]
    y0, y1, x0, x1 = int(ph * .17), int(ph * .33), int(pw * .07), int(pw * .62)
    before = apply_filter(flat_only, "ORIGINAL")[y0:y1, x0:x1]
    mid = magic_noblur[y0:y1, x0:x1]
    after = results["MAGIC"][y0:y1, x0:x1]
    zoom = np.vstack([
        label(before, "Flattened only (no clean-up, no unblur)"),
        label(mid, "Magic clean, unblur OFF"),
        label(after, "Magic clean + unblur ON (Richardson-Lucy)"),
    ])
    save("demo_closeup.jpg", zoom)
    print("wrote", OUT)


if __name__ == "__main__":
    main()

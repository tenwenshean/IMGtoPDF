# How it works

Everything runs on the phone. Here's what happens from the camera to the PDF.

```
Camera frame ─► Page detection ─► (you adjust corners) ─► Perspective warp
   ─► Blur measure ─► Unblur (Richardson–Lucy) ─► Illumination flattening ─► Filter
   ─► OCR (ML Kit) ─► Searchable PDF
```

## 1. Live page detection: `imaging/QuadDetector.kt`

About 10 times a second, the camera's grayscale frame is shrunk to 500 px and searched for the page outline. Each pass builds an edge map in a different way, until one of them finds a page:

1. Canny edges with thresholds that adapt to the scene's brightness
2. Canny edges with fixed thresholds
3. Otsu threshold (separates bright paper from a dark background)
4. Morphological gradient (for low-contrast backgrounds)

For each edge map, the app takes the convex hull of the largest shapes and simplifies it to a polygon. The first hull that becomes a convex 4-corner shape covering more than 12% of the frame is the page. The corners are then ordered top-left, top-right, bottom-right, bottom-left.

The camera screen smooths the box between frames. It turns green once the corners have moved less than 2% of the screen diagonal for several frames in a row. Blur is checked live with the **variance of the Laplacian**: a low value means few sharp edges, so the image is blurry.

## 2. Perspective correction: `DocProcessor.warp`

The 4 corners are mapped onto a rectangle whose width and height are the longest opposite edges. A homography (`getPerspectiveTransform` + `warpPerspective`, bicubic) flattens the page. Small captures are then upscaled so the long side is about 2400 px, which gives the OCR and filters enough pixels per letter.

## 3. Unblur: `DocProcessor.deblurRgb`

1. **Measure:** the Laplacian variance is computed at a fixed 1200 px size, so scores can be compared between photos.
2. **Estimate:** the score is mapped to a Gaussian blur radius (σ): a very blurry photo gets a larger σ, and a sharp one gets a light σ for crisping.
3. **Deconvolve:** **Richardson–Lucy deconvolution** runs for 10–14 rounds on the brightness channel only. Each round re-blurs the current estimate, compares it with the photo, and corrects the estimate where they differ. Unlike a sharpen filter, this reverses the blur model, so edges come back without thick halos. Working only on brightness avoids colour fringes.
4. **Finish:** a light unsharp mask adds final crispness.

![Unblur close-up](images/unblur-closeup.jpg)

## 4. The "printed" look: `DocProcessor.flattenIllumination`

To make a photo look computer-generated, the app estimates the **paper's background** and divides it out:

1. Shrink the page to ¼ size, then *dilate* it, which erases the dark text and leaves only the paper.
2. Apply a median blur and a Gaussian blur, which give a smooth map of the lighting, shadows included.
3. `page / background × 255` gives an evenly lit page with pure white paper.
4. A levels curve maps light grey to white and darkens the ink.

The filters build on this:

| Filter | Steps |
|---|---|
| Magic clean | Flatten each colour channel, then apply levels. Colour is kept. |
| Grayscale | Flatten the grey channel, then apply levels. |
| B&W text | Flatten, then an adaptive Gaussian threshold, then slight anti-aliasing. |
| Original | Warp and unblur only. |

## 5. OCR: `ocr/OcrEngine.kt`

The app uses **Google ML Kit Text Recognition v2**, a pre-trained neural network bundled inside the APK. It runs offline and returns each line of text with its bounding box in page pixels.

## 6. Searchable PDF: `pdf/PdfBuilder.kt`

The app writes the PDF directly rather than through Android's `PdfDocument`, for two reasons:

- **Small files:** each page's JPEG is embedded as is (`/DCTDecode`), with no re-encoding and no lossless bloat.
- **Invisible OCR layer:** each OCR line is drawn in Helvetica with **text render mode 3** (invisible), scaled to sit exactly over the words in the image. PDF viewers can then search, highlight and copy the text.

Page width is A4 (595 pt), and the height follows the page's aspect ratio.

*Digital re-typeset* mode leaves out the image and draws the OCR text in visible black (render mode 0), which produces a tiny, fully digital page.

## Tuning without a phone

`tools/pipeline_demo.py` is a line-for-line Python copy of steps 1–4 with the same constants. Change a value there, check the output in `demo/`, then make the same change in `DocProcessor.kt`.

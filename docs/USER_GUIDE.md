# User guide

This guide walks through installing IMGtoPDF Scanner and turning paper into a clean, searchable PDF.

- [1. Install the app](#1-install-the-app)
- [2. The home screen](#2-the-home-screen)
- [3. Scan with the camera](#3-scan-with-the-camera)
- [4. Adjust the crop](#4-adjust-the-crop)
- [5. Review: filters, unblur, rotate, text](#5-review-filters-unblur-rotate-text)
- [6. Import photos from the gallery](#6-import-photos-from-the-gallery)
- [7. Organise pages](#7-organise-pages)
- [8. Export the PDF](#8-export-the-pdf)
- [Tips for the best scans](#tips-for-the-best-scans)
- [FAQ](#faq)

## 1. Install the app

1. Get the APK: **[download it from Google Drive](https://drive.google.com/file/d/1zegGePZCDKKk9wN_R9ls12N-0vU72TZD/view?usp=sharing)** on your phone, or [build it yourself](BUILDING.md).
   - Google Drive may warn that it can't scan the file for viruses because it's large. Tap **Download anyway**.
2. Open the APK on your phone (from **Files** or **Downloads**).
3. When Android asks, allow **Install unknown apps** for the app you opened it with, go back, and tap **Install**.
4. If Play Protect warns you, tap **More details → Install anyway**. This is normal for apps not from the Play Store.
5. Open **IMGtoPDF Scanner** from your app drawer.

## 2. The home screen

<img src="screenshots/01-home-empty.jpg" width="260" alt="Home screen">

The home screen shows the pages of the document you are building. It has three buttons at the bottom:

| Button | What it does |
|---|---|
| **Import** | Pick photos from your gallery. |
| **Scan** | Open the camera. |
| **PDF** | Export all pages as one PDF. This is greyed out until you have a page. |

The **⋮** menu at the top right has **Clear all pages** and **How it works**.

## 3. Scan with the camera

<img src="screenshots/02-camera.jpg" width="260" alt="Camera with green document box">

1. Tap **Scan**. The first time, allow camera access.
2. Put the document on a surface that contrasts with it, such as white paper on a dark table.
3. Hold the phone above the page. A box appears around the document:
   - **Blue box:** page found, keep the phone steady.
   - **Amber box:** *"Hold steady – image looks blurry"*. Move more slowly or add light.
   - **Green box:** *"Ready – tap to capture"*.
4. Press the round **shutter** button.

Top bar options:

- **Flash: Off / Auto / On**: tap to cycle through the modes.
- **Auto: On**: the app captures by itself once the box has been green and steady for about a second, which is handy for many pages in a row.
- **Close**: leave the camera.

The text at the bottom left shows how many pages you have. **Done** returns to the home screen.

## 4. Adjust the crop

<!-- screenshot: docs/screenshots/03-crop.jpg (to add) -->

Right after capturing, you see the photo with the detected page outlined.

1. **Drag a corner** (the large white circles) to move it.
2. **Drag an edge** (the small circles in the middle of each side) to move the whole side.
3. While you drag, a **magnifier** shows the exact spot under your finger. Line the green cross up with the paper's corner.
4. **Full page / Auto detect** switches between the whole photo and the automatically found edges.
5. If the outline turns **red**, the corners cross over each other. Fix them before continuing.
6. Tap **Next**. Tap **Retake** to throw this photo away and shoot again.

## 5. Review: filters, unblur, rotate, text

<img src="screenshots/05-review-sharp.jpg" width="260" alt="Review screen (steady-hand capture)">

The page is now flattened, cleaned and unblurred.

**Filters** (the chips under the image):

| Filter | Best for |
|---|---|
| **Magic clean** (default) | Most documents. White paper, dark text, and colours such as stamps and logos are kept. |
| **Original** | Photos, or when you want the page exactly as captured, just straightened. |
| **Grayscale** | Clean grey pages; smaller and good for printing. |
| **B&W text** | Pure black-and-white text, like a photocopy. Great for plain text pages. |

![Filters compared](images/filters.jpg)

**Other controls:**

- **Unblur** switch: on by default. Turn it off if a page looks over-sharpened.

  | ① Very blurry, Unblur off | ② Same photo, Unblur on | ③ Steady hand |
  |:---:|:---:|:---:|
  | <img src="screenshots/03-review-unblur-off.jpg" width="200"> | <img src="screenshots/04-review-unblur-on.jpg" width="200"> | <img src="screenshots/05-review-sharp.jpg" width="200"> |
  | score 23 | score 23, σ = 4.0 | score 98, σ = 2.4 |

  - **① and ②** are the *same* very blurry photo (blur score 23; the phone moved during capture). With Unblur off (①) the text is smeared. With Unblur on (②) most words and amounts can be read again.
  - **How it works:** the app scores how blurry the photo is (lower = blurrier) and turns that score into an estimate of how far the image was smeared. It then runs **Richardson–Lucy deconvolution**, which repeatedly asks "what sharp image, blurred this much, would look like this photo?" and refines its guess over 10–14 rounds. Because it reverses the blur instead of just sharpening edges, letters come back without thick halos. The grey status line shows the score and the strength used (σ).
  - **③** was taken with a **steady hand**: elbows braced, shutter pressed only after the box turned green. It scores 98, needs only a light Unblur, and comes out clean. **Unblur can rescue a shaky photo, but a steady capture always looks best**, so if a page scores "very blurry", retake it if you can.

- **Rotate**: turns the page 90° each tap.
- **Crop**: goes back to adjust the corners.
- **Text**: shows the text the OCR read, with a **Copy** button.

The grey line above the filters explains what happened, for example *"Capture: slightly blurry (score 120) · unblurred σ=2.4 · 2015×2400 px"*.

**Saving:**

- **Save + scan next**: keeps this page and returns to the camera for the next one.
- **Save + finish**: keeps this page and goes to the home screen.

## 6. Import photos from the gallery

1. On the home screen tap **Import**.
2. Select one or more photos (up to 50 at a time).
3. Each photo is processed automatically: edges detected, flattened, unblurred, cleaned and OCR'd.
4. To fix a page, tap it to open the crop screen.

## 7. Organise pages

<!-- screenshot: docs/screenshots/07-home-pages.jpg (to add) -->

- **Tap** a page to edit its crop, filter or rotation.
- **Long-press** a page for **Move earlier**, **Move later** or **Delete**.
- Each card shows the page number and how many words the OCR found.

## 8. Export the PDF

<img src="screenshots/06-export.jpg" width="260" alt="Export PDF dialog">

1. Tap **PDF**.
2. Type a file name (the default is `Scan_<date>_<time>`).
3. Choose the options:
   - **Searchable text layer (OCR)**, on by default: the PDF looks exactly like your scans, but you can search, select and copy the text.
   - **Digital re-typeset** (experimental): rebuilds each page as plain typed text with no image. It's tiny and fully digital, but the layout is simplified.
4. Tap **Export**.
5. When it finishes, choose **Open** to view the PDF or **Share** to send it to WhatsApp, Gmail, Drive and so on.

<!-- screenshot: docs/screenshots/08-pdf-ready.jpg (to add) -->

**Where the file is saved:**

- Android 10 and newer: `Downloads/IMGtoPDF/<name>.pdf`, so you can see it in the Files app.
- Android 7–9: inside the app's own folder (`Android/data/com.imgtopdf.scanner/files/PDF/`). Use **Share** to save it elsewhere.

## Tips for the best scans

- **Light:** use even daylight or room light. Avoid your own shadow; the app removes soft shadows, but hard ones can hide text.
- **Contrast:** put pages on a darker background so the edges are easy to find.
- **Distance:** fill most of the screen with the page, but leave a little background around all four edges.
- **Hold steady:** wait for the green box. If it stays amber, brace your elbows or turn on **Auto** capture.
- **Glossy paper:** tilt slightly to avoid glare from the flash or ceiling lights.
- **Small text:** move closer and scan half a page at a time if needed.

## FAQ

**Does the app upload my documents?**
No. Edge detection, unblur and OCR all run on your phone, and the app works in airplane mode.

**Why is the APK so big?**
It includes the OpenCV image library and the OCR model, so everything works offline.

**My pages disappeared.**
Pages are kept in memory until you export. If Android closes the app in the background, unsaved pages are lost, so export soon after scanning.

**The OCR text has mistakes.**
Rescan with more light and less blur, or use the **B&W text** filter. OCR currently supports Latin-script languages only.

**Can I select text in the PDF?**
Yes, if *Searchable text layer* was on when you exported. Open the PDF in any viewer, such as Google Drive, Adobe Acrobat or a desktop browser, then search or long-press to select.

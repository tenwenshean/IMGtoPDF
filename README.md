# IMGtoPDF Scanner

An ad-free Android document scanner. Point the camera at a page (or pick photos from your gallery) and get a clean, flat, **searchable PDF**: auto-cropped, unblurred, shadow-free and OCR'd, all on the device with no account, no cloud and no ads.

### [⬇️ Download the APK (Google Drive)](https://drive.google.com/file/d/1zegGePZCDKKk9wN_R9ls12N-0vU72TZD/view?usp=sharing)

Android 7.0 or newer. See [Install the app](docs/USER_GUIDE.md#1-install-the-app) for step-by-step instructions.

![Pipeline: phone photo → detected page → cleaned + unblurred → B&W](docs/images/pipeline-overview.jpg)

## Features

| | |
|---|---|
| **Live document box** | The camera finds the page edges in real time and draws a box around it. Blue = found, amber = too blurry, green = ready. Optional auto-capture. |
| **Adjustable crop** | After capturing, drag the 4 corners (or whole edges) to fit the page exactly. A magnifier shows the pixels under your finger. |
| **Perspective correction** | Photos taken at an angle are flattened into a straight, rectangular page. |
| **Unblur** | Blur is measured on every capture and removed with Richardson–Lucy deconvolution, a real deblurring algorithm rather than a sharpen filter. |
| **"Printed" look** | Shadows, uneven lighting and paper colour are removed, so pages look computer-generated: white paper, crisp ink. |
| **OCR (pre-trained ML)** | Google ML Kit's on-device text recognition model reads the text. It works offline. |
| **Searchable PDF** | The text is stored as an invisible layer under each page image, so you can search, select and copy text in any PDF viewer. |
| **Batch import** | Pick many photos at once; each one is auto-cropped, cleaned and OCR'd. |

### Filters

![Original, Magic clean, Grayscale and B&W filters](docs/images/filters.jpg)

### Unblur, close up

![Same text before and after unblur](docs/images/unblur-closeup.jpg)

> These images come from [`tools/pipeline_demo.py`](tools/pipeline_demo.py), which runs the app's exact image pipeline on a computer-generated blurry "phone photo".

## Screenshots

| Home | Live document box | Review (unblurred) | Export |
|:---:|:---:|:---:|:---:|
| <img src="docs/screenshots/01-home-empty.jpg" width="200"> | <img src="docs/screenshots/02-camera.jpg" width="200"> | <img src="docs/screenshots/05-review-sharp.jpg" width="200"> | <img src="docs/screenshots/06-export.jpg" width="200"> |

### Unblur on a real receipt

| ① Very blurry, Unblur **off** | ② Same photo, Unblur **on** | ③ Steady hand, Unblur on |
|:---:|:---:|:---:|
| <img src="docs/screenshots/03-review-unblur-off.jpg" width="230"> | <img src="docs/screenshots/04-review-unblur-on.jpg" width="230"> | <img src="docs/screenshots/05-review-sharp.jpg" width="230"> |
| Blur score **23** | Blur score **23**, unblurred with σ = 4.0 | Blur score **98**, light unblur σ = 2.4 |

- **① and ②** are the **same very blurry photo**; the phone moved during capture. In ①, Unblur is off and the text is smeared and unreadable. In ②, Unblur is on and most of the text, numbers and amounts can be read again.
- **How Unblur works:** the app measures how blurry the photo is (the *blur score*; lower means blurrier). It converts the score into an estimate of how far each point of the page was smeared (σ, in pixels). Then it runs **Richardson–Lucy deconvolution**, which repeatedly asks *"what sharp image, blurred by σ, would look like this photo?"* and refines its answer over 10–14 rounds. This works on brightness only, so colours don't fringe. It reverses the blur rather than just boosting edges, which is why letters come back instead of getting thick halos. Details are in [How it works](docs/HOW_IT_WORKS.md#3-unblur-docprocessordeblurrgb).
- **③** was taken with a **steady hand**: phone braced and held still until the box turned green. It scores 98 ("slightly blurry"), so only a light Unblur is needed and the result is clean and fully readable. Unblur can rescue a bad photo, but **a steady capture always gives the best result.**

<sub>Personal details and the business name and address on the receipt have been redacted.</sub>

## Quick start

1. **Get the APK.** [Download it from Google Drive](https://drive.google.com/file/d/1zegGePZCDKKk9wN_R9ls12N-0vU72TZD/view?usp=sharing), or [build it yourself](docs/BUILDING.md).
2. **Install it.** Open the APK on your phone and allow *Install unknown apps* when Android asks.
3. **Scan.** Tap **Scan**, aim at a page, wait for the green box and press the shutter.
4. **Fix the crop,** pick a filter, then tap **Save**.
5. **Export.** Tap **PDF** on the home screen. The file is saved to `Downloads/IMGtoPDF/`.

The full walkthrough with every button explained is in the **[User guide](docs/USER_GUIDE.md)**.

## Documentation

- **[User guide](docs/USER_GUIDE.md)**: installing and using the app, step by step
- **[Building from source](docs/BUILDING.md)**: build the APK with Android Studio or the command line
- **[How it works](docs/HOW_IT_WORKS.md)**: the image pipeline, OCR and PDF format

## Requirements

- Android 7.0 (API 24) or newer, with a rear camera for scanning
- About 150 MB of free space (the APK bundles OpenCV and the OCR model)

## Tech stack

Kotlin · CameraX · OpenCV 4.10 · Google ML Kit Text Recognition · Material 3

## Project layout

```
app/src/main/java/com/imgtopdf/scanner/
├── ui/        Screens: Main (pages), Camera, Crop, Review + custom views
├── imaging/   Page detection, perspective warp, unblur, filters
├── ocr/       ML Kit text recognition
├── pdf/       Searchable PDF writer
└── data/      Page model and storage
tools/pipeline_demo.py   Desktop copy of the image pipeline for testing
docs/                    Guides and images
```

## Known limitations

- Pages are kept in memory until you export. If Android closes the app in the background, the unsaved scan is lost.
- The APK is large (~130 MB) because it ships OpenCV for three CPU types.
- On very blurry photos, unblur can leave faint speckles around text (most visible in B&W mode).
- OCR reads Latin-script languages (English, Malay, French, and so on).

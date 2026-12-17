# LongSplit

LongSplit is a small Android app for everyday image and PDF jobs: splitting long screenshots, joining photos, making and editing PDFs, passport photos, Instagram carousels and more. It works fully offline, asks for **no permissions**, and nothing appears in your gallery until you tap Save.

- Version 2.1 (versionCode 13)
- Android 10 (API 29) and newer, targets API 36
- Plain Java and the Android framework. No libraries and no Gradle

## Features

The Home screen has four tabs.

### Image
| Tool | What it does |
|---|---|
| Long split | Cuts a tall image into columns placed side by side |
| Split into pages | Cuts a long image into pages between lines of text |
| Attach photos | Joins 2 or more photos to the right or below |
| Grid collage | Puts up to 9 photos in tiles |
| Stitch screenshots | Joins overlapping screenshots into one long image and removes the repeated parts |
| Resize to KB | Saves a JPG just under a size limit, such as under 50 KB for forms |
| Convert format | HEIC, WebP, PNG and JPG |
| Photo presets | Passport (35 × 45 mm), US visa (2 × 2 in) and WhatsApp DP photos, plus a 4 × 6 in print sheet |

### PDF
| Tool | What it does |
|---|---|
| Images to PDF | Up to 50 images in one PDF |
| Scan to PDF | Photos of paper, straightened and cleaned, into a PDF (uses the camera app, no CAMERA permission) |
| Merge PDFs | Joins PDFs and keeps the text selectable |
| Split or extract | Takes pages out by tapping or typing ranges like `1-3, 5` |
| Arrange pages | Reorder, rotate or delete pages |
| Compress PDF | Makes a PDF smaller |
| PDF to images | Saves every page as a picture |
| Page numbers and stamp | Adds page numbers and a stamp such as CONFIDENTIAL |

The PDF reader and writer are written by hand (`PdfDoc`, `PdfOut`), with no PDF library.

### Edit
Edit image (hide parts, add text, arrows and boxes), Crop, rotate, flip, Adjust, Filters (5 film looks), Tap to blur (faces found on the device), Border and corners, and Clean before sharing (removes location and camera details).

### Social
Instagram carousel, Profile grid planner, Story maker (9:16), Reel cover, and WhatsApp status pages.

You can also share images or PDFs to LongSplit from other apps and go straight to a tool, or use the app shortcuts on the launcher icon.

## Project layout

```
AndroidManifest.xml     App manifest (share targets, shortcuts, file provider)
build.sh                Builds and signs LongSplit.apk without Gradle
res/                    Icons (vector drawables), strings, shortcuts
src/com/longsplit/      App source
  Main.java             Activity: screens, tools and image processing
  Pdf*.java             PDF reading, writing and tools
  Carousel*.java        Instagram carousel and Story designs
  *View.java            Custom views (crop, cuts, tiles, page grid, ...)
  Scan.java             Document scan clean-up
  Files.java            Private file provider for sharing
tester/                 Helper app (com.longsplit.tester) for emulator testing
```

## Building

You need the Android SDK (build-tools 36.0.0 and an `android-*` platform) and JDK 17 or newer.

```bash
export ANDROID_HOME=~/Android/Sdk          # default if not set
export JAVA_HOME=/path/to/jdk              # defaults to Android Studio's bundled JDK (snap)
./build.sh
```

`build.sh` runs `aapt2` → `javac` → `d8` → `zipalign` → `apksigner` and writes `LongSplit.apk` in the project folder.

Install it on a connected phone:

```bash
adb install -r LongSplit.apk
```

### Signing key

The APK is signed with `debug.keystore` in the project folder. If it is missing, `build.sh` makes a new one. That keystore is **not** in git (see `.gitignore`). Keep a backup of it somewhere safe: an APK signed with a different key cannot update an installed copy of LongSplit.

## Tester app

`tester/` is a small helper app used on the emulator. It makes and shares test images, stands in for the camera when testing Scan, and receives the shared APK. It is not part of the release.

## Privacy

LongSplit has no internet access and no permissions. Results stay as hidden, unsaved items until you tap Save, and then go to `Pictures/LongSplit`.

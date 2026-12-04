# Building IMGtoPDF Scanner from source

You can build the APK in two ways:

- **[Option A: Android Studio](#option-a-android-studio-easiest)**, the easiest way, with everything in one installer.
- **[Option B: command line](#option-b-command-line-no-android-studio)**, which needs only a JDK and the Android SDK command-line tools.

Either way you end up with `app/build/outputs/apk/debug/app-debug.apk`, which you can [install on your phone](#installing-the-apk-on-your-phone).

## What you need

| Tool | Version |
|---|---|
| JDK | 17 (Android Studio ships with one) |
| Android SDK Platform | 34 |
| Android SDK Build-Tools | 34.0.0 |
| Gradle | 8.9 (downloaded automatically by `gradlew`) |
| Disk space | ~3 GB for the SDK, Gradle and libraries |
| Internet | Needed for the first build to download libraries |

## Step 1: Get the code

```bash
git clone https://github.com/tenwenshean/IMGtoPDF.git
cd IMGtoPDF
```

No Git? On GitHub, click **Code → Download ZIP** and unzip it.

## Option A: Android Studio (easiest)

1. Download and install **Android Studio** from <https://developer.android.com/studio>.
2. Start Android Studio and finish the setup wizard. Choose **Standard**; it installs the SDK for you.
3. Click **Open** and select the `IMGtoPDF` folder (the one that has `settings.gradle.kts` in it).
4. Wait for **Gradle sync** to finish (progress is shown in the bottom status bar). The first sync downloads several hundred MB.
   - If Android Studio asks to install *SDK Platform 34* or *Build-Tools 34*, click **Install**.
5. Build the APK: **Build → Build App Bundle(s) / APK(s) → Build APK(s)**.
6. When it finishes, click **locate** in the pop-up. The file is `app/build/outputs/apk/debug/app-debug.apk`.

### Run it straight on your phone from Android Studio

1. Turn on **Developer options** on the phone: *Settings → About phone →* tap **Build number** 7 times.
2. In *Settings → System → Developer options*, turn on **USB debugging**.
3. Plug the phone in with USB and tap **Allow** on the phone's prompt.
4. Choose your phone in the device dropdown at the top of Android Studio and press **Run ▶**.

## Option B: Command line (no Android Studio)

### 1. Install JDK 17

Download **Temurin JDK 17** from <https://adoptium.net/temurin/releases/?version=17>, install it, and set `JAVA_HOME`.

Windows (PowerShell):

```powershell
$env:JAVA_HOME = "C:\Program Files\Eclipse Adoptium\jdk-17.0.13.11-hotspot"
```

macOS / Linux:

```bash
export JAVA_HOME=/path/to/jdk-17
```

Check it:

```bash
java -version
```

### 2. Install the Android SDK command-line tools

1. Download **Command line tools only** from <https://developer.android.com/studio#command-line-tools-only>.
2. Unzip it so the folder looks like this (note the `latest` folder name):
   ```
   <sdk>/cmdline-tools/latest/bin/sdkmanager
   ```
3. Install the packages the app needs:

   Windows:

   ```powershell
   & "C:\Android\sdk\cmdline-tools\latest\bin\sdkmanager.bat" --sdk_root="C:\Android\sdk" "platform-tools" "platforms;android-34" "build-tools;34.0.0"
   ```

   macOS / Linux:

   ```bash
   <sdk>/cmdline-tools/latest/bin/sdkmanager --sdk_root=<sdk> "platform-tools" "platforms;android-34" "build-tools;34.0.0"
   ```

   Type `y` to accept the licenses.

### 3. Tell Gradle where the SDK is

Create a file called `local.properties` in the project folder (it is git-ignored) with one line:

```properties
sdk.dir=C\:/Android/sdk
```

Use **forward slashes** on Windows, and escape the colon as `\:`. A path like `C:\Android\sdk` with backslashes will fail with *"The filename, directory name, or volume label syntax is incorrect"*.

You can set the `ANDROID_HOME` environment variable instead of creating this file.

### 4. Build

Windows:

```powershell
.\gradlew.bat assembleDebug
```

macOS / Linux:

```bash
./gradlew assembleDebug
```

The first build takes a few minutes. When you see `BUILD SUCCESSFUL`, the APK is at:

```
app/build/outputs/apk/debug/app-debug.apk
```

## Installing the APK on your phone

### Option 1: copy the file

1. Copy `app-debug.apk` to the phone (USB cable, Google Drive, email or Telegram).
2. On the phone, open the file from **Files** or **Downloads**.
3. Android asks whether to allow installs from that app. Turn on **Allow from this source**, go back, and tap **Install**.
4. If Play Protect warns about an unknown app, tap **More details → Install anyway**. This is normal for apps not from the Play Store.

### Option 2: adb (USB)

With USB debugging on (see [above](#run-it-straight-on-your-phone-from-android-studio)):

```bash
adb install -r app/build/outputs/apk/debug/app-debug.apk
```

`adb` is in `<sdk>/platform-tools/`. `-r` replaces an older install and keeps its data.

## Release build (optional)

The debug APK is signed with a debug key, which is fine for personal use. To make a properly signed release APK:

1. Create a signing key once, and keep it safe and out of Git:
   ```bash
   keytool -genkeypair -v -keystore imgtopdf.jks -keyalg RSA -keysize 2048 -validity 10000 -alias imgtopdf
   ```
2. In Android Studio: **Build → Generate Signed App Bundle / APK → APK**, then pick the keystore.
3. The signed APK is written to `app/release/`.

## Publishing the APK on GitHub

APKs are **not committed** to this repo (`*.apk` is in `.gitignore`). Each one is ~130 MB, and GitHub rejects files over 100 MB. Attach the APK to a **Release** instead (the limit there is 2 GB per file):

1. On GitHub, open **Releases → Draft a new release**.
2. Create a tag such as `v0.1.0`.
3. Drag `app-debug.apk` into the assets box. Renaming it to `IMGtoPDF.apk` first is a good idea.
4. Click **Publish release**.

Or with the GitHub CLI:

```bash
gh release create v0.1.0 app/build/outputs/apk/debug/app-debug.apk#IMGtoPDF.apk --title "v0.1.0" --notes "First demo build"
```

## Troubleshooting

| Problem | Fix |
|---|---|
| `SDK location not found` | Create `local.properties` (step 3) or set `ANDROID_HOME`. |
| `The filename, directory name, or volume label syntax is incorrect` | The `sdk.dir` path uses backslashes. Use `C\:/path/to/sdk`. |
| `Unsupported class file major version` / JDK errors | Gradle is running on the wrong Java. Use JDK 17 and point `JAVA_HOME` at it. |
| `Failed to find target android-34` | Install it: `sdkmanager "platforms;android-34" "build-tools;34.0.0"`. |
| Build is slow or runs out of memory | `gradle.properties` already sets `-Xmx3g`. Close other apps, or lower it if your PC has less than 8 GB of RAM. |
| `App not installed` on the phone | An older build signed with a different key is installed. Uninstall it first. |
| `git push` rejected: file larger than 100 MB | An APK was committed. Run `git rm --cached <file>.apk`, commit, then push. |

## Testing the image pipeline without a phone

[`tools/pipeline_demo.py`](../tools/pipeline_demo.py) is a desktop copy of the app's image pipeline, with the same algorithms and the same numbers. It's useful for tuning without rebuilding the app.

```bash
pip install opencv-python numpy pillow
python tools/pipeline_demo.py                 # uses a generated blurry test photo
python tools/pipeline_demo.py my_photo.jpg    # or your own photo
```

The results are written to `demo/`, which is git-ignored.

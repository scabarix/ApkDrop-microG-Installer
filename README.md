# ApkDrop

<img src="docs/icon.jpg" width="96" alt="ApkDrop icon">

| Install details | Settings |
| --- | --- |
| <img src="docs/preview-details.webp" width="260" alt="ApkDrop with a picked APK"> | <img src="docs/preview-settings.webp" width="260" alt="ApkDrop settings sheet"> |

<img src="docs/preview.webp" width="300" alt="ApkDrop start screen">

A small Material 3 Android app that installs APKs through the microG Companion installer, so apps can be recorded as installed by `com.android.vending`. No editing `packages.xml`.

## Features

- **Pick APK** with the Android file picker, or open an APK with ApkDrop
- **Batch install:** pick several `.apk` files at once. ApkDrop goes through them one by one, and a saved batch continues after a restart of the app
- **Trigger micro-g:** hands the APK to the microG Companion App Installer
- **Pick installer:** send the APK to any installer activity on your device
- **Split archives:** pick an `.xapk`, `.apkm` or `.apks` file and ApkDrop unpacks every part and sends them to Android in one install session. The base `.apk` goes first, then the splits. To merge splits into a single `.apk` instead, use [AntiSplit-M](https://github.com/AbdurazaaqMohammed/AntiSplit-M)
- **OBB data:** the OBB files inside an `.xapk` are copied to `Android/obb/<package>` after the install, so big games work
- **Russian and English:** the app follows the phone language, and TalkBack reads the status card out loud
- **Save installed APK:** type a package name and save that app's APK (a split app is saved as one `.apks` archive) to any place you choose
- **Details before install:** size, min and target SDK, ABIs, permissions, and a warning when the APK is older than the installed version
- **Install log button:** shows the history in the app; tap an entry to load that file again, or export the list
- **Inter Bold** typeface, pastel buttons with Material You colors, Material 3 shapes on the background, bouncy progress-fill buttons and a settings sheet
- Share an APK to ApkDrop
- Status card showing whether the microG installer was found
- **Signature check** on the picked APK: SHA-256 of the signing certificate, the signer name, and a check against the installed version
- **Install log** kept on the device, exportable as JSON or CSV from Settings
- **MicroG help** dialog, with a link to the microG releases page, when the microG installer is not found
- **Settings:** theme (System, Light, Dark), Material You colors, pure black in dark mode, bouncy buttons, haptic feedback, and "Trigger microG right after picking"

## Requirements

ApkDrop only works on a de-Googled setup:

- Android 8.0 or newer
- **All files access** if you want the OBB data from `.xapk` archives to be copied
- Google Play removed or disabled, **microG installed**, and the microG **App Installer** feature turned on.
- For **Trigger micro-g**:
  - microG Companion 0.3.10 or newer
  - **App Installer** enabled in microG settings
  - Companion allowed to install apps
  - ApkDrop allowed when microG asks

## Releases

Every version gets its own release and its own git tag:

- `v9.4` — ApkDrop 9.4 (latest)
- `v9.3` — ApkDrop 9.3
- `v9.2` — ApkDrop 9.2
- `v9.1` — ApkDrop 9.1
- `v9.0` — ApkDrop 9.0
- `v8.3` — ApkDrop 8.3
- `ApkDropV2` — the old single release, holds 8.2

Get the newest APK from the [Releases page](https://github.com/scabarix/ApkDrop-microG-Installer/releases/latest). The file name is always `ApkDropV2-<version>-release.apk`.

## Signed releases

Every release carries two signatures:

- **APK signature** from the release keystore. `apksigner verify --print-certs ApkDropV2-<version>-release.apk` shows the certificate SHA-256: `e77692c724011243fe849027ef062e7786ae0a70b8d3c6dab5cf4d4dff69623e`.
- **GPG signature** as a detached file `ApkDropV2-<version>-release.apk.asc` next to the APK.

GPG key fingerprint: `B7D38AAF728315B758BF43ABD7099D03BDA3203D` (`ApkDrop releases <niko@localhost>`). The public key is in the release as `apkdrop-signing-key.asc`.

Check a download:

```bash
gpg --import apkdrop-signing-key.asc
gpg --verify ApkDropV2-9.4-release.apk.asc ApkDropV2-9.4-release.apk
```

A good result says `Good signature from "ApkDrop releases <niko@localhost>"`.

Sign a new release:

```bash
export GNUPGHOME=$HOME/.config/apkdrop/gnupg
gpg --armor --detach-sign --output ApkDropV2-<version>-release.apk.asc ApkDropV2-<version>-release.apk
```

The private GPG key and its password live in `~/.config/apkdrop/gnupg`, outside the repo. Keep a backup: without the key you cannot sign updates, and without the release keystore Android refuses the APK.

## Build

1. Fork or clone this repo (keep the `.github` folder).
2. On GitHub, open **Actions**, select **build apk** and run it.
3. Download the `ApkDrop` artifact, unzip it and install the APK.

The artifact from Actions is a debug build. It is signed with the debug key, so it cannot update an APK from the Releases page. Uninstall the old app first.

To build locally, use JDK 17, Gradle 8.9 and the Android SDK (API 35):

```bash
gradle assembleDebug
```

### Release build

APKs on the Releases page are signed with a private release key. The key is not in this repo.

Make a key once, then keep it safe:

```bash
mkdir -p ~/.config/apkdrop
keytool -genkeypair -keystore ~/.config/apkdrop/apkdrop-release.jks \
  -alias apkdrop -keyalg RSA -keysize 4096 -validity 10000 -dname "CN=ApkDrop"
```

Write the passwords to `~/.config/apkdrop/keystore.properties`:

```properties
storeFile=/home/you/.config/apkdrop/apkdrop-release.jks
storePassword=your-store-password
keyAlias=apkdrop
keyPassword=your-key-password
```

Then run:

```bash
gradle assembleRelease
```

Gradle reads the key from that file. If the file is missing, the build makes an unsigned release APK.

Keep the keystore and the passwords out of git. All later updates must use the same key, or Android refuses the install.

## Limitations

- Split packages (`.apks`, `.xapk`) are installed part by part, not merged into one file.
- OBB data from an `.xapk` needs the **All files access** permission. On Android 11 and newer ApkDrop asks for it after the install. Without it, the app installs but its data does not.
- A batch continues after a restart of the app, but only while the file grants last.
- Builds up to 5.0 were debug builds. Uninstall that version once before you install 6.0. Later updates install over each other.

## Troubleshooting

ApkDrop shows the result of the installer:

- `1 (success)` — the installer finished the install.
- `0 (cancelled)` — the install was cancelled. Check the requirements above, then try reinstalling ApkDrop.
- `Signer DIFFERS from the installed version` — the new APK is signed with another key. Android refuses such an update. Get the APK from the same source as the installed app, or uninstall the old app first (this erases its data).
- `Signer matches the installed version` — the update will install over the old app and keep its data.
- `Signer: unknown (split APK, not read yet)` — ApkDrop cannot read the signature of split APKs yet.
- `OLDER than the installed version` — the picked APK has a lower version code than the app on the device. Android refuses a downgrade.
- `Split install: failed (...)` — Android did not install the split archive. The card shows the system message after the code.
- `No base .apk inside this archive` / `The parts belong to different apps` — the archive is broken or holds more than one app. Pick another file.
- `Nothing answers the microG install action` — the microG installer is missing or turned off. The MicroG help dialog opens with a link.
- Split install asks for your confirmation in a system dialog. If it does not show up, look for the install notification.

Older versions showed the raw result code `-1`, which is the same as `1 (success)`.

## Disclaimer

Not affiliated with microG or Google. Only install APKs you trust.

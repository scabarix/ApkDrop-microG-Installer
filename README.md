# ApkDrop

A small Material 3 Android app that installs APKs through the microG Companion installer, so apps can be recorded as installed by `com.android.vending`. No editing `packages.xml`.

## Features

- **Pick APK** with the Android file picker, or open an APK with ApkDrop
- **Trigger micro-g:** hands the APK to the microG Companion App Installer
- **Pick installer:** send the APK to any installer activity on your device
- **Force-installer (root):** installs with `pm install -i <package>`
- Material You colors, bouncy progress-fill buttons and a settings sheet
- Share an APK to ApkDrop
- Status card showing whether the microG installer was found

## Requirements

- Android 8.0 or newer
- For **Trigger micro-g**:
  - microG Companion 0.3.10 or newer
  - **App Installer** enabled in microG settings
  - Companion allowed to install apps
  - ApkDrop allowed when microG asks
- For **Force-installer:** root access

## Build

1. Fork or clone this repo (keep the `.github` folder).
2. On GitHub, open **Actions**, select **build apk** and run it.
3. Download the `ApkDrop` artifact, unzip it and install the APK.

To build locally, use JDK 17, Gradle 8.9 and the Android SDK (API 35):

```bash
gradle assembleDebug
```

## Limitations

- Single `.apk` files only. Split packages (`.apks`, `.xapk`) are not supported.
- **Force-installer** sets the installer name, but Android still records that the install was started from the shell. Apps that check the initiator can tell.
- Builds are debug builds. You may need to uninstall the old version before installing a new one.

## Troubleshooting

If **Trigger micro-g** closes with result code `0`, the install was cancelled. Check the requirements above, then try reinstalling ApkDrop.

## Disclaimer

Not affiliated with microG or Google. Only install APKs you trust.

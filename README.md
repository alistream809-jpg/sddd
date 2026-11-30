# Launcherİ  (com.launcheri.ios)

iOS 18 / iOS 26 inspired Android launcher. Kotlin, native Android, no root.

## Build the APK with GitHub Actions
1. Create a new GitHub repository and upload the contents of this folder (keep the `.github` folder).
2. Open the repository, go to Actions, run "Build Launcheri APK" (it also runs on every push).
3. When it finishes, download `Launcheri-debug-apk` from the run's Artifacts. Install the APK on the phone.
4. Open Android Settings > Apps > Default apps > Home app and choose Launcherİ (or use Launcherİ Settings > Set as default).

## Build locally
Android Studio (Koala or newer): File > Open this folder, then Run. Command line: `gradle assembleDebug`.

## Icon pack
`app/src/main/assets/iconpack.zip` contains the Ibreym icons (resized to 192 px) and `iconpack/index.tsv` maps icons to real package names.

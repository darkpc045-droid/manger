# Devil Manager

Dual-pane neon file manager for Android with thumbnails, an image viewer, text editor, media player, Office viewer, APK editor/signer, DEX (smali) editor, storage analyzer and optional root mode.

## Build the APK
* **GitHub:** push this folder to a repository. Actions → "Build APK" → download `DevilManager-apk` (`app-debug.apk`).
  Push a tag like `v3.0` to get the APK attached to a Release.
* **Android Studio:** open the folder, let it sync (AGP 8.5.2, JDK 17) and run `assembleDebug`.
* **Command line:** `gradle assembleDebug` (Gradle 8.7, JDK 17, Android SDK 34).

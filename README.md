# Supto Manager

**A modern, free and privacy-friendly Android file manager.**

Supto Manager is an Android file manager with a clean Material 3 interface. It uses Android's Storage Access Framework: you explicitly choose the folder the app can access, and that access is retained by Android.

## Current features
- Material 3 home screen and category shortcuts
- Browse folders and files in the selected folder tree
- Search names in the current folder
- Grid and list layouts
- Create folders
- Delete files with Android document-provider permissions
- Basic file type icons and file-size display
- Storage tools overview
- Offline operation; no ads, analytics, or account

## App details
- Display name: **Supto Manager**
- Application ID: `com.supto.manager`
- Version: `1.0.0`
- Minimum Android: Android 8.0 (API 26)
- Built with Kotlin, Jetpack Compose and Material 3

## Build
Use JDK 17 and Gradle 8.11.1:
```bash
gradle assembleDebug
gradle assembleRelease
```
APK output:
- `app/build/outputs/apk/debug/app-debug.apk`
- `app/build/outputs/apk/release/app-release-unsigned.apk`

GitHub Actions builds both APK variants on every push to `main`. Download them from the workflow run's **Artifacts** section.

## Storage and privacy
The app does not request broad all-files access. Use **Select storage** and grant access to a folder through Android's system picker. Android restricts some protected locations (including parts of `Android/data` and `Android/obb`). File access is limited to the folder tree you grant.

## Roadmap
- Copy, move, rename and multi-select
- File preview and open/share intents
- Recursive storage analysis and duplicate detection
- Archive extraction and creation
- SD-card and USB storage UX improvements
- Signed release builds and versioned GitHub Releases

## License
MIT

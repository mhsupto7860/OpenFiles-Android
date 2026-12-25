# Supto Manager

**A free, privacy-conscious Android file manager with a clean Material 3 interface.**

## What is included in v1.1.0
- Home dashboard and file-category shortcuts
- Device media browsing through MediaStore: images, videos and audio
- Document, archive and Downloads category filtering
- Grid/list browsing, filename search and sort-by-name folder listing
- Folder navigation, create folder and delete in the selected accessible tree
- System file picker fallback
- Launcher app icon and adaptive icon
- Offline-first operation; no ads, analytics or account

## Storage access
For full shared-storage file browsing, Android 11+ requires the user to explicitly enable **Allow access to manage all files** from the app's special access settings screen. This is a sensitive Android permission and must be used only for a genuine file-management purpose. Users can deny it and use the system folder picker instead. Android still restricts protected app-private directories such as parts of Android/data and Android/obb. Media categories use MediaStore and request media permissions when needed. On Android 14+, users may grant access to selected photos/videos only.

Google Play distribution of apps requesting all-files access is subject to Google's policy review. This APK is currently intended for direct testing/distribution; Play Store publication needs a separate policy review.

## Build
- JDK 17
- Gradle 8.11.1
- Kotlin + Jetpack Compose + Material 3

```bash
gradle assembleDebug
gradle assembleRelease
```

Artifacts are published by GitHub Actions after successful builds.

## App details
- Name: Supto Manager
- Application ID: `com.supto.manager`
- Version: `1.1.0`
- Minimum Android: 8.0 (API 26)

## Roadmap
- Copy, move, rename, multi-select and share actions
- Image/video thumbnails and in-app preview
- Recursive storage usage analysis and duplicate detection
- ZIP extraction and archive creation
- SD card and USB volume management
- Secure folder and signed release builds

## License
MIT

# Offline Road Tracker

An Android GPS road recorder designed to work offline, with downloadable country maps and multiple map styles.

## Current foundation

- Native Android app using Kotlin and Jetpack Compose.
- Initial Arabic app shell.
- Map-layer selector UI: Road, Satellite, Hybrid, and Terrain.
- Android location permissions declared.
- GitHub Actions workflow builds a debug APK on pushes to `main`.

## Planned implementation

1. GPS trip recording, speed, distance, and elapsed time.
2. Local trip storage and trip history.
3. Offline map engine with downloadable country/region packages.
4. Road, satellite, hybrid, and terrain layers from sources whose licenses explicitly permit offline downloads and use.
5. Download manager with progress, pause/resume, storage estimates, and deletion.
6. GPX/KML import and export.

## Offline map data and licensing

Offline map packages will be provided only by sources that explicitly permit bulk/offline downloads and redistribution or local use as applicable. The public OpenStreetMap tile servers are not a bulk-download service. Satellite imagery availability depends on a provider and its offline-use license.

## Build

Open the repository in Android Studio or run:

```bash
gradle assembleDebug
```

The APK is generated at `app/build/outputs/apk/debug/app-debug.apk`. GitHub Actions also uploads the APK as a workflow artifact.

## Status

This is the initial project foundation. GPS recording and the offline map engine are not implemented yet.

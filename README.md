# GeoStamp Camera

A small Android camera app in the style of Timemark. Every photo gets a stamp burned into its bottom-left corner with the time, date, weekday, street address, GPS coordinates, altitude, accuracy and an optional note. The same data is also written into the JPEG's EXIF (GPS, date taken, description).

## Features

- Live camera preview (CameraX) with the stamp overlaid exactly as it will appear in the saved photo
- Big HH:mm clock, date and weekday with a yellow accent bar
- Address from reverse geocoding, plus lat/long, altitude and accuracy from the fused location provider
- Note line (project, site, task) that is remembered between launches: tap "Add note" or tap the stamp
- Front/back camera switch
- Portrait and landscape shots both saved upright
- Photos saved to `Pictures/GeoStamp`, visible in the gallery, tap the thumbnail to open the last one

## Stack

- Kotlin, Jetpack Compose, Material 3
- CameraX 1.7 (`camera-core`, `camera2`, `lifecycle`, `view`)
- Google Play services location 21.4 for GPS, Android `Geocoder` for the address
- AndroidX ExifInterface for metadata
- AGP 9.5.3, Kotlin 2.5.0, Gradle 9.9.3, compileSdk 37.2, targetSdk 37, minSdk 29 (Android 10)

## Code map

- `MainActivity.kt`: permissions, camera binding, clock, location collection, the Compose screen and the capture flow
- `StampInfo.kt`: the data printed on a photo and how each field is formatted
- `StampRenderer.kt`: draws the stamp into a bitmap. Used for both the preview overlay and the saved photo, scaled to the image width, so the preview is what you get
- `PhotoSaver.kt`: captures a frame, rotates it upright, burns in the stamp, writes the JPEG with EXIF into MediaStore
- `LocationTracker.kt`: fused location updates as a Flow, and reverse geocoding

## Build and run

Easiest path: open the `GeoStampCamera` folder in Android Studio, let it sync, plug in a phone with USB debugging on, and press Run.

From the command line you need a JDK 17+ and the Android SDK (platform 37.2). The Gradle wrapper jar is not checked in, so generate it once with a local Gradle install, then build:

```sh
gradle wrapper --gradle-version 9.9.3
./gradlew assembleDebug
adb install app/build/outputs/apk/debug/app-debug.apk
```

## Ideas for next steps

- Templates (different stamp layouts and colors), choose stamp position
- Custom fields (project name, employee, weather)
- Video recording with the stamp
- Map thumbnail in the stamp
- Batch share and export to a folder per project

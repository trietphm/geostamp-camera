# GeoStamp Camera

A small Android camera app in the style of Timemark. Every photo gets a stamp burned into its bottom-left corner with the time, date, weekday, street address, GPS coordinates, altitude, accuracy and an optional note. The same data is also written into the JPEG's EXIF (GPS, date taken, description).

| Camera with live stamp | Saved photo | Note on photos |
|---|---|---|
| <img src="fastlane/metadata/android/en-US/images/phoneScreenshots/1.png" width="240" alt="Camera screen with the live stamp"> | <img src="fastlane/metadata/android/en-US/images/phoneScreenshots/2.jpg" width="240" alt="Saved photo with the stamp burned in"> | <img src="fastlane/metadata/android/en-US/images/phoneScreenshots/3.png" width="240" alt="Editing the note printed on photos"> |

## Features

- Live camera preview (CameraX) with the stamp overlaid exactly as it will appear in the saved photo
- Big HH:mm clock, date and weekday with a yellow accent bar
- Address from reverse geocoding, plus lat/long, altitude and accuracy from GPS and network location
- Note line (project, site, task) that is remembered between launches: tap "Add note" or tap the stamp
- Front/back camera switch
- Portrait and landscape shots both saved upright
- Photos saved to `Pictures/GeoStamp`, visible in the gallery, tap the thumbnail to open the last one
- No Google Play services, no ads, no tracking, no internet permission

## Stack

- Kotlin, Jetpack Compose, Material 3
- CameraX 1.7 (`camera-core`, `camera2`, `lifecycle`, `view`)
- Android `LocationManager` for GPS and network location, Android `Geocoder` for the address
- AndroidX ExifInterface for metadata
- AGP 9.5.3, Kotlin 2.5.0, Gradle 9.9.3, compileSdk 37.2, targetSdk 37, minSdk 29 (Android 10)

## Code map

Sources are in `app/src/main/java/io/github/trietphm/geostamp/`.

- `MainActivity.kt`: permissions, camera binding, clock, location collection, the Compose screen and the capture flow
- `StampInfo.kt`: the data printed on a photo and how each field is formatted
- `StampRenderer.kt`: draws the stamp into a bitmap. Used for both the preview overlay and the saved photo, scaled to the image width, so the preview is what you get
- `PhotoSaver.kt`: captures a frame, rotates it upright, burns in the stamp, writes the JPEG with EXIF into MediaStore
- `LocationTracker.kt`: GPS and network location updates as a Flow, and reverse geocoding

## Build and run

Easiest path: open the `GeoStampCamera` folder in Android Studio, let it sync, plug in a phone with USB debugging on, and press Run.

From the command line you need a JDK 17+ and the Android SDK (platform 37.2). The Gradle wrapper jar is not checked in, so generate it once with a local Gradle install, then build:

```sh
gradle wrapper --gradle-version 9.9.3
./gradlew assembleDebug
adb install app/build/outputs/apk/debug/app-debug.apk
```

## Releases

Bump `versionCode` and `versionName` in `app/build.gradle.kts`, add `fastlane/metadata/android/en-US/changelogs/<versionCode>.txt`, commit, then push a tag that matches the version name:

```sh
git tag v1.0
git push origin v1.0
```

The `Release APK` workflow builds a signed APK and publishes it as a GitHub release. F-Droid picks up new tags on its own and builds and signs its own copy.

Signing needs four repository secrets: `SIGNING_KEYSTORE_BASE64`, `SIGNING_STORE_PASSWORD`, `SIGNING_KEY_ALIAS`, `SIGNING_KEY_PASSWORD`. Without them only the release workflow fails, normal builds still work.

## Store screenshots

Run the `Screenshots` workflow from the Actions tab. It boots an emulator, fakes a GPS fix at the Golden Gate Bridge, takes a photo, and uploads the results as the `screenshots` artifact. Review them, then copy them into `fastlane/metadata/android/en-US/images/phoneScreenshots/`. Location, note and time zone can be changed with the `LNG`, `LAT`, `ALT`, `NOTE` and `TZ_ID` variables in `scripts/take-screenshots.sh`.

## Ideas for next steps

- Templates (different stamp layouts and colors), choose stamp position
- Custom fields (project name, employee, weather)
- Video recording with the stamp
- Map thumbnail in the stamp
- Batch share and export to a folder per project

## License

MIT, see [LICENSE](LICENSE).

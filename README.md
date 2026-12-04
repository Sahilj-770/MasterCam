# MasterCam

A clean, Pro-grade manual and computational **Camera2** photography app built specifically for **Google Pixel** devices. MasterCam unlocks raw hardware sensor control, physical sub-lens routing, computational multi-frame RAW stacking & HDR exposure bracketing, and detailed Camera2 hardware diagnostics — with zero ads, zero analytics, and zero network permissions.

[![Beta Release](https://img.shields.io/badge/release-v1.0.0--beta.1-amber)](https://github.com/Sahilj-770/MasterCam/releases/tag/v1.0.0-beta.1)
![Android](https://img.shields.io/badge/Android-10%2B%20(API%2029--37)-green)
![Permissions](https://img.shields.io/badge/permissions-CAMERA%20only-blue)

---

## Why MasterCam? (User Benefits)

- **True Manual Pro Controls**: Dial exact **ISO** (with clear indication of your sensor's analog vs digital gain ceiling from `SENSOR_MAX_ANALOG_SENSITIVITY`), **Shutter Speed** (clamped to your sensor's hardware exposure range), **Manual Focus** distance, **EV Compensation**, and **Kelvin (`CCT`) / Preset White Balance** (`AWB`, `Day`, `Cloudy`, `4000K`, `3200K`).
- **Real Optical Lens Switching & Physical Sensor Pinning**: Automatically discovers logical multi-camera sub-lenses (`0.5x`/`0.6x` Ultra-Wide, `1x` Main Wide, `2x`, `4x`/`5x` Telephoto, and inner/outer front sensors on Foldables), pins physical RAW streams where supported via `OutputConfiguration.setPhysicalCameraId`, and resolves per-frame Bayer pattern (`RGGB`/`GRBG`/etc.) and white level via `LOGICAL_MULTI_CAMERA_ACTIVE_PHYSICAL_ID`.
- **Computational RAW Pipelines (Preserves Base DNG)**:
  - **`1F` (Single Frame)**: Direct Camera2 `JPEG`, `RAW (DNG)`, or `RAW+J` capture — using native hardware `ImageFormat.JPEG_R` Ultra HDR on supported Android 14+ devices.
  - **`4F NR` (Multi-Frame RAW Stack)**: Captures a 4-frame RAW burst, aligns in Bayer quads, averages to suppress sensor noise, demosaics with Malvar-He-Cutler 5×5 interpolation, and optionally keeps the `0 EV` DNG.
  - **`3F HDR` (HDR Exposure Bracket ±2 EV)**: Captures `-2 EV / 0 EV / +2 EV` RAW frames, fuses highlights and shadows, exports 10-bit **Ultra HDR Gainmap** JPEGs (`hdrgm` + MPF) when enabled, and preserves the `0 EV` base DNG.
- **Unbinned 50 MP / Max-MP Mode (Supported Devices)**: Automatically enables a single-tap high-resolution toggle (`SCALER_STREAM_CONFIGURATION_MAP_MAXIMUM_RESOLUTION` + `SENSOR_PIXEL_MODE_MAXIMUM_RESOLUTION`) on Pixel sensors that expose `ULTRA_HIGH_RESOLUTION_SENSOR`.
- **Pure Optical vs HQ ISP Mode**: Choose between hardware ISP noise reduction/sharpening (`HQ ISP`) or disabling hardware NR and edge enhancement (`Pure`) on single stills for cleaner manual post-processing.
- **Open Gate & Full Resolution Control**: Shoot uncropped full active sensor readout (**Open Gate**) or switch cleanly across `4:3`, `16:9`, `2:1`, `1:1`, and every JPEG/RAW resolution exposed by your camera HAL.
- **Distraction-Free Pro HUD & Assists**: Translucent floating control dials keep the viewfinder steady without shrinking preview size, paired with a live **RGB & Luma Histogram** (shadow/highlight clip percentages), **Exposure Zebras**, **Cyan Focus Peaking**, **Gyro Horizon Level**, **`3x3` / `Phi` Grids**, and customizable color looks (`Natural`, `Master Film`, `Master Rich`, `Cinema Warm`, `Mono Classic`).
- **Built-in Camera2 Hardware Diagnostics**: Inspect every logical and physical camera ID, active array dimensions, exposure/ISO bounds, Camera2 capabilities, `CameraExtensionCharacteristics` (`AUTOMATIC`, `NIGHT`, `HDR`, `BOKEH`, `FACE_RETOUCH`), `JPEG_R` support, and export a full plain-text capability report (`<device>_camera_capability_report.txt`).
- **Privacy First**: Only declares `android.permission.CAMERA`. No `INTERNET` permission, no telemetry, no accounts, no ads.

---

## Supported Devices

MasterCam automatically identifies your Google Pixel at startup via [PixelDeviceCatalog](app/src/main/java/com/pixelmaster/camera/model/PixelDeviceCatalog.kt) (`Build.DEVICE` / `Build.HARDWARE` / `Build.SOC_MODEL`) and probes live Camera2 capabilities per lens:

| Generation | Supported Models (Codenames) | Optical Layout & Special Hardware | Verification Status |
| :--- | :--- | :--- | :--- |
| **Pixel 10 Series** | **Pixel 10a** (`stallion`) | `0.6x` UW + `1x` Wide (`12 MP` Main / `13.13 MP` UW Camera2 RAW+JPEG), Tensor G4 | **Tested Live** (Signed R8 APK on Android 17 / SDK 37) |
| **Pixel 10 Series** | Pixel 10 (`frankel`), 10 Pro (`blazer`), 10 Pro XL (`mustang`), 10 Pro Fold (`rango`) | Triple rear (`0.5x/0.6x` UW + `1x` Wide + `5x` Tele), Tensor G5, Pro Max-Res, Foldable dual front | Camera2 contract & catalog ready *(untested on hardware)* |
| **Pixel 9 Series** | Pixel 9 (`tokay`), 9 Pro (`caiman`), 9 Pro XL (`komodo`), 9 Pro Fold (`comet`), 9a (`tegu`) | `0.5x` UW + `1x` Wide (+ `5x` Tele on Pro/Fold), Tensor G4, Pro Max-Res | Camera2 contract & catalog ready *(untested on hardware)* |
| **Pixel 8 Series** | Pixel 8 (`shiba`), 8 Pro (`husky`), 8a (`akita`) | `0.5x` UW + `1x` Wide (+ `5x` Tele on Pro), Tensor G3, 50/64 MP Max-Res | Camera2 contract & catalog ready *(untested on hardware)* |
| **Pixel 7, Fold & Tablet** | Pixel 7 (`panther`), 7 Pro (`cheetah`), 7a (`lynx`), Fold (`felix`), Tablet (`tangorpro`) | Tensor G2, `JPEG_R` Ultra HDR (Android 14+), Foldable/Tablet display rotation mapping | Camera2 contract & catalog ready *(untested on hardware)* |
| **Pixel 6 Series** | Pixel 6 (`oriole`), 6 Pro (`raven`), 6a (`bluejay`) | Tensor G1, `0.6x/0.7x` UW + `1x` Wide (+ `4x` Tele on Pro), Camera2 Extensions | Camera2 contract & catalog ready *(untested on hardware)* |
| **Pixel 1 – 5a** | Pixel 1/XL..3a (`sailfish`..`bonito`), Pixel 4/4a/5/5a (`flame`..`barbet`) | Qualcomm Snapdragon, API 29 `SCALER_CROP_REGION` zoom fallback, single/dual lens | Camera2 contract & catalog ready *(untested on hardware)* |
| **Unlisted / Future Pixels** | Any unrecognized Google Pixel codename | Heuristic SoC/form-factor identification + live Camera2 probing | Heuristic fallback |

> **Hardware Note**: Third-party Camera2 RAW & max-resolution availability depends on each Pixel's vendor HAL. For example, **Pixel 10a (`stallion`)** exposes binned `12 MP` (`4000×3000`) on `1x` and `13.13 MP` (`4208×3120`) on `0.6x` without `ULTRA_HIGH_RESOLUTION_SENSOR`, so the 50 MP / Max-MP toggle automatically appears only on sensors that expose unbinned maximum-resolution streams.

---

## Download

- **Latest Beta (Signed Release APK)**: [MasterCam v1.0.0-beta.1](https://github.com/Sahilj-770/MasterCam/releases/tag/v1.0.0-beta.1)

---

## Building from Source

Requirements: **JDK 17+**, Android SDK (`compileSdk 37`), and Gradle wrapper included in the repo.

```bash
# Run JVM unit tests and build debug APK
./gradlew testDebugUnitTest assembleDebug

# Build signed & R8-minified release APK (with your release keystore)
export PIXEL_MASTER_KEYSTORE_PATH=/path/to/release.jks
export PIXEL_MASTER_KEYSTORE_PASSWORD=your_store_password
export PIXEL_MASTER_KEY_ALIAS=your_alias
export PIXEL_MASTER_KEY_PASSWORD=your_key_password
./gradlew assembleRelease
```

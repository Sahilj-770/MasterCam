# MasterCam

A manual camera app built around Android's Camera2 API, with Pixel phones as the main focus.

MasterCam started with a simple question: how much control can a third-party camera app get from Pixel hardware, and what can be done with that access without hiding the details from the person taking the photo?

The app brings manual capture controls, RAW workflows, multi-frame experiments and camera diagnostics into one place. It is still evolving, and some features depend on what a phone's camera HAL exposes.

**Current device focus:** Google Pixel 10a  
**Current release:** [v1.0.0-beta.1](https://github.com/Sahilj-770/MasterCam/releases/tag/v1.0.0-beta.1)

---

## What it does

### Manual shooting

- Set ISO and shutter speed within the ranges reported by the sensor.
- Adjust focus manually on lenses that expose focus-distance control.
- Set white balance using presets or a colour temperature.
- Adjust exposure compensation.
- Choose the available camera lens and capture size rather than relying on a fixed preset list.

The controls are bounded by the capabilities reported by Camera2. A control being present in Android's API does not mean every Pixel lens supports it.

### RAW and multi-frame capture

MasterCam includes several capture paths:

- **Single frame:** JPEG, DNG, or RAW + JPEG.
- **4-frame noise reduction:** captures a short RAW burst and combines aligned Bayer data to reduce noise. The original base DNG can be retained.
- **3-frame HDR:** captures a bracket at -2, 0 and +2 EV, then combines the exposures. The base DNG can also be retained.
- **Ultra HDR JPEG:** uses the camera's JPEG_R output where the device and Android version support it.

These modes involve different trade-offs. Multi-frame capture is more sensitive to subject movement than a single exposure, so it is not a replacement for every situation.

### Viewfinder tools

The shooting interface includes:

- RGB and luma histograms, including clipping information
- Exposure zebras
- Focus peaking
- Gyroscope horizon level
- Rule-of-thirds and Phi grids
- Floating manual controls
- A small set of colour looks: Natural, Master Film, Master Rich, Cinema Warm and Mono Classic

### Camera diagnostics

The built-in inspector reports what the device actually exposes through Camera2, including:

- Logical and physical camera IDs
- Sensor and active-array dimensions
- Exposure and ISO ranges
- RAW and JPEG output sizes
- Camera2 request capabilities and keys
- Camera extensions and JPEG_R availability

Reports can be exported as a plain-text file. This is useful because Pixel models—and sometimes individual lenses on the same phone—do not expose identical capabilities.

---

## Pixel 10a notes

The Pixel 10a is the main device used for development and hardware verification.

Its camera HAL exposes binned RAW capture on the rear cameras:

| Lens | Camera2 RAW size |
| --- | ---: |
| Main wide (1×) | 4000 × 3000 |
| Ultrawide (0.6×) | 4208 × 3120 |

The Pixel 10a does **not** expose the `ULTRA_HIGH_RESOLUTION_SENSOR` capability in the tested configuration. That means MasterCam does not show a 50 MP / maximum-resolution RAW option on this device. The advertised sensor megapixel count should not be confused with the RAW output size available to third-party apps.

MasterCam discovers lenses and capabilities at runtime. It does not assume that every Pixel has the same camera layout or supports every capture mode.

### Device coverage

The device catalog includes Pixel models from the original Pixel generation through the Pixel 10 series, including A-series, Pro, Fold and Tablet models.

That catalog helps identify devices and organise capability checks; it is not a claim that every model has been physically tested. The Pixel 10a is the currently verified reference device. Other models need testing on their own hardware.

---

## Privacy

The app currently requests camera access only.

- No internet permission
- No analytics or telemetry
- No accounts
- No ads

Camera access is used to operate the camera and inspect its capabilities.

---

## Get the app

The latest beta build is available on the [GitHub Releases page](https://github.com/Sahilj-770/MasterCam/releases).

[Download MasterCam v1.0.0-beta.1](https://github.com/Sahilj-770/MasterCam/releases/tag/v1.0.0-beta.1)

This is a beta release. Expect rough edges, and treat device-dependent features as experimental until tested on your phone.

---

## Build from source

### Requirements

- JDK 17 or newer
- Android SDK with API 37
- Android Studio or another Gradle-compatible environment

The Gradle wrapper is included.

Build and run the unit tests:

```bash
./gradlew testDebugUnitTest assembleDebug
```

The debug APK is written under:

```
app/build/outputs/apk/debug/
```

### Build a signed release

Provide the signing values through environment variables. Keep your keystore and passwords out of the repository.

**macOS / Linux**

```bash
export PIXEL_MASTER_KEYSTORE_PATH=/path/to/release.jks
export PIXEL_MASTER_KEYSTORE_PASSWORD=your_store_password
export PIXEL_MASTER_KEY_ALIAS=your_key_alias
export PIXEL_MASTER_KEY_PASSWORD=your_key_password

./gradlew assembleRelease
```

**Windows PowerShell**

```powershell
$env:PIXEL_MASTER_KEYSTORE_PATH="C:\path\to\release.jks"
$env:PIXEL_MASTER_KEYSTORE_PASSWORD="your_store_password"
$env:PIXEL_MASTER_KEY_ALIAS="your_key_alias"
$env:PIXEL_MASTER_KEY_PASSWORD="your_key_password"

.gradlew assembleRelease
```

If the signing variables are not provided, configure a release signing key before distributing a release build.

---

## A note on compatibility

Camera2 is a device-facing API, not a promise that every camera implements every feature. RAW sizes, manual controls, physical-camera routing, stabilisation modes and high-resolution streams are reported by the device's camera HAL.

For that reason, MasterCam checks capabilities at runtime and adapts its controls to the selected camera. If something is missing on a particular phone, it should be treated as a hardware limitation until a device-specific test proves otherwise.

---

## Development

MasterCam is being developed as a native Android app in Kotlin with Jetpack Compose and Camera2. The focus is on direct capture control and understanding the image data coming from the phone—not on adding a large set of presets for the sake of it.

Issues, device reports and reproducible camera bugs are useful. If you report a problem, include your Pixel model, Android version, selected lens and the exported camera capability report where possible.

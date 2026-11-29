# FocalPeek

**See what your lens would frame — using your phone as the viewfinder.**

FocalPeek simulates the field of view of a DSLR/mirrorless camera body with any
lens and teleconverter by cropping your phone's live camera feed to the
corresponding angle of view. Point your phone at a scene and see — in real time
— what a 400 mm on full frame, or a 24 mm on Micro Four Thirds, would capture.

## Features

- **Live simulation** — full-screen phone camera preview cropped to the target
  angle of view, with an overlay showing simulated focal length, 35 mm
  equivalent, FOV in degrees, which phone camera is used, and the digital
  crop factor.
- **Profiles** — camera bodies (sensor dimensions), lenses (fixed or zoom) and
  teleconverters (none / 1.4x / 2.0x). Shipped presets include the Sony A7C II,
  generic Sony/Canon APS-C and MFT bodies, plus a 24-70, 24-105, 70-200,
  100-400, 50, 200 and 400 mm. Add, edit and delete your own, and import or
  export the whole set as JSON.
- **A/B comparison** — save two setups and tap to flip between them in the
  live preview (e.g. 70-200 at 135 mm vs. 100-400 at 300 mm).
- **3:2 framing lines** — optional viewfinder framing grid with rule-of-thirds
  overlay.
- **Calibration** — take a photo of an object with a known length at a known
  distance, mark both ends of that length on the photo (any direction, with a
  magnifier for precise placement), and FocalPeek derives the real FOV of
  each phone camera and stores a per-camera correction factor. A manual
  35 mm-equivalent override per camera is also available.
- **Capture** — the shutter saves a screenshot of the current frame with the
  full setup (body, lens, focal, TC, FOV, phone camera, zoom) burned into an
  info strip, stored in *Pictures/FocalPeek*.
- **Camera debug screen** — lists every camera on the device (including
  logical multi-camera setups and their physical modules on API 31+) with
  sensor size, active array, max digital zoom and the computed H/V/D FOV and
  35 mm equivalent.
- Dark theme by default, adaptive launcher icon (viewfinder + lens).

## How the math works

Everything is based on the **angle-of-view formula**

```
FOV = 2 · atan( sensorSize / (2 · focalLength) )
```

with the 36 × 24 mm full-frame reference (diagonal 43.2666 mm), not on simple
focal-length ratios:

1. **Equivalent focal length** = lens focal × teleconverter factor × body crop
   factor, where the crop factor is `43.2666 mm / body sensor diagonal`.
2. **Target view** — the horizontal/vertical/diagonal FOV of that equivalent
   focal length on the 36 × 24 mm reference sensor.
3. **Phone camera selection** — only cameras whose horizontal FOV is at least
   as wide as the target are eligible, so the app only ever *crops* (never
   upscales). Among the eligible cameras the **narrowest** one wins, because it
   needs the least digital crop and keeps the most image quality.
4. **Digital zoom** — `tan(phoneHFOV / 2) / tan(targetHFOV / 2)`, applied via
   `CONTROL_ZOOM_RATIO` (API 30+) with a centered `SCALER_CROP_REGION`
   fallback on older APIs. If the target is wider than every camera, the
   widest camera is used and the app shows a "wider than your phone can
   show" warning overlay.

The pure math lives in `app/src/main/java/com/focalpeek/math/SimulationMath.kt`
and is covered by unit tests
(`app/src/test/java/com/focalpeek/SimulationMathTest.kt`, e.g. 400 mm on full
frame ≈ 5.2° horizontal FOV).

## Calibration

Camera2 reports FOV-relevant values that can deviate from reality (sensor
reticle size, per-device tuning). The calibration screen measures the true
field of view:

1. Place an object with a **known length** (e.g. an A4 sheet: 297 mm) flat
   and facing the camera, and measure its **distance** from the phone camera.
2. Take a calibration photo (1x zoom, full sensor view).
3. Mark both ends of the known length on the frozen photo as points A and B.
   Taps place a point; drags move the nearest point relative to the finger,
   with a magnifier.
4. FocalPeek uses the pinhole model: a length L at distance D spans
   `f = pixelLength · D / L` pixels of focal length, which gives the real
   FOV along the sensor's long side, `2 · atan(longSidePx / 2 / f)`, and a
   correction factor that is applied to that camera in the main simulation.

For best results keep the object near the image center (lens distortion is
smallest there) and the phone parallel to it.

Zoom is locked at 1x during calibration. A manual equivalent-focal override
per camera is available as a quick alternative.

## Limitations

- **Digital crop, not optical** — zooming in by cropping reduces effective
  resolution and image quality; results are a framing guide, not a proof of
  photo quality.
- **No depth of field or bokeh** — the phone's sensor and optics stay in
  place; only the field of view changes.
- **Per-device camera values** — sensor sizes, active arrays and zoom limits
  are read from `CameraCharacteristics` at runtime and differ between phone
  models (and, for multi-camera setups, between their physical modules).
- **No per-camera optical distortion modeling** — wide-angle distortion of
  phone lenses is not compensated.

## Building

Requires JDK 17 and the Android SDK (compileSdk 36, minSdk 28).

```sh
./gradlew assembleDebug        # build the debug APK
./gradlew testDebugUnitTest    # run the FOV/crop math unit tests
./gradlew installDebug         # install on a connected device
```

The APK ends up in `app/build/outputs/apk/debug/app-debug.apk`.

### Releases

GitHub Actions builds the APK for every push and pull request. When a push to
`main` carries a `versionName` (in `app/build.gradle.kts`) that has no tag yet,
the workflow creates the tag `v<versionName>` and a GitHub release with the
APK attached. To ship a new version, bump `versionName`/`versionCode` and
merge to `main`. Releases are debug-signed.

## Privacy

Everything runs on-device. Profile data and calibration factors are stored
locally (DataStore). No network access.

## License

[MIT](LICENSE)

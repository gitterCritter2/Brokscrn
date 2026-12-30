# Tilt Mouse 2.0

Android Studio source project for an accessibility-based tilt pointer.

## Build
Open this folder in Android Studio (Giraffe or newer), allow Gradle sync, then Build > Build Bundle(s) / APK(s) > Build APK(s).
Requires Android SDK Platform 35 and Android Gradle Plugin 8.9.1. This workspace does not contain the Android SDK/Gradle, so no APK is included.

## Setup
1. Install the generated APK.
2. Open Tilt Mouse and enable its Accessibility Service in Android Settings > Accessibility.
3. Grant Modify System Settings only if you want manual rotation buttons.
4. Return to Tilt Mouse and save settings.
5. Use the floating palette for Back, Home, Recents, cursor lock, cursor visibility and blocker toggle.

## Controls
- Volume Up short press: click; double press: double-click.
- Volume Up hold: long-press if stationary; if you tilt while holding, the recorded cursor path is dispatched as a drag when you release (the drag is replayed on release, not streamed live).
- Volume Down: recalibrate.
- Volume Up + Volume Down together: emergency disable all blockers.
- In relative mode, tilt nudges the cursor; in absolute mode, tilt maps angle to screen position.
- Touch-block rectangles use x,y,width,height percentages, semicolon-separated.
- Turn on the blocker editor and drag a rectangle to move it; drag its bottom-right handle to resize.
- Blocker coordinates are persisted as percentages.

## Important limitations
- Android accessibility key filtering can conflict with other accessibility services and OEM/system volume-key handling.
- Android/system UI and some secure surfaces may reject accessibility gestures or overlays.
- Orientation requests can be overridden by the device or foreground application.
- The editor's touch-blocking windows are intentionally touchable while editor mode is enabled; leave editor mode to block touches.
- This project is source code, not a tested APK. Build and test on the target phone before depending on it.

## Optional cloud build using GitHub Actions
The project includes `.github/workflows/build-apk.yml`. Upload the project contents to a GitHub repository, then open Actions and run **Build Tilt Mouse APK**. Download the `tilt-mouse-debug-apk` artifact from the completed workflow. This produces a debug APK; it is not a Play Store release-signed APK.

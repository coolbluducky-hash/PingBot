# NetHUD for Meta Quest 3S

NetHUD is a native Android monitoring app project for Meta Quest. It is not an HTML app or WebView.

## Current monitoring scope

- TCP connection-time probe labelled **TCP RTT** (not raw ICMP ping)
- Jitter calculated from recent TCP RTT samples
- Failed-probe percentage labelled **Probe Loss**
- Headset-wide RX/TX traffic rates
- Wi-Fi RSSI and reported link speed
- Floating Android overlay and control panel

These values are not GILLA's internal game-ping variable. NetHUD does not access another app's private memory. A genuine game ping requires official game telemetry or another supported integration.

## Cloud build

The GitHub Actions workflow in `.github/workflows/build-apk.yml` builds the native APK in GitHub's cloud. It runs on pushes to `main` and can also be started manually. It uploads a workflow artifact and publishes a GitHub Release containing `NetHUD-Quest.apk`.

The complete Android Studio project is stored in `NetHUD_Quest_CloudBuild.zip`; the workflow extracts it before building.

## Important Quest compatibility note

The app uses Android's standard `SYSTEM_ALERT_WINDOW` / `TYPE_APPLICATION_OVERLAY` mechanism. Whether Horizon OS displays that overlay over a fully immersive VR title must be tested on the target Quest OS version. This is not Meta's privileged OVR Metrics compositor overlay.

The APK is a debug-signed development build, not a Meta Store release. No APK build or Quest device test is claimed until the Actions run and headset installation have completed.

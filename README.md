# NetHUD — Quest 3S network monitor

NetHUD is a native Android app for Meta Quest. GitHub Actions builds the APK, so the project does not require a local PC build environment.

## Quest-native 2D panel

This build uses a Horizon OS 2D panel activity instead of an Android floating window. It does not request SYSTEM_ALERT_WINDOW, create a TYPE_APPLICATION_OVERLAY, or place a window over the system UI.

The activity is registered as both a normal 2D launcher activity and an OVERLAY_LAUNCHER activity. Meta's Hybrid Apps documentation describes this as the supported way to launch a 2D panel over an already-running immersive app.

### Open it over a game

1. Install NetHUD on the Quest 3S.
2. Start the immersive app or game you want to monitor.
3. Open the Quest universal menu and launch NetHUD from the app library.
4. Horizon OS should present NetHUD as a flat 2D panel over the immersive app. The Meta menu and controller input remain managed by Horizon OS.

The panel's default size is 900 × 600 dp. The app contains no drag handles or corner-position buttons. Horizon OS owns the panel window and may provide its own panel movement or resizing controls; an ordinary 2D activity cannot force a head-locked, pixel-perfect position over every third-party immersive app.

## Measurements

- TCP RTT: time to establish a TCP connection to 1.1.1.1:443. This is not raw ICMP ping and is not the game's internal ping.
- Average: mean of the latest 30 successful TCP connection samples.
- Jitter: mean absolute difference between consecutive successful samples.
- Probe loss: failed probes among the latest 30 attempts.
- Download/upload: headset-wide TrafficStats byte-counter rates, not per-game traffic.
- Wi-Fi: Android-reported signal strength and link speed.

The app does not read GILLA's private memory or internal telemetry. Game-specific ping requires an official game-provided metric or another authorized integration.

## Cloud build and install

1. Open the repository's Actions tab.
2. Select Build NetHUD APK and choose Run workflow, or push a commit to main.
3. Download NetHUD-Quest.apk from the successful run's Artifacts or from the GitHub Release.
4. On the Quest 3S, download the APK in Quest Browser and open it from the Files app to install.

This is a development APK signed by GitHub Actions, not a Meta Store release.

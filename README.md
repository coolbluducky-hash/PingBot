# NetHUD — Quest 3S network HUD

Native Android application source for Meta Quest. The APK is compiled by GitHub Actions; no local PC build environment is required.

## Cloud build

1. Open the repository's **Actions** tab.
2. Select **Build NetHUD APK** and choose **Run workflow**, or push a commit to `main`.
3. Wait for the run to complete successfully.
4. Download `NetHUD-Quest.apk` from the run's Artifacts or from the GitHub Release.

## Install on Quest

On the Quest 3S, download the APK in Quest Browser, then open it from the Files app and approve Android's package installation prompt. Depending on Horizon OS, use a trusted Quest-compatible APK installer if Files does not offer the package installer.

Launch NetHUD, grant **Display over other apps** permission, and tap **Start network HUD**. The overlay is draggable. **Toggle touch-through** makes it ignore touch input; toggle it again to move the overlay.

## Measurement definitions

- **TCP RTT:** connection time to `1.1.1.1:443`, not raw ICMP ping and not the game's internal ping.
- **Jitter:** average absolute change between recent successful TCP RTT samples.
- **Probe loss:** failed TCP connection probes in the recent 20-sample window.
- **Download/upload:** headset-wide byte-counter rates, not game-only traffic.
- **Wi-Fi:** Android-reported RSSI and link rate.

The app does not read GILLA's private memory or internal telemetry. Game-specific ping requires an official game-provided metric or another authorized integration.

## Compatibility

The overlay uses Android `SYSTEM_ALERT_WINDOW` / `TYPE_APPLICATION_OVERLAY`. Horizon OS may restrict whether standard Android overlays appear over fully immersive VR apps. This needs on-headset testing; the implementation is not Meta's privileged OVR Metrics compositor overlay.

This is a development APK signed by GitHub Actions. It is not a Meta Store release.

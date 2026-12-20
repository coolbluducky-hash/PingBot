# NetHUD — Quest network monitor

NetHUD is an Android app for Meta Quest. GitHub Actions builds a debug APK.

## Current features

- **TCP latency estimate:** checks Cloudflare (1.1.1.1:443), Google Public DNS (8.8.8.8:443), and Quad9 (9.9.9.9:443) every two seconds. The large reading is the median of responding endpoints.
- **Average and jitter estimate:** rolling average and mean absolute change between successful samples.
- **Endpoint check failures:** percentage of failed TCP connection attempts. This is not ICMP packet loss.
- **Latency graph:** last 60 samples.
- **On-demand download/upload test:** the button downloads 12 MB and uploads 4 MB to Cloudflare's public speed-test endpoint, then calculates throughput in Mbps. This is a short test, not a continuous measurement.

## Accuracy notes

The latency number is TCP connection time to public endpoints, not raw ICMP ping and not GILLA's game/server ping. It can differ from the latency shown inside a game.

The speed test is a real throughput measurement during the test window. It uses Cloudflare's public test service and transfers approximately 16 MB total per run. Results depend on Wi-Fi conditions, server routing, and other network activity. It is not run automatically.

## Quest display limitation

**This revision is still a normal Quest 2D Android panel. It is not yet an OpenXR immersive app and it is not a head-locked compositor layer.** The previous Android panel must not be described as a head-locked HUD. A true standalone head-locked version requires an OpenXR session, stereo rendering, and a view-anchored composition layer; adding an Android overlay intent or changing the manifest alone does not implement that.

It also does not overlay GILLA or other immersive apps.

## Build and install

1. Open the repository's Actions tab.
2. Select **Build NetHUD APK** and choose **Run workflow**, or push a commit to `main`.
3. Download `NetHUD-Quest.apk` from the successful workflow run's Artifacts or its GitHub Release.
4. Install the APK on Quest 3S.

This is a debug-signed development build, not a Meta Store release.

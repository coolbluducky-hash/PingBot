# NetHUD — Quest 3S network monitor

NetHUD is a native Android app for Meta Quest. GitHub Actions builds the APK, so a local PC build environment is not required.

## What it measures

- **Internet RTT estimate:** every 2 seconds, NetHUD opens TCP connections to Cloudflare (1.1.1.1:443), Google Public DNS (8.8.8.8:443), and Quad9 (9.9.9.9:443) in parallel. The displayed reading is the median of the endpoints that answer.
- **Average:** mean of the latest 30 successful median samples.
- **Jitter:** mean absolute change between consecutive successful median samples.
- **Check fail:** the percentage of failed endpoint checks in the latest 30 samples. This is not ICMP packet loss.
- **Latency history:** the latest 60 median samples.
- **Download/upload:** headset-wide Android traffic-counter rates. Other apps and system activity may contribute.
- **Wi-Fi:** Android-reported signal strength and link speed, when Horizon OS makes those values available.

### Important accuracy limits

The RTT value measures the time needed to complete a TCP connection to public internet endpoints. It is a useful connection-latency estimate, but it is not a raw ICMP ping and it is not the ping reported by GILLA VR. Different routes, endpoint load, and Wi-Fi conditions can affect the result. GILLA's actual match/server ping can only be shown if GILLA exposes that value through an official interface or its developers integrate a telemetry feed.

The traffic rates are device-wide, not per-game. The check-fail percentage describes failed TCP connection attempts, not packet loss across the game connection.

## Quest display behavior

NetHUD uses a Quest 2D activity and overlay-launcher registration. It does not request `SYSTEM_ALERT_WINDOW`, create a `TYPE_APPLICATION_OVERLAY`, or draw over the system menu. Horizon OS controls how the panel is presented. This is not the same as Meta's privileged OVR Metrics persistent HUD, and it cannot guarantee a head-locked overlay above every third-party immersive app.

Sampling continues while the panel activity temporarily loses focus, as long as Android keeps the app process alive. Closing the app or the OS stopping its process ends sampling.

## Build and install

1. Open the repository's Actions tab.
2. Select **Build NetHUD APK** and choose **Run workflow**, or push a commit to `main`.
3. Download `NetHUD-Quest.apk` from the successful run's Artifacts or from the GitHub Release.
4. On Quest 3S, download the APK in Quest Browser and open it from the Files app to install.

This is a debug-signed development APK, not a Meta Store release.


## Head-locked Meta HUD control

The dashboard includes controls that send Meta's documented OVR Metrics Tool broadcast commands to enable or disable its persistent overlay. The enable command requests head-locked mode, a centered yaw, and a comfortable viewing distance.

This invokes Meta's own system overlay; it does **not** convert the NetHUD dashboard panel into a head-locked window. The Meta overlay displays the metrics selected in OVR Metrics Tool and does not receive NetHUD's external RTT readings. A separate app cannot publish arbitrary ping values into that HUD through the documented broadcast interface. If the command is blocked by Horizon OS, enable **Persistent Overlay** in OVR Metrics Tool and turn on **Lock Overlay To Head** in its settings.


## Opening the official head-locked HUD

NetHUD's **OPEN META OVR METRICS SETTINGS** button launches Meta's OVR Metrics Tool using its documented `omms://app` deep link. In Meta's app, enable **Persistent Overlay** and leave **Lock Overlay To Head** enabled (the default). The OVR overlay then follows the headset over running apps.

NetHUD does not attempt to send the OVR Metrics broadcast from its own app process. Meta documents those commands as ADB shell commands, not as a third-party app API; a normal app cannot grant itself shell or system privileges. The official OVR overlay can show Meta's built-in performance metrics, but it cannot receive NetHUD's external network latency values through this interface.

package com.mrducky.nethud;

import android.app.Activity;
import android.content.Context;
import android.content.ComponentName;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.net.wifi.WifiInfo;
import android.net.wifi.WifiManager;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.TextView;
import android.widget.Toast;

import java.io.InputStream;
import java.io.OutputStream;
import java.net.HttpURLConnection;
import java.net.InetSocketAddress;
import java.net.Socket;
import java.net.URL;
import java.util.ArrayDeque;
import java.util.ArrayList;
import java.util.Collections;
import java.util.Deque;
import java.util.List;
import java.util.Locale;
import java.util.concurrent.Callable;
import java.util.concurrent.ExecutorService;
import java.util.concurrent.Executors;
import java.util.concurrent.Future;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;

public class MainActivity extends Activity {
    private static final ProbeTarget[] TARGETS = {
            new ProbeTarget("CF", "1.1.1.1", 443),
            new ProbeTarget("GOOG", "8.8.8.8", 443),
            new ProbeTarget("QUAD9", "9.9.9.9", 443)
    };

    private static final long SAMPLE_INTERVAL_SECONDS = 2L;
    private static final String META_METRICS_PACKAGE =
            "com.oculus.ovrmonitormetricsservice";
    private static final String META_METRICS_RECEIVER =
            "com.oculus.ovrmonitormetricsservice.SettingsBroadcastReceiver";

    private final Handler mainHandler = new Handler(Looper.getMainLooper());
    private final Object historyLock = new Object();
    private final Deque<Long> successfulRtts = new ArrayDeque<>();
    private final Deque<Long> graphSamples = new ArrayDeque<>();
    private final Deque<Integer> failedProbeCounts = new ArrayDeque<>();

    private final ExecutorService probePool =
            Executors.newFixedThreadPool(TARGETS.length);
    private final ExecutorService speedTestExecutor =
            Executors.newSingleThreadExecutor();
    private NetHudOverlayView dashboard;
    private TextView status;
    private TextView speedTestStatus;
    private Button speedTestButton;
    private ScheduledExecutorService sampler;
    private volatile double downloadMbps = -1;
    private volatile double uploadMbps = -1;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        buildUi();
    }

    @Override
    protected void onResume() {
        super.onResume();
        startSampler();
    }

    @Override
    protected void onPause() {
        // Keep sampling while the Quest panel temporarily loses focus.
        // The OS can still stop the process; this is not a permanent service.
        super.onPause();
    }

    @Override
    protected void onDestroy() {
        stopSampler();
        probePool.shutdownNow();
        speedTestExecutor.shutdownNow();
        dashboard = null;
        super.onDestroy();
    }

    private int dp(float value) {
        return (int) (value * getResources().getDisplayMetrics().density + 0.5f);
    }

    private void buildUi() {
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setGravity(Gravity.CENTER_HORIZONTAL);
        root.setPadding(dp(22), dp(16), dp(22), dp(14));
        root.setBackgroundColor(0xFF0B111A);

        LinearLayout header = new LinearLayout(this);
        header.setGravity(Gravity.CENTER_VERTICAL);
        header.setOrientation(LinearLayout.HORIZONTAL);

        TextView title = new TextView(this);
        title.setText("NET HUD");
        title.setTextColor(0xFFF2F6FC);
        title.setTextSize(22);
        title.setLetterSpacing(0.08f);
        title.setTypeface(null, android.graphics.Typeface.BOLD);
        header.addView(title, new LinearLayout.LayoutParams(0, -2, 1));

        status = new TextView(this);
        status.setText("STARTING");
        status.setTextColor(0xFF55D6A3);
        status.setTextSize(13);
        status.setGravity(Gravity.RIGHT | Gravity.CENTER_VERTICAL);
        header.addView(status, new LinearLayout.LayoutParams(-2, -2));
        root.addView(header, new LinearLayout.LayoutParams(-1, dp(36)));

        TextView subtitle = new TextView(this);
        subtitle.setText("LIVE NETWORK TELEMETRY  •  2 SECOND SAMPLES");
        subtitle.setTextColor(0xFF8FA3B9);
        subtitle.setTextSize(11);
        subtitle.setPadding(0, dp(2), 0, dp(10));
        root.addView(subtitle, new LinearLayout.LayoutParams(-1, -2));

        speedTestButton = new Button(this);
        speedTestButton.setText("RUN INTERNET SPEED TEST");
        speedTestButton.setTextSize(13);
        speedTestButton.setOnClickListener(v -> runSpeedTest());
        root.addView(speedTestButton,
                new LinearLayout.LayoutParams(-1, dp(48)));

        speedTestStatus = new TextView(this);
        speedTestStatus.setText("Speed test has not been run");
        speedTestStatus.setTextColor(0xFF91A7BE);
        speedTestStatus.setTextSize(10);
        speedTestStatus.setGravity(Gravity.CENTER);
        speedTestStatus.setPadding(0, dp(2), 0, dp(7));
        root.addView(speedTestStatus, new LinearLayout.LayoutParams(-1, -2));

        dashboard = new NetHudOverlayView(this);
        LinearLayout.LayoutParams dashboardParams =
                new LinearLayout.LayoutParams(-1, 0, 1);
        root.addView(dashboard, dashboardParams);

        TextView footer = new TextView(this);
        footer.setText("TCP latency estimate  •  Speed test uses Cloudflare's public test endpoint");
        footer.setTextColor(0xFF8293A7);
        footer.setTextSize(11);
        footer.setGravity(Gravity.CENTER);
        footer.setPadding(0, dp(8), 0, 0);
        root.addView(footer, new LinearLayout.LayoutParams(-1, -2));

        setContentView(root);
    }

    private void openOvrMetricsSettings() {
        // Meta documents the omms://app deep link as the supported way
        // to open OVR Metrics Tool. Configuration is performed in Meta's UI.
        Intent intent = new Intent(Intent.ACTION_VIEW,
                android.net.Uri.parse("omms://app"));
        intent.setPackage(META_METRICS_PACKAGE);
        try {
            startActivity(intent);
        } catch (android.content.ActivityNotFoundException missing) {
            Toast.makeText(this,
                    "OVR Metrics Tool was not found. Install it from the Meta Horizon Store first.",
                    Toast.LENGTH_LONG).show();
        } catch (SecurityException denied) {
            Toast.makeText(this,
                    "Horizon OS did not allow OVR Metrics Tool to open.",
                    Toast.LENGTH_LONG).show();
        }
    }

    private void startSampler() {
        if (sampler != null && !sampler.isShutdown()) return;
        if (probePool.isShutdown()) return;

        status.setText("CHECKING");
        sampler = Executors.newSingleThreadScheduledExecutor();
        sampler.scheduleWithFixedDelay(
                this::sample, 0, SAMPLE_INTERVAL_SECONDS, TimeUnit.SECONDS);
    }

    private void stopSampler() {
        if (sampler != null) {
            sampler.shutdownNow();
            sampler = null;
        }
        if (status != null) status.setText("PAUSED");
    }

    private void sample() {
        List<Callable<ProbeResult>> tasks = new ArrayList<>();
        for (ProbeTarget target : TARGETS) {
            tasks.add(() -> probeTcp(target));
        }

        List<Future<ProbeResult>> futures;
        try {
            futures = probePool.invokeAll(tasks, 1200, TimeUnit.MILLISECONDS);
        } catch (InterruptedException interrupted) {
            Thread.currentThread().interrupt();
            return;
        }

        List<Long> successfulTargets = new ArrayList<>();
        StringBuilder targetSummary = new StringBuilder();
        int failedThisSample = 0;

        for (int i = 0; i < TARGETS.length; i++) {
            ProbeResult result = null;
            Future<ProbeResult> future = futures.get(i);
            if (!future.isCancelled()) {
                try {
                    result = future.get();
                } catch (Exception ignored) {
                    // Treat a failed task as an unsuccessful endpoint check.
                }
            }

            if (targetSummary.length() > 0) targetSummary.append("    ");
            targetSummary.append(TARGETS[i].label).append(' ');
            if (result != null && result.rttMillis >= 0) {
                successfulTargets.add(result.rttMillis);
                targetSummary.append(result.rttMillis).append(" ms");
            } else {
                failedThisSample++;
                targetSummary.append("—");
            }
        }

        long sampleMedian = -1;
        if (!successfulTargets.isEmpty()) {
            Collections.sort(successfulTargets);
            int middle = successfulTargets.size() / 2;
            if (successfulTargets.size() % 2 == 1) {
                sampleMedian = successfulTargets.get(middle);
            } else {
                sampleMedian = (successfulTargets.get(middle - 1)
                        + successfulTargets.get(middle)) / 2L;
            }
        }

        long[] history;
        double average = 0;
        double jitter = 0;
        double failedRate;
        synchronized (historyLock) {
            graphSamples.addLast(sampleMedian);
            failedProbeCounts.addLast(failedThisSample);
            if (sampleMedian >= 0) successfulRtts.addLast(sampleMedian);

            while (graphSamples.size() > 60) graphSamples.removeFirst();
            while (successfulRtts.size() > 30) successfulRtts.removeFirst();
            while (failedProbeCounts.size() > 30) failedProbeCounts.removeFirst();

            if (!successfulRtts.isEmpty()) {
                long sum = 0;
                for (long value : successfulRtts) sum += value;
                average = sum / (double) successfulRtts.size();

                if (successfulRtts.size() > 1) {
                    long previous = -1;
                    double differenceSum = 0;
                    int differenceCount = 0;
                    for (long value : successfulRtts) {
                        if (previous >= 0) {
                            differenceSum += Math.abs(value - previous);
                            differenceCount++;
                        }
                        previous = value;
                    }
                    if (differenceCount > 0) {
                        jitter = differenceSum / differenceCount;
                    }
                }
            }

            int failedTotal = 0;
            for (int value : failedProbeCounts) failedTotal += value;
            int totalChecks = failedProbeCounts.size() * TARGETS.length;
            failedRate = totalChecks == 0 ? 0
                    : failedTotal * 100.0 / totalChecks;

            history = new long[graphSamples.size()];
            int index = 0;
            for (long value : graphSamples) history[index++] = value;
        }

        int rssi = -127;
        int linkSpeed = -1;
        try {
            WifiManager wifiManager =
                    (WifiManager) getApplicationContext()
                            .getSystemService(Context.WIFI_SERVICE);
            WifiInfo info = wifiManager == null ? null
                    : wifiManager.getConnectionInfo();
            if (info != null) {
                rssi = info.getRssi();
                linkSpeed = info.getLinkSpeed();
            }
        } catch (Exception ignored) {
            // Some Horizon OS builds may redact Wi-Fi details.
        }

        final String current = sampleMedian < 0
                ? "NO RESPONSE" : sampleMedian + " ms";
        final double fAverage = average;
        final double fJitter = jitter;
        final double fFailedRate = failedRate;
        final double fDown = downloadMbps;
        final double fUp = uploadMbps;
        final int fRssi = rssi;
        final int fLinkSpeed = linkSpeed;
        final long[] fHistory = history;
        final String fTargetSummary = targetSummary.toString();
        final int successes = successfulTargets.size();

        mainHandler.post(() -> {
            if (dashboard != null) {
                dashboard.setMetrics(current, fAverage, fJitter, fFailedRate,
                        fDown, fUp, fRssi, fLinkSpeed, fHistory,
                        fTargetSummary);
            }
            if (status != null) {
                status.setText("LIVE  •  " + successes + "/" + TARGETS.length
                        + " TARGETS RESPONDING");
            }
        });
    }


    private void runSpeedTest() {
        if (speedTestButton == null || speedTestStatus == null) return;
        speedTestButton.setEnabled(false);
        speedTestStatus.setText("Testing download, then upload...");
        speedTestStatus.setTextColor(0xFFFFD166);

        speedTestExecutor.execute(() -> {
            try {
                double down = measureDownloadMbps();
                mainHandler.post(() -> {
                    downloadMbps = down;
                    if (dashboard != null) {
                        dashboard.setSpeedTest(downloadMbps, uploadMbps,
                                "Download complete; testing upload");
                    }
                    if (speedTestStatus != null) {
                        speedTestStatus.setText("Download complete • Upload in progress");
                    }
                });

                double up = measureUploadMbps();
                uploadMbps = up;
                mainHandler.post(() -> {
                    if (dashboard != null) {
                        dashboard.setSpeedTest(downloadMbps, uploadMbps,
                                "Speed test complete");
                    }
                    if (speedTestStatus != null) {
                        speedTestStatus.setText(String.format(Locale.US,
                                "Completed • Down %.1f Mbps • Up %.1f Mbps",
                                downloadMbps, uploadMbps));
                        speedTestStatus.setTextColor(0xFF55D6A3);
                    }
                    if (speedTestButton != null) speedTestButton.setEnabled(true);
                });
            } catch (Exception error) {
                mainHandler.post(() -> {
                    if (speedTestStatus != null) {
                        speedTestStatus.setText("Speed test failed: "
                                + error.getClass().getSimpleName());
                        speedTestStatus.setTextColor(0xFFFF8D82);
                    }
                    if (speedTestButton != null) speedTestButton.setEnabled(true);
                    if (dashboard != null) {
                        dashboard.setSpeedTest(downloadMbps, uploadMbps,
                                "Speed test failed");
                    }
                });
            }
        });
    }

    private double measureDownloadMbps() throws Exception {
        HttpURLConnection connection = null;
        long started = System.nanoTime();
        long totalBytes = 0;
        try {
            URL url = new URL("https://speed.cloudflare.com/__down?bytes=12000000");
            connection = (HttpURLConnection) url.openConnection();
            connection.setRequestMethod("GET");
            connection.setConnectTimeout(10000);
            connection.setReadTimeout(30000);
            connection.setUseCaches(false);
            connection.setRequestProperty("Cache-Control", "no-cache");
            int code = connection.getResponseCode();
            if (code < 200 || code >= 300) {
                throw new IllegalStateException("Download server returned HTTP " + code);
            }
            byte[] buffer = new byte[64 * 1024];
            try (InputStream input = connection.getInputStream()) {
                int count;
                while ((count = input.read(buffer)) != -1) totalBytes += count;
            }
        } finally {
            if (connection != null) connection.disconnect();
        }
        double seconds = Math.max(0.001,
                (System.nanoTime() - started) / 1_000_000_000.0);
        return totalBytes * 8.0 / seconds / 1_000_000.0;
    }

    private double measureUploadMbps() throws Exception {
        final int payloadSize = 4 * 1024 * 1024;
        byte[] payload = new byte[payloadSize];
        HttpURLConnection connection = null;
        long started = System.nanoTime();
        try {
            URL url = new URL("https://speed.cloudflare.com/__up");
            connection = (HttpURLConnection) url.openConnection();
            connection.setRequestMethod("POST");
            connection.setConnectTimeout(10000);
            connection.setReadTimeout(30000);
            connection.setDoOutput(true);
            connection.setUseCaches(false);
            connection.setFixedLengthStreamingMode(payload.length);
            connection.setRequestProperty("Content-Type", "application/octet-stream");
            connection.setRequestProperty("Cache-Control", "no-cache");
            try (OutputStream output = connection.getOutputStream()) {
                output.write(payload);
                output.flush();
            }
            int code = connection.getResponseCode();
            if (code < 200 || code >= 300) {
                throw new IllegalStateException("Upload server returned HTTP " + code);
            }
            try (InputStream response = connection.getInputStream()) {
                byte[] discard = new byte[1024];
                while (response.read(discard) != -1) { /* consume response */ }
            }
        } finally {
            if (connection != null) connection.disconnect();
        }
        double seconds = Math.max(0.001,
                (System.nanoTime() - started) / 1_000_000_000.0);
        return payloadSize * 8.0 / seconds / 1_000_000.0;
    }

    private ProbeResult probeTcp(ProbeTarget target) {
        long start = System.nanoTime();
        try (Socket socket = new Socket()) {
            socket.connect(new InetSocketAddress(target.address, target.port), 1000);
            long elapsed = TimeUnit.NANOSECONDS.toMillis(
                    System.nanoTime() - start);
            return new ProbeResult(target, elapsed);
        } catch (Exception ignored) {
            return new ProbeResult(target, -1);
        }
    }

    private static final class ProbeTarget {
        final String label;
        final String address;
        final int port;

        ProbeTarget(String label, String address, int port) {
            this.label = label;
            this.address = address;
            this.port = port;
        }
    }

    private static final class ProbeResult {
        final ProbeTarget target;
        final long rttMillis;

        ProbeResult(ProbeTarget target, long rttMillis) {
            this.target = target;
            this.rttMillis = rttMillis;
        }
    }
}

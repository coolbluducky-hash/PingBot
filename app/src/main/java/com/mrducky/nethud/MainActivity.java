package com.mrducky.nethud;

import android.app.Activity;
import android.content.Context;
import android.content.ComponentName;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.net.TrafficStats;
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

import java.net.InetSocketAddress;
import java.net.Socket;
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
    private NetHudOverlayView dashboard;
    private TextView status;
    private ScheduledExecutorService sampler;
    private long lastRx = -1;
    private long lastTx = -1;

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

        TextView overlayLabel = new TextView(this);
        overlayLabel.setText("HEAD-LOCKED SYSTEM HUD");
        overlayLabel.setTextColor(0xFF91A7BE);
        overlayLabel.setTextSize(11);
        overlayLabel.setTypeface(null, android.graphics.Typeface.BOLD);
        overlayLabel.setPadding(0, dp(2), 0, dp(5));
        root.addView(overlayLabel, new LinearLayout.LayoutParams(-1, -2));

        LinearLayout overlayButtons = new LinearLayout(this);
        overlayButtons.setOrientation(LinearLayout.HORIZONTAL);
        overlayButtons.setGravity(Gravity.CENTER_VERTICAL);

        Button pinHud = new Button(this);
        pinHud.setText("PIN META HUD TO VIEW");
        pinHud.setTextSize(12);
        pinHud.setOnClickListener(v -> sendMetaOverlayCommand(true));
        overlayButtons.addView(pinHud,
                new LinearLayout.LayoutParams(0, dp(44), 1));

        Button hideHud = new Button(this);
        hideHud.setText("HIDE META HUD");
        hideHud.setTextSize(12);
        hideHud.setOnClickListener(v -> sendMetaOverlayCommand(false));
        LinearLayout.LayoutParams hideParams =
                new LinearLayout.LayoutParams(0, dp(44), 1);
        hideParams.leftMargin = dp(8);
        overlayButtons.addView(hideHud, hideParams);

        root.addView(overlayButtons,
                new LinearLayout.LayoutParams(-1, dp(48)));

        TextView overlayNote = new TextView(this);
        overlayNote.setText("Uses Meta's OVR Metrics overlay. It follows your head, but shows Meta system stats—not NetHUD's ping.");
        overlayNote.setTextColor(0xFF8293A7);
        overlayNote.setTextSize(10);
        overlayNote.setPadding(0, dp(1), 0, dp(7));
        root.addView(overlayNote, new LinearLayout.LayoutParams(-1, -2));

        dashboard = new NetHudOverlayView(this);
        LinearLayout.LayoutParams dashboardParams =
                new LinearLayout.LayoutParams(-1, 0, 1);
        root.addView(dashboard, dashboardParams);

        TextView footer = new TextView(this);
        footer.setText("Device-wide traffic counters  •  Not specific to the game");
        footer.setTextColor(0xFF8293A7);
        footer.setTextSize(11);
        footer.setGravity(Gravity.CENTER);
        footer.setPadding(0, dp(8), 0, 0);
        root.addView(footer, new LinearLayout.LayoutParams(-1, -2));

        setContentView(root);
    }

    private void sendMetaOverlayCommand(boolean enable) {
        try {
            getPackageManager().getPackageInfo(META_METRICS_PACKAGE, 0);
        } catch (PackageManager.NameNotFoundException missing) {
            Toast.makeText(this,
                    "Meta OVR Metrics Tool is not installed on this headset.",
                    Toast.LENGTH_LONG).show();
            return;
        }

        String action = META_METRICS_PACKAGE + (enable
                ? ".ENABLE_OVERLAY" : ".DISABLE_OVERLAY");
        Intent command = new Intent(action);
        command.setComponent(new ComponentName(
                META_METRICS_PACKAGE, META_METRICS_RECEIVER));

        if (enable) {
            command.putExtra("headlocked", true);
            command.putExtra("pitch", 15.0f);
            command.putExtra("yaw", 0.0f);
            command.putExtra("scale", 1.0f);
            command.putExtra("distance", 0.8f);
        }

        try {
            sendBroadcast(command);
            Toast.makeText(this, enable
                    ? "Requested Meta's head-locked HUD. Check whether it appears over the game."
                    : "Requested Meta's HUD to close.",
                    Toast.LENGTH_LONG).show();
        } catch (SecurityException denied) {
            Toast.makeText(this,
                    "Horizon OS blocked the request. Enable the overlay in OVR Metrics Tool instead.",
                    Toast.LENGTH_LONG).show();
        } catch (RuntimeException error) {
            Toast.makeText(this,
                    "Could not contact the Meta Metrics service.",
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

        long rx = TrafficStats.getTotalRxBytes();
        long tx = TrafficStats.getTotalTxBytes();
        double down = lastRx < 0 || rx < 0 ? 0
                : Math.max(0, rx - lastRx) / 1024.0 / SAMPLE_INTERVAL_SECONDS;
        double up = lastTx < 0 || tx < 0 ? 0
                : Math.max(0, tx - lastTx) / 1024.0 / SAMPLE_INTERVAL_SECONDS;
        lastRx = rx;
        lastTx = tx;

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
        final double fDown = down;
        final double fUp = up;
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

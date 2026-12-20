package com.mrducky.nethud;

import android.app.Activity;
import android.content.Context;
import android.net.TrafficStats;
import android.net.wifi.WifiInfo;
import android.net.wifi.WifiManager;
import android.os.Bundle;
import android.os.Handler;
import android.os.Looper;
import android.view.Gravity;
import android.widget.LinearLayout;
import android.widget.TextView;

import java.net.InetSocketAddress;
import java.net.Socket;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.Locale;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;

public class MainActivity extends Activity {
    private final Handler mainHandler = new Handler(Looper.getMainLooper());
    private final Object historyLock = new Object();
    private final Deque<Long> successfulRtts = new ArrayDeque<>();
    private final Deque<Long> graphSamples = new ArrayDeque<>();
    private final Deque<Boolean> failures = new ArrayDeque<>();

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
        stopSampler();
        super.onPause();
    }

    @Override
    protected void onDestroy() {
        stopSampler();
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
        status.setText("CONNECTING");
        status.setTextColor(0xFF55D6A3);
        status.setTextSize(13);
        status.setGravity(Gravity.RIGHT | Gravity.CENTER_VERTICAL);
        header.addView(status, new LinearLayout.LayoutParams(-2, -2));
        root.addView(header, new LinearLayout.LayoutParams(-1, dp(36)));

        TextView subtitle = new TextView(this);
        subtitle.setText("LIVE NETWORK TELEMETRY  •  1 SECOND SAMPLES");
        subtitle.setTextColor(0xFF8FA3B9);
        subtitle.setTextSize(11);
        subtitle.setPadding(0, dp(2), 0, dp(10));
        root.addView(subtitle, new LinearLayout.LayoutParams(-1, -2));

        dashboard = new NetHudOverlayView(this);
        LinearLayout.LayoutParams dashboardParams =
                new LinearLayout.LayoutParams(-1, 0, 1);
        root.addView(dashboard, dashboardParams);

        TextView footer = new TextView(this);
        footer.setText("Quest 2D panel  •  System menu and controller input remain under Horizon OS control");
        footer.setTextColor(0xFF8293A7);
        footer.setTextSize(11);
        footer.setGravity(Gravity.CENTER);
        footer.setPadding(0, dp(8), 0, 0);
        root.addView(footer, new LinearLayout.LayoutParams(-1, -2));

        setContentView(root);
    }

    private void startSampler() {
        if (sampler != null && !sampler.isShutdown()) return;
        status.setText("LIVE");
        sampler = Executors.newSingleThreadScheduledExecutor();
        sampler.scheduleWithFixedDelay(this::sample, 0, 1, TimeUnit.SECONDS);
    }

    private void stopSampler() {
        if (sampler != null) {
            sampler.shutdownNow();
            sampler = null;
        }
        if (status != null) status.setText("PAUSED");
    }

    private void sample() {
        long rtt = probeTcp();
        boolean failed = rtt < 0;

        long[] history;
        double average = 0;
        double jitter = 0;
        double loss;
        synchronized (historyLock) {
            graphSamples.addLast(failed ? -1L : rtt);
            failures.addLast(failed);
            if (!failed) successfulRtts.addLast(rtt);

            while (graphSamples.size() > 60) graphSamples.removeFirst();
            while (successfulRtts.size() > 30) successfulRtts.removeFirst();
            while (failures.size() > 30) failures.removeFirst();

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
                    if (differenceCount > 0) jitter = differenceSum / differenceCount;
                }
            }

            int lost = 0;
            for (boolean value : failures) if (value) lost++;
            loss = failures.isEmpty() ? 0 : lost * 100.0 / failures.size();

            history = new long[graphSamples.size()];
            int index = 0;
            for (long value : graphSamples) history[index++] = value;
        }

        long rx = TrafficStats.getTotalRxBytes();
        long tx = TrafficStats.getTotalTxBytes();
        double down = lastRx < 0 || rx < 0 ? 0 : Math.max(0, rx - lastRx) / 1024.0;
        double up = lastTx < 0 || tx < 0 ? 0 : Math.max(0, tx - lastTx) / 1024.0;
        lastRx = rx;
        lastTx = tx;

        int rssi = -127;
        int linkSpeed = -1;
        try {
            WifiManager wifiManager =
                    (WifiManager) getApplicationContext().getSystemService(Context.WIFI_SERVICE);
            WifiInfo info = wifiManager == null ? null : wifiManager.getConnectionInfo();
            if (info != null) {
                rssi = info.getRssi();
                linkSpeed = info.getLinkSpeed();
            }
        } catch (SecurityException ignored) {
        }

        final String current = failed ? "TIMEOUT" : rtt + " ms";
        final double fAverage = average;
        final double fJitter = jitter;
        final double fLoss = loss;
        final double fDown = down;
        final double fUp = up;
        final int fRssi = rssi;
        final int fLinkSpeed = linkSpeed;
        final long[] fHistory = history;

        mainHandler.post(() -> {
            if (dashboard != null) {
                dashboard.setMetrics(current, fAverage, fJitter, fLoss,
                        fDown, fUp, fRssi, fLinkSpeed, fHistory);
            }
            if (status != null) status.setText("LIVE  •  UPDATED JUST NOW");
        });
    }

    private long probeTcp() {
        long start = System.nanoTime();
        try (Socket socket = new Socket()) {
            socket.connect(new InetSocketAddress("1.1.1.1", 443), 1400);
            return TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - start);
        } catch (Exception ignored) {
            return -1;
        }
    }
}

package com.mrducky.nethud;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.Service;
import android.content.Intent;
import android.graphics.PixelFormat;
import android.net.TrafficStats;
import android.net.wifi.WifiInfo;
import android.net.wifi.WifiManager;
import android.os.Build;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.provider.Settings;
import android.view.Gravity;
import android.view.WindowManager;

import java.net.InetSocketAddress;
import java.net.Socket;
import java.util.ArrayDeque;
import java.util.Deque;
import java.util.Locale;
import java.util.concurrent.Executors;
import java.util.concurrent.ScheduledExecutorService;
import java.util.concurrent.TimeUnit;

public class NetHudService extends Service {
    public static final String ACTION_START = "com.mrducky.nethud.START";
    public static final String ACTION_SET_POSITION = "com.mrducky.nethud.SET_POSITION";
    public static final String EXTRA_POSITION = "position";
    private static final String CHANNEL_ID = "nethud_monitor";
    private final Handler main = new Handler(Looper.getMainLooper());
    private ScheduledExecutorService worker;
    private WindowManager windowManager;
    private WindowManager.LayoutParams overlayParams;
    private NetHudOverlayView overlay;
    private long lastRx = -1, lastTx = -1;
    private final Deque<Long> rtts = new ArrayDeque<>();
    private final Deque<Long> graphSamples = new ArrayDeque<>();
    private final Deque<Boolean> failures = new ArrayDeque<>();
    private volatile String latest = "Waiting for network samples…";

    @Override public void onCreate() {
        super.onCreate();
        createNotificationChannel();
        Notification notification = new Notification.Builder(this, CHANNEL_ID)
                .setContentTitle("NetHUD is monitoring")
                .setContentText("Network statistics are being sampled")
                .setSmallIcon(android.R.drawable.stat_notify_sync_noanim)
                .setOngoing(true).build();
        startForeground(41, notification);
        windowManager = (WindowManager) getSystemService(WINDOW_SERVICE);
        createOverlay();
        startSampler();
    }

    @Override public int onStartCommand(Intent intent, int flags, int startId) {
        if (intent != null && ACTION_SET_POSITION.equals(intent.getAction())) {
            String position = intent.getStringExtra(EXTRA_POSITION);
            getSharedPreferences("nethud", MODE_PRIVATE).edit()
                    .putString("position", position).apply();
            main.post(() -> applyPosition(position));
        }
        return START_STICKY;
    }

    private void createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            NotificationChannel channel = new NotificationChannel(
                    CHANNEL_ID, "NetHUD monitoring", NotificationManager.IMPORTANCE_LOW);
            getSystemService(NotificationManager.class).createNotificationChannel(channel);
        }
    }

    private int dp(float value) {
        return (int) (value * getResources().getDisplayMetrics().density + 0.5f);
    }

    private void createOverlay() {
        if (!Settings.canDrawOverlays(this)) {
            stopSelf();
            return;
        }
        overlay = new NetHudOverlayView(this);
        int type = Build.VERSION.SDK_INT >= Build.VERSION_CODES.O
                ? WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
                : WindowManager.LayoutParams.TYPE_PHONE;
        // IMPORTANT: NOT_TOUCHABLE makes the HUD pass all controller/system input through.
        overlayParams = new WindowManager.LayoutParams(
                dp(310), dp(198), type,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
                        | WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE
                        | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
                PixelFormat.TRANSLUCENT);
        overlayParams.gravity = Gravity.TOP | Gravity.LEFT;
        String position = getSharedPreferences("nethud", MODE_PRIVATE)
                .getString("position", "top_left");
        applyPosition(position);
        windowManager.addView(overlay, overlayParams);
        main.post(updateOverlay);
    }

    private void applyPosition(String position) {
        if (overlayParams == null || overlay == null) return;
        int margin = dp(24);
        int screenW = getResources().getDisplayMetrics().widthPixels;
        int screenH = getResources().getDisplayMetrics().heightPixels;
        overlayParams.gravity = Gravity.TOP | Gravity.LEFT;
        switch (position == null ? "top_left" : position) {
            case "top_right":
                overlayParams.x = Math.max(margin, screenW - dp(310) - margin);
                overlayParams.y = margin;
                break;
            case "bottom_left":
                overlayParams.x = margin;
                overlayParams.y = Math.max(margin, screenH - dp(198) - margin);
                break;
            case "bottom_right":
                overlayParams.x = Math.max(margin, screenW - dp(310) - margin);
                overlayParams.y = Math.max(margin, screenH - dp(184) - margin);
                break;
            default:
                overlayParams.x = margin;
                overlayParams.y = margin;
                break;
        }
        try { windowManager.updateViewLayout(overlay, overlayParams); }
        catch (Exception ignored) { }
    }

    private void startSampler() {
        worker = Executors.newSingleThreadScheduledExecutor();
        worker.scheduleWithFixedDelay(this::sample, 0, 1, TimeUnit.SECONDS);
    }

    private void sample() {
        long rtt = probeTcp();
        boolean failed = rtt < 0;
        synchronized (rtts) {
            if (!failed) {
                rtts.addLast(rtt);
                graphSamples.addLast(rtt);
            }
            failures.addLast(failed);
            while (rtts.size() > 30) rtts.removeFirst();
            while (graphSamples.size() > 60) graphSamples.removeFirst();
            while (failures.size() > 30) failures.removeFirst();
        }

        long rx = TrafficStats.getTotalRxBytes();
        long tx = TrafficStats.getTotalTxBytes();
        double rxRate = lastRx < 0 || rx < 0 ? 0 : Math.max(0, rx - lastRx) / 1024.0;
        double txRate = lastTx < 0 || tx < 0 ? 0 : Math.max(0, tx - lastTx) / 1024.0;
        lastRx = rx; lastTx = tx;

        double avg = 0, jitter = 0, loss;
        long[] samples;
        synchronized (rtts) {
            if (!rtts.isEmpty()) {
                long sum = 0;
                for (long value : rtts) sum += value;
                avg = sum / (double) rtts.size();
                if (rtts.size() > 1) {
                    long previous = -1;
                    double delta = 0;
                    int count = 0;
                    for (long value : rtts) {
                        if (previous >= 0) { delta += Math.abs(value - previous); count++; }
                        previous = value;
                    }
                    if (count > 0) jitter = delta / count;
                }
            }
            int lost = 0;
            for (boolean value : failures) if (value) lost++;
            loss = failures.isEmpty() ? 0 : lost * 100.0 / failures.size();
            samples = new long[graphSamples.size()];
            int i = 0;
            for (long value : graphSamples) samples[i++] = value;
        }

        int rssi = -127, link = -1;
        try {
            WifiManager wm = (WifiManager) getApplicationContext().getSystemService(WIFI_SERVICE);
            WifiInfo info = wm == null ? null : wm.getConnectionInfo();
            if (info != null) { rssi = info.getRssi(); link = info.getLinkSpeed(); }
        } catch (SecurityException ignored) { }

        latest = String.format(Locale.US,
                "RTT %s   AVG %.0f ms   JIT %.1f ms   LOSS %.1f%%   DOWN %.1f KB/s   UP %.1f KB/s   WIFI %d dBm   LINK %s",
                failed ? "timeout" : rtt + " ms", avg, jitter, loss, rxRate, txRate, rssi,
                link > 0 ? link + " Mbps" : "N/A");
        final double fAvg = avg, fJitter = jitter, fLoss = loss;
        final double fDown = rxRate, fUp = txRate;
        final int fRssi = rssi, fLink = link;
        final long[] fSamples = samples;
        final String fRtt = failed ? "TIMEOUT" : rtt + " ms";
        main.post(() -> {
            if (overlay != null) overlay.setMetrics(fRtt, fAvg, fJitter, fLoss,
                    fDown, fUp, fRssi, fLink, fSamples);
        });
    }

    private long probeTcp() {
        long start = System.nanoTime();
        try (Socket socket = new Socket()) {
            socket.connect(new InetSocketAddress("1.1.1.1", 443), 1400);
            return TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - start);
        } catch (Exception e) { return -1; }
    }

    private final Runnable updateOverlay = new Runnable() {
        @Override public void run() {
            if (overlay != null) overlay.invalidate();
            main.postDelayed(this, 1000);
        }
    };

    @Override public void onDestroy() {
        main.removeCallbacks(updateOverlay);
        if (worker != null) worker.shutdownNow();
        if (overlay != null) {
            try { windowManager.removeView(overlay); } catch (Exception ignored) { }
            overlay = null;
        }
        stopForeground(STOP_FOREGROUND_REMOVE);
        super.onDestroy();
    }

    @Override public IBinder onBind(Intent intent) { return null; }
}

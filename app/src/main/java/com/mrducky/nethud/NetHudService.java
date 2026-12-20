package com.mrducky.nethud;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.Service;
import android.content.Intent;
import android.graphics.PixelFormat;
import android.graphics.Color;
import android.graphics.drawable.GradientDrawable;
import android.net.TrafficStats;
import android.net.wifi.WifiInfo;
import android.net.wifi.WifiManager;
import android.os.Build;
import android.os.Handler;
import android.os.IBinder;
import android.os.Looper;
import android.provider.Settings;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.WindowManager;
import android.widget.TextView;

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
    public static final String ACTION_TOGGLE_TOUCH = "com.mrducky.nethud.TOGGLE_TOUCH";
    private static final String CHANNEL_ID = "nethud_monitor";
    private final Handler main = new Handler(Looper.getMainLooper());
    private ScheduledExecutorService worker;
    private WindowManager windowManager;
    private WindowManager.LayoutParams overlayParams;
    private TextView overlay;
    private boolean touchThrough = false;
    private long lastRx = -1;
    private long lastTx = -1;
    private final Deque<Long> rtts = new ArrayDeque<>();
    private final Deque<Boolean> failures = new ArrayDeque<>();
    private volatile String latest = "NetHUD starting…";

    @Override
    public void onCreate() {
        super.onCreate();
        createNotificationChannel();
        Notification notification = new Notification.Builder(this, CHANNEL_ID)
                .setContentTitle("NetHUD is monitoring")
                .setContentText("Network statistics are being sampled")
                .setSmallIcon(android.R.drawable.stat_notify_sync_noanim)
                .setOngoing(true)
                .build();
        startForeground(41, notification);
        windowManager = (WindowManager) getSystemService(WINDOW_SERVICE);
        createOverlay();
        startSampler();
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        if (intent != null && ACTION_TOGGLE_TOUCH.equals(intent.getAction())) {
            touchThrough = !touchThrough;
            applyTouchMode();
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

    private void createOverlay() {
        if (!Settings.canDrawOverlays(this)) {
            stopSelf();
            return;
        }
        overlay = new TextView(this);
        overlay.setTextColor(Color.WHITE);
        overlay.setTextSize(14);
        overlay.setPadding(18, 14, 18, 14);
        overlay.setGravity(Gravity.START);
        overlay.setText(latest);
        GradientDrawable bg = new GradientDrawable();
        bg.setColor(0xE817202C);
        bg.setCornerRadius(18f);
        bg.setStroke(2, 0xFF4E8CCB);
        overlay.setBackground(bg);

        int type = Build.VERSION.SDK_INT >= Build.VERSION_CODES.O
                ? WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
                : WindowManager.LayoutParams.TYPE_PHONE;
        overlayParams = new WindowManager.LayoutParams(
                WindowManager.LayoutParams.WRAP_CONTENT,
                WindowManager.LayoutParams.WRAP_CONTENT,
                type,
                WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
                        | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN,
                PixelFormat.TRANSLUCENT);
        overlayParams.gravity = Gravity.TOP | Gravity.LEFT;
        overlayParams.x = 32;
        overlayParams.y = 120;
        overlay.setOnTouchListener(this::handleDrag);
        applyTouchMode();
        windowManager.addView(overlay, overlayParams);
        main.post(updateOverlay);
    }

    private boolean handleDrag(android.view.View view, MotionEvent event) {
        if (touchThrough) return false;
        switch (event.getAction()) {
            case MotionEvent.ACTION_DOWN:
                view.setTag(new float[]{event.getRawX(), event.getRawY(),
                        overlayParams.x, overlayParams.y});
                return true;
            case MotionEvent.ACTION_MOVE:
                Object tag = view.getTag();
                if (tag instanceof float[]) {
                    float[] origin = (float[]) tag;
                    overlayParams.x = (int) (origin[2] + event.getRawX() - origin[0]);
                    overlayParams.y = (int) (origin[3] + event.getRawY() - origin[1]);
                    windowManager.updateViewLayout(overlay, overlayParams);
                }
                return true;
            default:
                return event.getAction() == MotionEvent.ACTION_UP;
        }
    }

    private void applyTouchMode() {
        if (overlayParams == null || overlay == null) return;
        if (touchThrough) {
            overlayParams.flags |= WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE;
        } else {
            overlayParams.flags &= ~WindowManager.LayoutParams.FLAG_NOT_TOUCHABLE;
        }
        try { windowManager.updateViewLayout(overlay, overlayParams); }
        catch (IllegalArgumentException ignored) { }
    }

    private void startSampler() {
        worker = Executors.newSingleThreadScheduledExecutor();
        worker.scheduleWithFixedDelay(this::sample, 0, 1, TimeUnit.SECONDS);
    }

    private void sample() {
        long rtt = probeTcp();
        boolean failed = rtt < 0;
        synchronized (rtts) {
            if (!failed) rtts.addLast(rtt);
            failures.addLast(failed);
            while (rtts.size() > 20) rtts.removeFirst();
            while (failures.size() > 20) failures.removeFirst();
        }

        long rx = TrafficStats.getTotalRxBytes();
        long tx = TrafficStats.getTotalTxBytes();
        double rxRate = lastRx < 0 || rx < 0 ? 0 : Math.max(0, rx - lastRx) / 1024.0;
        double txRate = lastTx < 0 || tx < 0 ? 0 : Math.max(0, tx - lastTx) / 1024.0;
        lastRx = rx;
        lastTx = tx;

        double avg = 0;
        double jitter = 0;
        double loss;
        synchronized (rtts) {
            if (!rtts.isEmpty()) {
                long sum = 0;
                for (long value : rtts) sum += value;
                avg = sum / (double) rtts.size();
                if (rtts.size() > 1) {
                    long previous = -1;
                    double deltaSum = 0;
                    int count = 0;
                    for (long value : rtts) {
                        if (previous >= 0) { deltaSum += Math.abs(value - previous); count++; }
                        previous = value;
                    }
                    if (count > 0) jitter = deltaSum / count;
                }
            }
            int lost = 0;
            for (boolean value : failures) if (value) lost++;
            loss = failures.isEmpty() ? 0 : lost * 100.0 / failures.size();
        }

        int rssi = -127;
        int link = -1;
        try {
            WifiManager wm = (WifiManager) getApplicationContext().getSystemService(WIFI_SERVICE);
            WifiInfo info = wm == null ? null : wm.getConnectionInfo();
            if (info != null) { rssi = info.getRssi(); link = info.getLinkSpeed(); }
        } catch (SecurityException ignored) { }

        String pingText = failed ? "checking…" : String.format(Locale.US, "%.0f ms", avg);
        latest = String.format(Locale.US,
                "N E T H U D\nTCP RTT   %s\nJITTER     %.1f ms\nPROBE LOSS %.1f%%\nDOWN       %.1f KB/s\nUP         %.1f KB/s\nWI-FI      %d dBm\nLINK       %s",
                pingText, jitter, loss, rxRate, txRate, rssi,
                link > 0 ? link + " Mbps" : "N/A");
    }

    private long probeTcp() {
        long start = System.nanoTime();
        try (Socket socket = new Socket()) {
            socket.connect(new InetSocketAddress("1.1.1.1", 443), 1400);
            return TimeUnit.NANOSECONDS.toMillis(System.nanoTime() - start);
        } catch (Exception e) {
            return -1;
        }
    }

    private final Runnable updateOverlay = new Runnable() {
        @Override public void run() {
            if (overlay != null) overlay.setText(latest);
            main.postDelayed(this, 1000);
        }
    };

    @Override
    public void onDestroy() {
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

package com.mrducky.nethud;

import android.app.Activity;
import android.content.Intent;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.provider.Settings;
import android.view.Gravity;
import android.view.View;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.TextView;

public class MainActivity extends Activity {
    private TextView permissionStatus;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        buildUi();
    }

    @Override
    protected void onResume() {
        super.onResume();
        refreshStatus();
    }

    private void buildUi() {
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(32, 28, 32, 28);
        root.setGravity(Gravity.CENTER_HORIZONTAL);
        root.setBackgroundColor(0xFF101722);

        TextView title = new TextView(this);
        title.setText("NetHUD");
        title.setTextColor(0xFFFFFFFF);
        title.setTextSize(30);
        title.setGravity(Gravity.CENTER);
        root.addView(title, new LinearLayout.LayoutParams(-1, -2));

        TextView subtitle = new TextView(this);
        subtitle.setText("Live headset network monitor");
        subtitle.setTextColor(0xFFB9C6D8);
        subtitle.setTextSize(15);
        subtitle.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams subParams = new LinearLayout.LayoutParams(-1, -2);
        subParams.bottomMargin = 28;
        root.addView(subtitle, subParams);

        permissionStatus = new TextView(this);
        permissionStatus.setTextColor(0xFFFFD479);
        permissionStatus.setTextSize(14);
        permissionStatus.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams statusParams = new LinearLayout.LayoutParams(-1, -2);
        statusParams.bottomMargin = 18;
        root.addView(permissionStatus, statusParams);

        addButton(root, "1  ·  Grant overlay permission", v -> {
            Intent intent = new Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                    Uri.parse("package:" + getPackageName()));
            startActivity(intent);
        });
        addButton(root, "2  ·  Start network HUD", v -> startHud());
        addButton(root, "Stop HUD", v -> stopService(new Intent(this, NetHudService.class)));
        addButton(root, "Toggle touch-through", v -> {
            Intent intent = new Intent(this, NetHudService.class);
            intent.setAction(NetHudService.ACTION_TOGGLE_TOUCH);
            startService(intent);
        });

        TextView note = new TextView(this);
        note.setText("TCP RTT is a connection-time check to 1.1.1.1:443, not the game's internal ping. Traffic rates are headset-wide.");
        note.setTextColor(0xFF9EADBF);
        note.setTextSize(13);
        note.setPadding(4, 24, 4, 0);
        root.addView(note);

        setContentView(root);
    }

    private void addButton(LinearLayout root, String label, View.OnClickListener listener) {
        Button button = new Button(this);
        button.setText(label);
        button.setAllCaps(false);
        button.setTextSize(15);
        button.setOnClickListener(listener);
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(-1, -2);
        params.bottomMargin = 10;
        root.addView(button, params);
    }

    private void startHud() {
        if (!Settings.canDrawOverlays(this)) {
            refreshStatus();
            return;
        }
        Intent intent = new Intent(this, NetHudService.class);
        intent.setAction(NetHudService.ACTION_START);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            startForegroundService(intent);
        } else {
            startService(intent);
        }
    }

    private void refreshStatus() {
        if (permissionStatus == null) return;
        permissionStatus.setText(Settings.canDrawOverlays(this)
                ? "Overlay permission: granted"
                : "Overlay permission: required before starting the HUD");
    }
}

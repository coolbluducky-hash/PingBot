package com.mrducky.nethud;

import android.app.Activity;
import android.content.Intent;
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

    @Override protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);
        buildUi();
    }

    @Override protected void onResume() {
        super.onResume();
        refreshStatus();
    }

    private void buildUi() {
        LinearLayout root = new LinearLayout(this);
        root.setOrientation(LinearLayout.VERTICAL);
        root.setPadding(28, 24, 28, 24);
        root.setGravity(Gravity.CENTER_HORIZONTAL);
        root.setBackgroundColor(0xFF101722);

        TextView title = new TextView(this);
        title.setText("NetHUD");
        title.setTextColor(0xFFFFFFFF);
        title.setTextSize(30);
        title.setGravity(Gravity.CENTER);
        root.addView(title, new LinearLayout.LayoutParams(-1, -2));

        TextView subtitle = new TextView(this);
        subtitle.setText("Network monitor for Meta Quest");
        subtitle.setTextColor(0xFFB9C6D8);
        subtitle.setTextSize(15);
        subtitle.setGravity(Gravity.CENTER);
        root.addView(subtitle, new LinearLayout.LayoutParams(-1, -2));

        permissionStatus = new TextView(this);
        permissionStatus.setTextColor(0xFFFFD479);
        permissionStatus.setTextSize(14);
        permissionStatus.setGravity(Gravity.CENTER);
        LinearLayout.LayoutParams statusParams = new LinearLayout.LayoutParams(-1, -2);
        statusParams.topMargin = 18;
        statusParams.bottomMargin = 14;
        root.addView(permissionStatus, statusParams);

        addButton(root, "Grant overlay permission", v -> {
            Intent intent = new Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION);
            intent.setData(android.net.Uri.parse("package:" + getPackageName()));
            startActivity(intent);
        });
        addButton(root, "Start network HUD", v -> startHud());
        addButton(root, "Stop network HUD", v ->
                stopService(new Intent(this, NetHudService.class)));

        TextView positionTitle = new TextView(this);
        positionTitle.setText("HUD POSITION");
        positionTitle.setTextColor(0xFFFFFFFF);
        positionTitle.setTextSize(13);
        positionTitle.setPadding(0, 18, 0, 8);
        root.addView(positionTitle);

        addPositionButton(root, "Top left", "top_left");
        addPositionButton(root, "Top right", "top_right");
        addPositionButton(root, "Bottom left", "bottom_left");
        addPositionButton(root, "Bottom right", "bottom_right");

        TextView note = new TextView(this);
        note.setText("The HUD is designed to ignore touch input. Position is changed here, not by dragging. TCP RTT is an external connection-time measurement, not GILLA's private in-game ping.");
        note.setTextColor(0xFF9EADBF);
        note.setTextSize(13);
        note.setPadding(4, 22, 4, 0);
        root.addView(note);
        setContentView(root);
    }

    private void addButton(LinearLayout root, String label, View.OnClickListener listener) {
        Button button = new Button(this);
        button.setText(label);
        button.setAllCaps(false);
        button.setOnClickListener(listener);
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(-1, -2);
        params.bottomMargin = 8;
        root.addView(button, params);
    }

    private void addPositionButton(LinearLayout root, String label, String position) {
        addButton(root, label, v -> {
            getSharedPreferences("nethud", MODE_PRIVATE).edit()
                    .putString("position", position).apply();
            Intent intent = new Intent(this, NetHudService.class);
            intent.setAction(NetHudService.ACTION_SET_POSITION);
            intent.putExtra(NetHudService.EXTRA_POSITION, position);
            startService(intent);
        });
    }

    private void startHud() {
        if (!Settings.canDrawOverlays(this)) {
            refreshStatus();
            return;
        }
        Intent intent = new Intent(this, NetHudService.class);
        intent.setAction(NetHudService.ACTION_START);
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) startForegroundService(intent);
        else startService(intent);
    }

    private void refreshStatus() {
        if (permissionStatus == null) return;
        permissionStatus.setText(Settings.canDrawOverlays(this)
                ? "Overlay permission: granted"
                : "Overlay permission: required");
    }
}

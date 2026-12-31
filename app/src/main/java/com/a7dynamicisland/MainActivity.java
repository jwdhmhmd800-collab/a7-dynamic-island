package com.a7dynamicisland;

import android.app.Activity;
import android.content.Intent;
import android.graphics.Color;
import android.graphics.Typeface;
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
    private TextView serviceStatus;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        LinearLayout page = new LinearLayout(this);
        page.setOrientation(LinearLayout.VERTICAL);
        page.setGravity(Gravity.CENTER_VERTICAL);
        page.setPadding(dp(28), dp(32), dp(28), dp(32));
        page.setBackgroundColor(Color.rgb(17, 17, 20));

        TextView title = text("A7 Dynamic Island", 28, Color.WHITE, true);
        page.addView(title, matchWrap());

        TextView description = text(
                "A quiet, floating island for battery status and quick access.",
                16, Color.rgb(177, 177, 190), false);
        LinearLayout.LayoutParams descriptionParams = matchWrap();
        descriptionParams.topMargin = dp(12);
        page.addView(description, descriptionParams);

        permissionStatus = text("", 14, Color.rgb(177, 177, 190), false);
        LinearLayout.LayoutParams statusParams = matchWrap();
        statusParams.topMargin = dp(36);
        page.addView(permissionStatus, statusParams);
        Button permissionButton = button("Allow overlay");
        page.addView(permissionButton, buttonParams());
        permissionButton.setOnClickListener(view -> requestOverlayPermission());

        serviceStatus = text("", 14, Color.rgb(177, 177, 190), false);
        LinearLayout.LayoutParams serviceStatusParams = matchWrap();
        serviceStatusParams.topMargin = dp(24);
        page.addView(serviceStatus, serviceStatusParams);

        Button startButton = button("Start Dynamic Island");
        page.addView(startButton, buttonParams());
        startButton.setOnClickListener(view -> startIsland());

        Button stopButton = button("Stop Dynamic Island");
        page.addView(stopButton, buttonParams());
        stopButton.setOnClickListener(view -> stopIsland());

        setContentView(page);
        refreshStatuses();
    }

    @Override
    protected void onResume() {
        super.onResume();
        refreshStatuses();
    }

    private void requestOverlayPermission() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M && !Settings.canDrawOverlays(this)) {
            try {
                Intent intent = new Intent(Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                        Uri.parse("package:" + getPackageName()));
                startActivity(intent);
            } catch (RuntimeException exception) {
                permissionStatus.setText("Could not open overlay settings. Open Settings to allow display over other apps.");
            }
        } else {
            refreshStatuses();
        }
    }

    private void startIsland() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M && !Settings.canDrawOverlays(this)) {
            permissionStatus.setText("Allow overlay permission before starting the island.");
            requestOverlayPermission();
            return;
        }

        try {
            Intent service = new Intent(this, IslandOverlayService.class);
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
                startForegroundService(service);
            } else {
                startService(service);
            }
            serviceStatus.setText("Starting Dynamic Island…");
        } catch (RuntimeException exception) {
            serviceStatus.setText("Could not start the island. Try again from this screen.");
        }
    }

    private void stopIsland() {
        try {
            stopService(new Intent(this, IslandOverlayService.class));
            serviceStatus.setText("Dynamic Island stopped.");
        } catch (RuntimeException exception) {
            serviceStatus.setText("Could not stop the island.");
        }
    }

    private void refreshStatuses() {
        if (permissionStatus != null) {
            boolean allowed = Build.VERSION.SDK_INT < Build.VERSION_CODES.M || Settings.canDrawOverlays(this);
            permissionStatus.setText(allowed ? "Overlay permission: allowed" : "Overlay permission: not allowed");
        }
        if (serviceStatus != null) {
            serviceStatus.setText("Use the buttons below to control the island service.");
        }
    }

    private TextView text(String value, int size, int color, boolean bold) {
        TextView view = new TextView(this);
        view.setText(value);
        view.setTextSize(size);
        view.setTextColor(color);
        if (bold) view.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        return view;
    }

    private Button button(String label) {
        Button button = new Button(this);
        button.setText(label);
        button.setAllCaps(false);
        return button;
    }

    private LinearLayout.LayoutParams buttonParams() {
        LinearLayout.LayoutParams params = matchWrap();
        params.topMargin = dp(10);
        return params;
    }

    private LinearLayout.LayoutParams matchWrap() {
        return new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, LinearLayout.LayoutParams.WRAP_CONTENT);
    }

    private int dp(float value) {
        return (int) (value * getResources().getDisplayMetrics().density + 0.5f);
    }
}

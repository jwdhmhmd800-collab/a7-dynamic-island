package com.a7dynamicisland;

import android.app.Activity;
import android.app.NotificationManager;
import android.content.ComponentName;
import android.content.Context;
import android.content.Intent;
import android.graphics.Color;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.net.Uri;
import android.os.Build;
import android.os.Bundle;
import android.provider.Settings;
import android.view.Gravity;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.ScrollView;
import android.widget.SeekBar;
import android.widget.TextView;

public class MainActivity extends Activity {
    private TextView overlayBadge;
    private TextView notificationBadge;
    private TextView serviceBadge;
    private TextView offsetValue;
    private SeekBar offsetSlider;
    private boolean offsetSliderReady;

    @Override
    protected void onCreate(Bundle savedInstanceState) {
        super.onCreate(savedInstanceState);

        ScrollView scroll = new ScrollView(this);
        scroll.setFillViewport(true);
        scroll.setBackgroundColor(Color.rgb(15, 16, 20));

        LinearLayout page = new LinearLayout(this);
        page.setOrientation(LinearLayout.VERTICAL);
        page.setPadding(dp(24), dp(36), dp(24), dp(28));
        scroll.addView(page);

        TextView eyebrow = text("A7  /  PERSONAL OVERLAY", 11, Color.rgb(156, 143, 255), true);
        page.addView(eyebrow, matchWrap());

        TextView title = text("Dynamic Island", 30, Color.WHITE, true);
        LinearLayout.LayoutParams titleParams = matchWrap();
        titleParams.topMargin = dp(8);
        page.addView(title, titleParams);

        TextView description = text(
                "A calm home for battery status and notifications, always one tap away.",
                15, Color.rgb(177, 179, 193), false);
        LinearLayout.LayoutParams descriptionParams = matchWrap();
        descriptionParams.topMargin = dp(8);
        page.addView(description, descriptionParams);

        addSectionTitle(page, "Permissions");
        overlayBadge = badge();
        page.addView(overlayBadge, matchWrap());
        Button overlayButton = button("Allow display over other apps");
        page.addView(overlayButton, buttonParams());
        overlayButton.setOnClickListener(view -> requestOverlayPermission());

        notificationBadge = badge();
        LinearLayout.LayoutParams notificationBadgeParams = matchWrap();
        notificationBadgeParams.topMargin = dp(14);
        page.addView(notificationBadge, notificationBadgeParams);
        Button notificationButton = button("Open notification access settings");
        page.addView(notificationButton, buttonParams());
        notificationButton.setOnClickListener(view -> requestNotificationAccess());

        addSectionTitle(page, "Island position");
        offsetValue = text("", 13, Color.rgb(210, 211, 222), true);
        page.addView(offsetValue, matchWrap());
        offsetSlider = new SeekBar(this);
        offsetSlider.setMax(96);
        LinearLayout.LayoutParams sliderParams = matchWrap();
        sliderParams.topMargin = dp(5);
        page.addView(offsetSlider, sliderParams);
        offsetSlider.setOnSeekBarChangeListener(new SeekBar.OnSeekBarChangeListener() {
            @Override
            public void onProgressChanged(SeekBar seekBar, int progress, boolean fromUser) {
                if (!offsetSliderReady) return;
                offsetValue.setText("Top offset  ·  " + progress + " dp");
                getSharedPreferences(IslandOverlayService.PREFERENCES, MODE_PRIVATE)
                        .edit().putInt(IslandOverlayService.KEY_TOP_OFFSET_DP, progress).apply();
                Intent update = new Intent(IslandOverlayService.ACTION_OFFSET_CHANGED)
                        .setPackage(getPackageName())
                        .putExtra(IslandOverlayService.EXTRA_OFFSET_DP, progress);
                sendBroadcast(update);
            }

            @Override
            public void onStartTrackingTouch(SeekBar seekBar) {}

            @Override
            public void onStopTrackingTouch(SeekBar seekBar) {}
        });

        addSectionTitle(page, "Island service");
        serviceBadge = badge();
        page.addView(serviceBadge, matchWrap());
        Button startButton = button("Start Dynamic Island");
        page.addView(startButton, buttonParams());
        startButton.setOnClickListener(view -> startIsland());
        Button stopButton = button("Stop Dynamic Island");
        page.addView(stopButton, buttonParams());
        stopButton.setOnClickListener(view -> stopIsland());

        setContentView(scroll);
        int offset = getSharedPreferences(IslandOverlayService.PREFERENCES, MODE_PRIVATE)
                .getInt(IslandOverlayService.KEY_TOP_OFFSET_DP, 8);
        offsetSlider.setProgress(offset);
        offsetValue.setText("Top offset  ·  " + offset + " dp");
        offsetSliderReady = true;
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
                setBadge(overlayBadge, "Overlay access · Open Settings to allow", false);
            }
        } else {
            refreshStatuses();
        }
    }

    private void requestNotificationAccess() {
        try {
            startActivity(new Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS));
        } catch (RuntimeException exception) {
            setBadge(notificationBadge, "Notification access · Settings unavailable", false);
        }
    }

    private void startIsland() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M && !Settings.canDrawOverlays(this)) {
            setBadge(overlayBadge, "Overlay access · Required before starting", false);
            requestOverlayPermission();
            return;
        }
        try {
            Intent service = new Intent(this, IslandOverlayService.class);
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) startForegroundService(service);
            else startService(service);
            setBadge(serviceBadge, "Service · Starting", true);
        } catch (RuntimeException exception) {
            setBadge(serviceBadge, "Service · Could not start", false);
        }
    }

    private void stopIsland() {
        try {
            stopService(new Intent(this, IslandOverlayService.class));
            setBadge(serviceBadge, "Service · Stopped", false);
        } catch (RuntimeException exception) {
            setBadge(serviceBadge, "Service · Could not stop", false);
        }
    }

    private void refreshStatuses() {
        if (overlayBadge == null) return;
        boolean overlayAllowed = Build.VERSION.SDK_INT < Build.VERSION_CODES.M
                || Settings.canDrawOverlays(this);
        setBadge(overlayBadge, overlayAllowed ? "Overlay access · Ready" : "Overlay access · Needed",
                overlayAllowed);
        boolean notificationAllowed = isNotificationAccessEnabled();
        setBadge(notificationBadge, notificationAllowed
                ? "Notification access · Ready" : "Notification access · Optional", notificationAllowed);
        setBadge(serviceBadge, IslandOverlayService.isRunning
                ? "Service · Running" : "Service · Stopped", IslandOverlayService.isRunning);
    }

    private boolean isNotificationAccessEnabled() {
        try {
            NotificationManager manager = (NotificationManager) getSystemService(Context.NOTIFICATION_SERVICE);
            return manager != null && manager.isNotificationListenerAccessGranted(
                    new ComponentName(this, IslandNotificationListener.class));
        } catch (RuntimeException ignored) {
            return false;
        }
    }

    private void addSectionTitle(LinearLayout page, String value) {
        TextView section = text(value, 13, Color.rgb(149, 151, 167), true);
        LinearLayout.LayoutParams params = matchWrap();
        params.topMargin = dp(27);
        params.bottomMargin = dp(10);
        page.addView(section, params);
    }

    private TextView badge() {
        TextView badge = text("", 12, Color.WHITE, true);
        badge.setGravity(Gravity.CENTER_VERTICAL);
        badge.setPadding(dp(12), 0, dp(12), 0);
        return badge;
    }

    private void setBadge(TextView badge, String label, boolean enabled) {
        if (badge == null) return;
        int color = enabled ? Color.rgb(100, 212, 166) : Color.rgb(255, 159, 132);
        badge.setText(label);
        GradientDrawable background = new GradientDrawable();
        background.setColor(Color.argb(30, Color.red(color), Color.green(color), Color.blue(color)));
        background.setCornerRadius(dp(20));
        background.setStroke(dp(1), Color.argb(80, Color.red(color), Color.green(color), Color.blue(color)));
        badge.setBackground(background);
        badge.setTextColor(color);
        badge.setMinHeight(dp(34));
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
        params.topMargin = dp(8);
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

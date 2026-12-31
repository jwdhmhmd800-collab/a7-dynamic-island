package com.a7dynamicisland;

import android.app.Notification;
import android.app.NotificationChannel;
import android.app.NotificationManager;
import android.app.PendingIntent;
import android.app.Service;
import android.content.BroadcastReceiver;
import android.content.Context;
import android.content.Intent;
import android.content.IntentFilter;
import android.content.pm.ServiceInfo;
import android.graphics.Color;
import android.graphics.PixelFormat;
import android.graphics.Typeface;
import android.graphics.drawable.GradientDrawable;
import android.os.BatteryManager;
import android.os.Build;
import android.os.IBinder;
import android.provider.Settings;
import android.view.Gravity;
import android.view.View;
import android.view.WindowManager;
import android.view.ViewGroup;
import android.widget.Button;
import android.widget.LinearLayout;
import android.widget.TextView;

public class IslandOverlayService extends Service {
    private static final String CHANNEL_ID = "dynamic_island_service";
    private static final int NOTIFICATION_ID = 7;

    private WindowManager windowManager;
    private View islandView;
    private TextView batteryStatus;
    private LinearLayout expandedContent;
    private boolean expanded;
    private boolean receiverRegistered;

    private final BroadcastReceiver batteryReceiver = new BroadcastReceiver() {
        @Override
        public void onReceive(Context context, Intent intent) {
            updateBatteryStatus(intent);
        }
    };

    @Override
    public void onCreate() {
        super.onCreate();
        try {
            startAsForeground();
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M && !Settings.canDrawOverlays(this)) {
                stopSelf();
                return;
            }
            windowManager = (WindowManager) getSystemService(WINDOW_SERVICE);
            createIslandView();
            addIslandView();
            registerBatteryReceiver();
        } catch (RuntimeException exception) {
            removeIslandView();
            stopForegroundCompat();
            stopSelf();
        }
    }

    @Override
    public int onStartCommand(Intent intent, int flags, int startId) {
        return START_NOT_STICKY;
    }

    private void startAsForeground() {
        createNotificationChannel();
        Intent openApp = new Intent(this, MainActivity.class);
        int pendingFlags = PendingIntent.FLAG_UPDATE_CURRENT;
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) pendingFlags |= PendingIntent.FLAG_IMMUTABLE;
        PendingIntent pendingIntent = PendingIntent.getActivity(this, 0, openApp, pendingFlags);
        Notification notification = new Notification.Builder(this, CHANNEL_ID)
                .setContentTitle("Dynamic Island is active")
                .setContentText("Tap to manage your floating island.")
                .setSmallIcon(android.R.drawable.ic_dialog_info)
                .setContentIntent(pendingIntent)
                .setOngoing(true)
                .build();

        if (Build.VERSION.SDK_INT >= 34) {
            startForeground(NOTIFICATION_ID, notification, ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE);
        } else {
            startForeground(NOTIFICATION_ID, notification);
        }
    }

    private void createNotificationChannel() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            try {
                NotificationChannel channel = new NotificationChannel(
                        CHANNEL_ID, "Dynamic Island", NotificationManager.IMPORTANCE_LOW);
                NotificationManager manager = getSystemService(NotificationManager.class);
                if (manager != null) manager.createNotificationChannel(channel);
            } catch (RuntimeException ignored) {
                // Foreground service startup still proceeds; older platform versions do not use channels.
            }
        }
    }

    private void createIslandView() {
        LinearLayout container = new LinearLayout(this);
        container.setOrientation(LinearLayout.VERTICAL);
        container.setPadding(dp(16), dp(9), dp(12), dp(12));
        container.setBackground(roundedBackground(Color.rgb(14, 14, 17), dp(26)));
        container.setElevation(dp(8));

        LinearLayout header = new LinearLayout(this);
        header.setGravity(Gravity.CENTER_VERTICAL);

        View indicator = new View(this);
        indicator.setBackground(roundedBackground(Color.rgb(139, 124, 255), dp(5)));
        header.addView(indicator, new LinearLayout.LayoutParams(dp(9), dp(9)));

        TextView title = text("  Island", 14, Color.WHITE, true);
        header.addView(title, new LinearLayout.LayoutParams(0, dp(28), 1));
        header.setOnClickListener(view -> toggleExpanded());
        container.addView(header, new LinearLayout.LayoutParams(
                expanded ? dp(272) : dp(164), dp(30)));

        expandedContent = new LinearLayout(this);
        expandedContent.setOrientation(LinearLayout.VERTICAL);
        expandedContent.setVisibility(View.GONE);

        batteryStatus = text("Battery: --%", 14, Color.rgb(220, 220, 228), false);
        LinearLayout.LayoutParams statusParams = new LinearLayout.LayoutParams(
                LinearLayout.LayoutParams.MATCH_PARENT, dp(34));
        statusParams.topMargin = dp(8);
        expandedContent.addView(batteryStatus, statusParams);

        LinearLayout actions = new LinearLayout(this);
        actions.setGravity(Gravity.CENTER_VERTICAL);
        actions.addView(actionButton("Settings", this::openSettings), actionParams());
        actions.addView(actionButton("Home", this::openLauncher), actionParams());
        actions.addView(actionButton("Minimize", this::collapse), actionParams());
        actions.addView(actionButton("Dismiss", this::dismissIsland), actionParams());
        expandedContent.addView(actions);
        container.addView(expandedContent);

        islandView = container;
        expanded = false;
    }

    private void addIslandView() {
        if (windowManager == null || islandView == null) return;
        try {
            int statusBarHeight = getStatusBarHeight();
            int type = Build.VERSION.SDK_INT >= Build.VERSION_CODES.O
                    ? WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
                    : WindowManager.LayoutParams.TYPE_PHONE;
            WindowManager.LayoutParams params = new WindowManager.LayoutParams(
                    dp(164),
                    WindowManager.LayoutParams.WRAP_CONTENT,
                    type,
                    WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
                            | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN
                            | WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL,
                    PixelFormat.TRANSLUCENT);
            params.gravity = Gravity.TOP | Gravity.CENTER_HORIZONTAL;
            params.y = statusBarHeight + dp(8);
            windowManager.addView(islandView, params);
        } catch (WindowManager.BadTokenException | SecurityException | IllegalStateException exception) {
            stopSelf();
        } catch (RuntimeException exception) {
            stopSelf();
        }
    }

    private void toggleExpanded() {
        expanded = !expanded;
        expandedContent.setVisibility(expanded ? View.VISIBLE : View.GONE);
        View header = ((LinearLayout) islandView).getChildAt(0);
        ViewGroup.LayoutParams headerParams = header.getLayoutParams();
        headerParams.width = dp(272);
        header.setLayoutParams(headerParams);
        ViewGroup.LayoutParams rootParams = islandView.getLayoutParams();
        rootParams.width = dp(296);
        islandView.setLayoutParams(rootParams);
        updateBatteryStatus(registerBatteryReceiverIfNeeded());
    }

    private void collapse() {
        if (!expanded) return;
        expanded = false;
        expandedContent.setVisibility(View.GONE);
        LinearLayout container = (LinearLayout) islandView;
        View header = container.getChildAt(0);
        ViewGroup.LayoutParams headerParams = header.getLayoutParams();
        headerParams.width = dp(164);
        header.setLayoutParams(headerParams);
        ViewGroup.LayoutParams containerParams = container.getLayoutParams();
        containerParams.width = dp(164);
        container.setLayoutParams(containerParams);
        if (windowManager != null) {
            try {
                windowManager.updateViewLayout(container, containerParams);
            } catch (RuntimeException ignored) {
                stopSelf();
            }
        }
    }

    private void openSettings() {
        launch(new Intent(Settings.ACTION_SETTINGS));
    }

    private void openLauncher() {
        Intent intent = new Intent(Intent.ACTION_MAIN);
        intent.addCategory(Intent.CATEGORY_HOME);
        launch(intent);
    }

    private void launch(Intent intent) {
        intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK);
        try {
            startActivity(intent);
            collapse();
        } catch (RuntimeException ignored) {
            // A shortcut may be unavailable on a restricted device; the overlay remains usable.
        }
    }

    private void dismissIsland() {
        stopSelf();
    }

    private void registerBatteryReceiver() {
        if (receiverRegistered) return;
        IntentFilter filter = new IntentFilter(Intent.ACTION_BATTERY_CHANGED);
        try {
            Intent battery = Build.VERSION.SDK_INT >= 33
                    ? registerReceiver(batteryReceiver, filter, Context.RECEIVER_NOT_EXPORTED)
                    : registerReceiver(batteryReceiver, filter);
            receiverRegistered = true;
            updateBatteryStatus(battery);
        } catch (RuntimeException ignored) {
            updateBatteryStatus(null);
        }
    }

    private Intent registerBatteryReceiverIfNeeded() {
        if (!receiverRegistered) registerBatteryReceiver();
        try {
            return registerReceiver(null, new IntentFilter(Intent.ACTION_BATTERY_CHANGED));
        } catch (RuntimeException ignored) {
            return null;
        }
    }

    private void updateBatteryStatus(Intent intent) {
        if (batteryStatus == null) return;
        if (intent == null) {
            batteryStatus.setText("Battery status unavailable");
            return;
        }
        int level = intent.getIntExtra(BatteryManager.EXTRA_LEVEL, -1);
        int scale = intent.getIntExtra(BatteryManager.EXTRA_SCALE, -1);
        int status = intent.getIntExtra(BatteryManager.EXTRA_STATUS, BatteryManager.BATTERY_STATUS_UNKNOWN);
        if (level < 0 || scale <= 0) {
            batteryStatus.setText("Battery status unavailable");
            return;
        }
        int percent = Math.round(level * 100f / scale);
        boolean charging = status == BatteryManager.BATTERY_STATUS_CHARGING
                || status == BatteryManager.BATTERY_STATUS_FULL;
        batteryStatus.setText("Battery  " + percent + "%  ·  " + (charging ? "Charging" : "Not charging"));
    }

    private Button actionButton(String label, Runnable action) {
        Button button = new Button(this);
        button.setText(label);
        button.setTextSize(10);
        button.setAllCaps(false);
        button.setMinWidth(0);
        button.setMinimumWidth(0);
        button.setPadding(dp(2), 0, dp(2), 0);
        button.setOnClickListener(view -> action.run());
        return button;
    }

    private LinearLayout.LayoutParams actionParams() {
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(0, dp(42), 1);
        params.setMargins(dp(1), 0, dp(1), 0);
        return params;
    }

    private TextView text(String value, int size, int color, boolean bold) {
        TextView view = new TextView(this);
        view.setText(value);
        view.setTextSize(size);
        view.setTextColor(color);
        if (bold) view.setTypeface(Typeface.DEFAULT, Typeface.BOLD);
        return view;
    }

    private GradientDrawable roundedBackground(int color, int radius) {
        GradientDrawable drawable = new GradientDrawable();
        drawable.setColor(color);
        drawable.setCornerRadius(radius);
        return drawable;
    }

    private int getStatusBarHeight() {
        try {
            int id = getResources().getIdentifier("status_bar_height", "dimen", "android");
            return id > 0 ? getResources().getDimensionPixelSize(id) : 0;
        } catch (RuntimeException ignored) {
            return 0;
        }
    }

    private int dp(float value) {
        return (int) (value * getResources().getDisplayMetrics().density + 0.5f);
    }

    private void removeIslandView() {
        if (windowManager != null && islandView != null) {
            try {
                windowManager.removeView(islandView);
            } catch (RuntimeException ignored) {
                // The view may already have been detached by the system.
            }
            islandView = null;
        }
    }

    private void stopForegroundCompat() {
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) stopForeground(STOP_FOREGROUND_REMOVE);
            else stopForeground(true);
        } catch (RuntimeException ignored) {
            // Service may not have reached foreground state.
        }
    }

    @Override
    public void onDestroy() {
        removeIslandView();
        if (receiverRegistered) {
            try {
                unregisterReceiver(batteryReceiver);
            } catch (RuntimeException ignored) {
                // Receiver may have been removed during process teardown.
            }
            receiverRegistered = false;
        }
        stopForegroundCompat();
        super.onDestroy();
    }

    @Override
    public IBinder onBind(Intent intent) {
        return null;
    }
}

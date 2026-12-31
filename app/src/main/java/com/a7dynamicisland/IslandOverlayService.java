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
import android.content.pm.PackageManager;
import android.content.pm.ServiceInfo;
import android.content.res.ColorStateList;
import android.graphics.Color;
import android.graphics.PixelFormat;
import android.graphics.Typeface;
import android.graphics.drawable.Drawable;
import android.graphics.drawable.GradientDrawable;
import android.os.BatteryManager;
import android.os.Build;
import android.os.IBinder;
import android.provider.Settings;
import android.view.Gravity;
import android.view.MotionEvent;
import android.view.View;
import android.view.ViewConfiguration;
import android.view.ViewGroup;
import android.view.WindowManager;
import android.view.animation.DecelerateInterpolator;
import android.view.animation.OvershootInterpolator;
import android.animation.ValueAnimator;
import android.widget.Button;
import android.widget.ImageView;
import android.widget.LinearLayout;
import android.widget.ProgressBar;
import android.widget.TextView;

public class IslandOverlayService extends Service {
    static final String ACTION_OFFSET_CHANGED = "com.a7dynamicisland.OFFSET_CHANGED";
    static final String EXTRA_OFFSET_DP = "offset_dp";
    static final String PREFERENCES = "island_settings";
    static final String KEY_TOP_OFFSET_DP = "top_offset_dp";

    private static final String CHANNEL_ID = "dynamic_island_service";
    private static final int NOTIFICATION_ID = 7;
    private static final int STATE_COMPACT = 0;
    private static final int STATE_BATTERY = 1;
    private static final int STATE_NOTIFICATION = 2;
    private static final int LOW_BATTERY_PERCENT = 20;

    public static volatile boolean isRunning;

    private WindowManager windowManager;
    private IslandContainer islandView;
    private WindowManager.LayoutParams windowParams;
    private GradientDrawable glassBackground;
    private View indicator;
    private TextView batteryStatus;
    private TextView batteryDetail;
    private TextView islandTitle;
    private ProgressBar batteryProgress;
    private LinearLayout batteryCard;
    private LinearLayout notificationCard;
    private ImageView notificationIcon;
    private TextView notificationTitle;
    private TextView notificationText;
    private ValueAnimator sizeAnimator;
    private ValueAnimator offsetAnimator;
    private IslandNotificationListener.NotificationData latestNotification;
    private int state = STATE_COMPACT;
    private int batteryPercent = -1;
    private int batteryStatusCode = BatteryManager.BATTERY_STATUS_UNKNOWN;
    private boolean receiverRegistered;

    private final BroadcastReceiver islandReceiver = new BroadcastReceiver() {
        @Override
        public void onReceive(Context context, Intent intent) {
            if (intent == null || intent.getAction() == null) return;
            String action = intent.getAction();
            if (Intent.ACTION_BATTERY_CHANGED.equals(action)) {
                updateBattery(intent);
            } else if (IslandNotificationListener.ACTION_NOTIFICATION.equals(action)) {
                onNotificationReceived(intent);
            } else if (IslandNotificationListener.ACTION_NOTIFICATION_REMOVED.equals(action)) {
                onNotificationRemoved(intent.getStringExtra(IslandNotificationListener.EXTRA_KEY));
            } else if (ACTION_OFFSET_CHANGED.equals(action)) {
                int offset = intent.getIntExtra(EXTRA_OFFSET_DP, getTopOffsetDp());
                getSharedPreferences(PREFERENCES, MODE_PRIVATE)
                        .edit().putInt(KEY_TOP_OFFSET_DP, offset).apply();
                animateTopOffset(offset);
            }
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
            if (windowParams == null) return;
            isRunning = true;
            registerIslandReceiver();
            latestNotification = IslandNotificationListener.getLatestNotification();
            if (latestNotification != null) {
                showNotification(latestNotification);
            }
        } catch (RuntimeException exception) {
            isRunning = false;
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
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return;
        try {
            NotificationChannel channel = new NotificationChannel(
                    CHANNEL_ID, "Dynamic Island", NotificationManager.IMPORTANCE_LOW);
            NotificationManager manager = getSystemService(NotificationManager.class);
            if (manager != null) manager.createNotificationChannel(channel);
        } catch (RuntimeException ignored) {
            // Foreground startup is guarded separately if channel creation is unavailable.
        }
    }

    private void createIslandView() {
        islandView = new IslandContainer(this);
        islandView.setOrientation(LinearLayout.VERTICAL);
        islandView.setPadding(dp(15), dp(9), dp(15), dp(11));
        islandView.setClipToOutline(true);
        islandView.setElevation(dp(10));
        glassBackground = new GradientDrawable();
        glassBackground.setColor(Color.argb(238, 18, 19, 25));
        glassBackground.setCornerRadius(dp(30));
        glassBackground.setStroke(dp(1), Color.argb(115, 225, 228, 255));
        islandView.setBackground(glassBackground);

        LinearLayout header = new LinearLayout(this);
        header.setGravity(Gravity.CENTER_VERTICAL);
        indicator = new View(this);
        indicator.setBackground(roundedBackground(Color.rgb(139, 124, 255), dp(6)));
        header.addView(indicator, new LinearLayout.LayoutParams(dp(10), dp(10)));

        islandTitle = text("  Dynamic Island", 13, Color.WHITE, true);
        header.addView(islandTitle, new LinearLayout.LayoutParams(0, dp(32), 1));
        TextView expandHint = text("⌄", 18, Color.rgb(177, 178, 194), false);
        expandHint.setGravity(Gravity.CENTER);
        header.addView(expandHint, new LinearLayout.LayoutParams(dp(22), dp(30)));
        header.setOnClickListener(view -> onHeaderTapped());
        islandView.addView(header, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(34)));

        batteryCard = createBatteryCard();
        islandView.addView(batteryCard, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        batteryCard.setVisibility(View.GONE);

        notificationCard = createNotificationCard();
        islandView.addView(notificationCard, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT));
        notificationCard.setVisibility(View.GONE);
    }

    private LinearLayout createBatteryCard() {
        LinearLayout card = new LinearLayout(this);
        card.setOrientation(LinearLayout.VERTICAL);
        card.setPadding(dp(2), dp(8), dp(2), 0);

        batteryStatus = text("Battery  --%", 16, Color.WHITE, true);
        card.addView(batteryStatus, new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(27)));

        batteryDetail = text("Battery status unavailable", 12, Color.rgb(181, 183, 197), false);
        LinearLayout.LayoutParams detailParams = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(23));
        detailParams.topMargin = dp(1);
        card.addView(batteryDetail, detailParams);

        batteryProgress = new ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal);
        batteryProgress.setMax(100);
        batteryProgress.setProgressTintList(ColorStateList.valueOf(Color.rgb(139, 124, 255)));
        batteryProgress.setProgressBackgroundTintList(ColorStateList.valueOf(Color.argb(48, 255, 255, 255)));
        LinearLayout.LayoutParams progressParams = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(4));
        progressParams.topMargin = dp(5);
        card.addView(batteryProgress, progressParams);

        LinearLayout actions = new LinearLayout(this);
        actions.setGravity(Gravity.CENTER_VERTICAL);
        actions.addView(actionButton("Settings", this::openSettings), actionParams());
        actions.addView(actionButton("Home", this::openLauncher), actionParams());
        actions.addView(actionButton("Minimize", this::collapse), actionParams());
        actions.addView(actionButton("Dismiss", this::dismissIsland), actionParams());
        LinearLayout.LayoutParams actionRowParams = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, dp(42));
        actionRowParams.topMargin = dp(3);
        card.addView(actions, actionRowParams);
        return card;
    }

    private LinearLayout createNotificationCard() {
        LinearLayout card = new LinearLayout(this);
        card.setGravity(Gravity.CENTER_VERTICAL);
        card.setPadding(dp(2), dp(8), dp(2), 0);

        notificationIcon = new ImageView(this);
        notificationIcon.setScaleType(ImageView.ScaleType.CENTER_CROP);
        notificationIcon.setBackground(roundedBackground(Color.rgb(48, 49, 60), dp(12)));
        notificationIcon.setClipToOutline(true);
        card.addView(notificationIcon, new LinearLayout.LayoutParams(dp(42), dp(42)));

        LinearLayout copy = new LinearLayout(this);
        copy.setOrientation(LinearLayout.VERTICAL);
        copy.setGravity(Gravity.CENTER_VERTICAL);
        copy.setPadding(dp(11), 0, 0, 0);
        notificationTitle = text("Notification", 14, Color.WHITE, true);
        notificationTitle.setMaxLines(1);
        notificationText = text("", 12, Color.rgb(194, 195, 207), false);
        notificationText.setMaxLines(2);
        LinearLayout.LayoutParams titleParams = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        copy.addView(notificationTitle, titleParams);
        LinearLayout.LayoutParams textParams = new LinearLayout.LayoutParams(
                ViewGroup.LayoutParams.MATCH_PARENT, ViewGroup.LayoutParams.WRAP_CONTENT);
        textParams.topMargin = dp(3);
        copy.addView(notificationText, textParams);
        card.addView(copy, new LinearLayout.LayoutParams(0, dp(54), 1));
        card.setOnClickListener(view -> openNotification());
        return card;
    }

    private void addIslandView() {
        if (windowManager == null || islandView == null) return;
        try {
            int type = Build.VERSION.SDK_INT >= Build.VERSION_CODES.O
                    ? WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
                    : WindowManager.LayoutParams.TYPE_PHONE;
            int width = Math.min(dp(164), getResources().getDisplayMetrics().widthPixels - dp(24));
            windowParams = new WindowManager.LayoutParams(
                    width,
                    dp(56),
                    type,
                    WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE
                            | WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN
                            | WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL,
                    PixelFormat.TRANSLUCENT);
            windowParams.gravity = Gravity.TOP | Gravity.CENTER_HORIZONTAL;
            windowParams.y = getStatusBarHeight() + dp(getTopOffsetDp());
            windowManager.addView(islandView, windowParams);
        } catch (RuntimeException exception) {
            windowParams = null;
            stopSelf();
        }
    }

    private void onHeaderTapped() {
        if (state == STATE_COMPACT) {
            animateToState(STATE_BATTERY);
        } else {
            animateToState(STATE_COMPACT);
        }
    }

    private void animateToState(int targetState) {
        if (islandView == null || windowParams == null) return;
        int previousState = state;
        state = targetState;
        batteryCard.setVisibility(targetState == STATE_BATTERY ? View.VISIBLE : View.GONE);
        notificationCard.setVisibility(targetState == STATE_NOTIFICATION ? View.VISIBLE : View.GONE);
        if (targetState == STATE_BATTERY) updateBatteryViews();
        if (targetState == STATE_NOTIFICATION && latestNotification != null) {
            updateNotificationViews(latestNotification);
        }

        int targetWidth = targetState == STATE_COMPACT ? compactWidth() : expandedWidth();
        int targetHeight = targetState == STATE_COMPACT ? dp(56)
                : targetState == STATE_BATTERY ? dp(164) : dp(126);
        float startRadius = dp(previousState == STATE_COMPACT ? 30 : 24);
        float targetRadius = dp(targetState == STATE_COMPACT ? 30 : 24);
        if (sizeAnimator != null) sizeAnimator.cancel();
        int startWidth = windowParams.width;
        int startHeight = windowParams.height;
        sizeAnimator = ValueAnimator.ofFloat(0f, 1f);
        sizeAnimator.setDuration(390);
        sizeAnimator.setInterpolator(new OvershootInterpolator(0.48f));
        sizeAnimator.addUpdateListener(animator -> {
            float fraction = (float) animator.getAnimatedValue();
            windowParams.width = Math.max(compactWidth(),
                    Math.round(startWidth + (targetWidth - startWidth) * fraction));
            windowParams.height = Math.max(dp(56),
                    Math.round(startHeight + (targetHeight - startHeight) * fraction));
            glassBackground.setCornerRadius(startRadius + (targetRadius - startRadius) * fraction);
            updateWindowLayout();
        });
        sizeAnimator.start();
        updateIndicator();
    }

    private void collapse() {
        animateToState(STATE_COMPACT);
    }

    private void onNotificationReceived(Intent intent) {
        PendingIntent contentIntent = getPendingIntentExtra(
                intent, IslandNotificationListener.EXTRA_PENDING_INTENT);
        latestNotification = new IslandNotificationListener.NotificationData(
                intent.getStringExtra(IslandNotificationListener.EXTRA_KEY),
                intent.getStringExtra(IslandNotificationListener.EXTRA_PACKAGE),
                intent.getStringExtra(IslandNotificationListener.EXTRA_TITLE),
                intent.getStringExtra(IslandNotificationListener.EXTRA_TEXT),
                contentIntent);
        showNotification(latestNotification);
    }

    private void showNotification(IslandNotificationListener.NotificationData data) {
        latestNotification = data;
        updateNotificationViews(data);
        animateToState(STATE_NOTIFICATION);
    }

    private void onNotificationRemoved(String key) {
        if (latestNotification == null || !latestNotification.key.equals(key)) return;
        latestNotification = null;
        animateToState(STATE_BATTERY);
    }

    private PendingIntent getPendingIntentExtra(Intent intent, String key) {
        try {
            if (Build.VERSION.SDK_INT >= 33) return intent.getParcelableExtra(key, PendingIntent.class);
            return (PendingIntent) intent.getParcelableExtra(key);
        } catch (RuntimeException ignored) {
            return null;
        }
    }

    private void updateNotificationViews(IslandNotificationListener.NotificationData data) {
        if (data == null || notificationTitle == null) return;
        notificationTitle.setText(data.title.isEmpty() ? "Notification" : data.title);
        notificationText.setText(data.text);
        try {
            Drawable icon = getPackageManager().getApplicationIcon(data.packageName);
            notificationIcon.setImageDrawable(icon);
        } catch (PackageManager.NameNotFoundException | RuntimeException ignored) {
            notificationIcon.setImageDrawable(null);
            notificationIcon.setBackground(roundedBackground(Color.rgb(48, 49, 60), dp(12)));
        }
    }

    private void openNotification() {
        if (latestNotification == null || latestNotification.contentIntent == null) return;
        try {
            latestNotification.contentIntent.send();
            collapse();
        } catch (PendingIntent.CanceledException | RuntimeException ignored) {
            // Notifications can be removed or their tap action canceled at any time.
        }
    }

    private void registerIslandReceiver() {
        if (receiverRegistered) return;
        IntentFilter filter = new IntentFilter(Intent.ACTION_BATTERY_CHANGED);
        filter.addAction(IslandNotificationListener.ACTION_NOTIFICATION);
        filter.addAction(IslandNotificationListener.ACTION_NOTIFICATION_REMOVED);
        filter.addAction(ACTION_OFFSET_CHANGED);
        try {
            Intent battery = Build.VERSION.SDK_INT >= 33
                    ? registerReceiver(islandReceiver, filter, Context.RECEIVER_NOT_EXPORTED)
                    : registerReceiver(islandReceiver, filter);
            receiverRegistered = true;
            updateBattery(battery);
        } catch (RuntimeException ignored) {
            updateBattery(null);
        }
    }

    private void updateBattery(Intent intent) {
        if (intent != null) {
            int level = intent.getIntExtra(BatteryManager.EXTRA_LEVEL, -1);
            int scale = intent.getIntExtra(BatteryManager.EXTRA_SCALE, -1);
            if (level >= 0 && scale > 0) batteryPercent = Math.round(level * 100f / scale);
            batteryStatusCode = intent.getIntExtra(
                    BatteryManager.EXTRA_STATUS, BatteryManager.BATTERY_STATUS_UNKNOWN);
        } else {
            batteryPercent = -1;
            batteryStatusCode = BatteryManager.BATTERY_STATUS_UNKNOWN;
        }
        updateBatteryViews();
        updateIndicator();
    }

    private void updateBatteryViews() {
        if (batteryStatus == null || batteryDetail == null) return;
        if (batteryPercent < 0) {
            batteryStatus.setText("Battery  --%");
            batteryDetail.setText("Battery status unavailable");
            batteryProgress.setProgress(0);
            return;
        }
        boolean charging = batteryStatusCode == BatteryManager.BATTERY_STATUS_CHARGING
                || batteryStatusCode == BatteryManager.BATTERY_STATUS_FULL;
        boolean low = batteryPercent <= LOW_BATTERY_PERCENT;
        batteryStatus.setText((charging ? "⚡  " : "") + "Battery  " + batteryPercent + "%");
        batteryDetail.setText(low ? "Low battery · " + (charging ? "charging" : "save power")
                : charging ? "Charging" : "Not charging");
        batteryDetail.setTextColor(low ? Color.rgb(255, 155, 117) : Color.rgb(181, 183, 197));
        batteryProgress.setProgress(batteryPercent);
        batteryProgress.setProgressTintList(ColorStateList.valueOf(
                low ? Color.rgb(255, 126, 91) : charging ? Color.rgb(105, 220, 174)
                        : Color.rgb(139, 124, 255)));
    }

    private void updateIndicator() {
        if (indicator == null) return;
        int color = batteryPercent >= 0 && batteryPercent <= LOW_BATTERY_PERCENT
                ? Color.rgb(255, 126, 91)
                : batteryStatusCode == BatteryManager.BATTERY_STATUS_CHARGING
                        || batteryStatusCode == BatteryManager.BATTERY_STATUS_FULL
                        ? Color.rgb(105, 220, 174) : Color.rgb(139, 124, 255);
        indicator.setBackground(roundedBackground(color, dp(6)));
    }

    private void animateTopOffset(int offsetDp) {
        if (windowParams == null || windowManager == null) return;
        if (offsetAnimator != null) offsetAnimator.cancel();
        int startY = windowParams.y;
        int targetY = getStatusBarHeight() + dp(Math.max(0, Math.min(96, offsetDp)));
        offsetAnimator = ValueAnimator.ofInt(startY, targetY);
        offsetAnimator.setDuration(220);
        offsetAnimator.setInterpolator(new DecelerateInterpolator());
        offsetAnimator.addUpdateListener(animator -> {
            windowParams.y = (int) animator.getAnimatedValue();
            updateWindowLayout();
        });
        offsetAnimator.start();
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
            // Keep the island available if a device does not resolve a shortcut.
        }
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
        LinearLayout.LayoutParams params = new LinearLayout.LayoutParams(0, dp(40), 1);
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

    private void updateWindowLayout() {
        try {
            if (windowManager != null && islandView != null && windowParams != null) {
                windowManager.updateViewLayout(islandView, windowParams);
            }
        } catch (RuntimeException exception) {
            stopSelf();
        }
    }

    private void dismissIsland() {
        stopSelf();
    }

    private void onDismissGesture(boolean upward) {
        if (upward) collapse();
        else dismissIsland();
    }

    private int compactWidth() {
        return Math.min(dp(164), getResources().getDisplayMetrics().widthPixels - dp(24));
    }

    private int expandedWidth() {
        return Math.min(dp(356), getResources().getDisplayMetrics().widthPixels - dp(24));
    }

    private int getTopOffsetDp() {
        return getSharedPreferences(PREFERENCES, MODE_PRIVATE).getInt(KEY_TOP_OFFSET_DP, 8);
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
        if (windowManager == null || islandView == null) return;
        try {
            windowManager.removeView(islandView);
        } catch (RuntimeException ignored) {
            // The system may already have detached the overlay.
        }
        islandView = null;
        windowParams = null;
    }

    private void stopForegroundCompat() {
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) stopForeground(STOP_FOREGROUND_REMOVE);
            else stopForeground(true);
        } catch (RuntimeException ignored) {
            // The service may not have reached foreground state.
        }
    }

    @Override
    public void onDestroy() {
        isRunning = false;
        if (sizeAnimator != null) sizeAnimator.cancel();
        if (offsetAnimator != null) offsetAnimator.cancel();
        removeIslandView();
        if (receiverRegistered) {
            try {
                unregisterReceiver(islandReceiver);
            } catch (RuntimeException ignored) {
                // The receiver may already have been unregistered during teardown.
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

    private final class IslandContainer extends LinearLayout {
        private final int touchSlop = ViewConfiguration.get(IslandOverlayService.this).getScaledTouchSlop();
        private float downX;
        private float downY;

        IslandContainer(Context context) {
            super(context);
            setOnClickListener(view -> {
                if (state == STATE_COMPACT) animateToState(STATE_BATTERY);
                else animateToState(STATE_COMPACT);
            });
        }

        @Override
        public boolean onInterceptTouchEvent(MotionEvent event) {
            if (event.getActionMasked() == MotionEvent.ACTION_DOWN) {
                downX = event.getRawX();
                downY = event.getRawY();
            } else if (event.getActionMasked() == MotionEvent.ACTION_MOVE) {
                float dx = event.getRawX() - downX;
                float dy = event.getRawY() - downY;
                if (Math.abs(dx) > touchSlop || Math.abs(dy) > touchSlop) return true;
            }
            return super.onInterceptTouchEvent(event);
        }

        @Override
        public boolean onTouchEvent(MotionEvent event) {
            if (event.getActionMasked() == MotionEvent.ACTION_UP) {
                float dx = event.getRawX() - downX;
                float dy = event.getRawY() - downY;
                if (Math.abs(dy) > touchSlop || Math.abs(dx) > touchSlop) {
                    onDismissGesture(dy < -touchSlop);
                    return true;
                }
            }
            return true;
        }
    }
}

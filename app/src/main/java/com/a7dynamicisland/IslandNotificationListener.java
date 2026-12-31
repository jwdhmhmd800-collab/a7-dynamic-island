package com.a7dynamicisland;

import android.app.Notification;
import android.app.PendingIntent;
import android.content.Intent;
import android.content.pm.PackageManager;
import android.service.notification.NotificationListenerService;
import android.service.notification.StatusBarNotification;
import android.text.TextUtils;
import android.os.Bundle;

import java.util.Arrays;
import java.util.HashMap;
import java.util.Map;

public class IslandNotificationListener extends NotificationListenerService {
    static final String ACTION_NOTIFICATION = "com.a7dynamicisland.NOTIFICATION";
    static final String ACTION_NOTIFICATION_REMOVED = "com.a7dynamicisland.NOTIFICATION_REMOVED";
    static final String EXTRA_KEY = "notification_key";
    static final String EXTRA_PACKAGE = "notification_package";
    static final String EXTRA_TITLE = "notification_title";
    static final String EXTRA_TEXT = "notification_text";
    static final String EXTRA_PENDING_INTENT = "notification_pending_intent";

    private static final Map<String, String> fingerprints = new HashMap<>();
    private static volatile NotificationData latestNotification;

    @Override
    public void onListenerConnected() {
        super.onListenerConnected();
        try {
            StatusBarNotification[] active = getActiveNotifications();
            if (active == null || active.length == 0) return;
            StatusBarNotification latest = Arrays.stream(active)
                    .max((left, right) -> Long.compare(left.getPostTime(), right.getPostTime()))
                    .orElse(null);
            publish(latest);
        } catch (RuntimeException ignored) {
            // Notification access can be revoked while the listener is reconnecting.
        }
    }

    @Override
    public void onNotificationPosted(StatusBarNotification notification) {
        try {
            publish(notification);
        } catch (RuntimeException ignored) {
            // Ignore malformed notifications rather than crashing the system-bound listener.
        }
    }

    @Override
    public void onNotificationRemoved(StatusBarNotification notification) {
        if (notification == null) return;
        String key = notification.getKey();
        synchronized (fingerprints) {
            fingerprints.remove(key);
        }
        NotificationData current = latestNotification;
        if (current != null && current.key.equals(key)) {
            latestNotification = null;
            broadcastRemoved(key);
        }
    }

    private void publish(StatusBarNotification statusBarNotification) {
        if (statusBarNotification == null) return;
        Notification notification = statusBarNotification.getNotification();
        if (notification == null) return;

        Bundle extras = notification.extras;
        String packageName = statusBarNotification.getPackageName();
        String title = readText(extras, Notification.EXTRA_TITLE);
        String text = readText(extras, Notification.EXTRA_BIG_TEXT);
        if (TextUtils.isEmpty(text)) text = readText(extras, Notification.EXTRA_TEXT);
        if (TextUtils.isEmpty(title)) title = applicationLabel(packageName);
        if (title.length() > 160) title = title.substring(0, 160);
        if (text.length() > 600) text = text.substring(0, 600);

        String key = statusBarNotification.getKey();
        String fingerprint = packageName + "\n" + title + "\n" + text;
        synchronized (fingerprints) {
            if (fingerprint.equals(fingerprints.get(key))) return;
            fingerprints.put(key, fingerprint);
        }

        PendingIntent contentIntent = notification.contentIntent;
        NotificationData data = new NotificationData(
                key, packageName, title, text, contentIntent);
        latestNotification = data;
        Intent intent = new Intent(ACTION_NOTIFICATION)
                .setPackage(getPackageName())
                .putExtra(EXTRA_KEY, data.key)
                .putExtra(EXTRA_PACKAGE, data.packageName)
                .putExtra(EXTRA_TITLE, data.title)
                .putExtra(EXTRA_TEXT, data.text);
        if (data.contentIntent != null) {
            intent.putExtra(EXTRA_PENDING_INTENT, data.contentIntent);
        }
        try {
            sendBroadcast(intent);
        } catch (RuntimeException ignored) {
            // The overlay may not be running; latestNotification is used when it starts.
        }
    }

    private void broadcastRemoved(String key) {
        try {
            sendBroadcast(new Intent(ACTION_NOTIFICATION_REMOVED)
                    .setPackage(getPackageName())
                    .putExtra(EXTRA_KEY, key));
        } catch (RuntimeException ignored) {
            // The overlay may already have stopped.
        }
    }

    private String readText(Bundle extras, String key) {
        if (extras == null) return "";
        try {
            CharSequence value = extras.getCharSequence(key);
            return value == null ? "" : value.toString().trim();
        } catch (RuntimeException ignored) {
            return "";
        }
    }

    private String applicationLabel(String packageName) {
        try {
            return getPackageManager().getApplicationLabel(
                    getPackageManager().getApplicationInfo(packageName, 0)).toString();
        } catch (PackageManager.NameNotFoundException | RuntimeException ignored) {
            return packageName == null ? "Notification" : packageName;
        }
    }

    static NotificationData getLatestNotification() {
        return latestNotification;
    }

    static final class NotificationData {
        final String key;
        final String packageName;
        final String title;
        final String text;
        final PendingIntent contentIntent;

        NotificationData(
                String key, String packageName, String title, String text, PendingIntent contentIntent) {
            this.key = key == null ? "" : key;
            this.packageName = packageName == null ? "" : packageName;
            this.title = title == null ? "" : title;
            this.text = text == null ? "" : text;
            this.contentIntent = contentIntent;
        }
    }
}

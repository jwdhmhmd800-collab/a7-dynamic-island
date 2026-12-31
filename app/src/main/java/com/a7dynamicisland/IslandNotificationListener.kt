package com.a7dynamicisland

import android.app.Notification
import android.app.PendingIntent
import android.content.ComponentName
import android.content.Intent
import android.media.MediaMetadata
import android.media.session.MediaController
import android.media.session.MediaSession
import android.media.session.PlaybackState
import android.media.session.MediaSessionManager
import android.os.Bundle
import android.os.Handler
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import java.util.concurrent.ConcurrentHashMap

internal data class IslandNotificationData(
    val key: String,
    val packageName: String,
    val title: String,
    val text: String,
    val contentIntent: PendingIntent?
)

internal data class IslandMusicData(
    val packageName: String,
    val title: String,
    val artist: String,
    val album: String,
    val isPlaying: Boolean
)

class IslandNotificationListener : NotificationListenerService() {
    private val fingerprints = ConcurrentHashMap<String, String>()
    private val mediaControllers = ConcurrentHashMap<MediaSession.Token, Pair<MediaController, MediaController.Callback>>()

    override fun onListenerConnected() {
        super.onListenerConnected()
        try {
            getActiveNotifications()
                ?.maxByOrNull { it.postTime }
                ?.let(::publishNotification)
        } catch (_: RuntimeException) {
            // Notification access can be revoked during reconnect.
        }
        refreshMediaControllers()
    }

    override fun onListenerDisconnected() {
        mediaControllers.values.forEach { (controller, callback) ->
            safely { controller.unregisterCallback(callback) }
        }
        mediaControllers.clear()
        publishMusic(null)
        super.onListenerDisconnected()
    }

    override fun onNotificationPosted(sbn: StatusBarNotification) {
        safely { publishNotification(sbn) }
        refreshMediaControllers()
    }

    override fun onNotificationRemoved(sbn: StatusBarNotification) {
        fingerprints.remove(sbn.key)
        val current = latestNotification
        if (current?.key == sbn.key) {
            latestNotification = null
            safely {
                sendBroadcast(
                    Intent(ACTION_NOTIFICATION_REMOVED)
                        .setPackage(packageName)
                        .putExtra(EXTRA_KEY, sbn.key)
                )
            }
        }
        refreshMediaControllers()
    }

    private fun publishNotification(sbn: StatusBarNotification) {
        val notification = sbn.notification ?: return
        val extras = notification.extras
        val appLabel = applicationLabel(sbn.packageName)
        val title = readText(extras, Notification.EXTRA_TITLE).ifBlank { appLabel }.take(MAX_TITLE_LENGTH)
        val text = readText(extras, Notification.EXTRA_BIG_TEXT)
            .ifBlank { readText(extras, Notification.EXTRA_TEXT) }
            .take(MAX_BODY_LENGTH)
        val fingerprint = "${sbn.packageName}\n$title\n$text\n${notification.contentIntent?.hashCode()}"
        if (fingerprints.put(sbn.key, fingerprint) == fingerprint) return

        val data = IslandNotificationData(
            key = sbn.key.orEmpty(),
            packageName = sbn.packageName.orEmpty(),
            title = title,
            text = text,
            contentIntent = notification.contentIntent
        )
        latestNotification = data
        safely {
            val intent = Intent(ACTION_NOTIFICATION)
                .setPackage(packageName)
                .putExtra(EXTRA_KEY, data.key)
                .putExtra(EXTRA_PACKAGE, data.packageName)
                .putExtra(EXTRA_TITLE, data.title)
                .putExtra(EXTRA_TEXT, data.text)
            data.contentIntent?.let { intent.putExtra(EXTRA_PENDING_INTENT, it) }
            sendBroadcast(intent)
        }
    }

    private fun refreshMediaControllers() {
        val controllers = try {
            val manager = getSystemService(MEDIA_SESSION_SERVICE) as? MediaSessionManager
            manager?.getActiveSessions(ComponentName(this, IslandNotificationListener::class.java)).orEmpty()
        } catch (_: RuntimeException) {
            emptyList()
        }
        val activeTokens = controllers.mapTo(mutableSetOf()) { it.sessionToken }

        mediaControllers.entries
            .filter { it.key !in activeTokens }
            .forEach { entry ->
                mediaControllers.remove(entry.key)
                safely { entry.value.first.unregisterCallback(entry.value.second) }
            }

        controllers.forEach { controller ->
            if (mediaControllers.containsKey(controller.sessionToken)) return@forEach
            val callback = object : MediaController.Callback() {
                override fun onMetadataChanged(metadata: MediaMetadata?) {
                    refreshMediaControllers()
                }

                override fun onPlaybackStateChanged(state: PlaybackState?) {
                    refreshMediaControllers()
                }

                override fun onSessionDestroyed() {
                    refreshMediaControllers()
                }
            }
            if (mediaControllers.putIfAbsent(controller.sessionToken, controller to callback) == null) {
                safely { controller.registerCallback(callback, Handler(mainLooper)) }
            }
        }

        val current = controllers.firstOrNull {
            it.playbackState?.state == PlaybackState.STATE_PLAYING
        } ?: controllers.firstOrNull()
        publishMusic(current?.let(::toMusicData))
    }

    private fun toMusicData(controller: MediaController): IslandMusicData? {
        val metadata = controller.metadata ?: return null
        val title = metadata.getString(MediaMetadata.METADATA_KEY_TITLE).orEmpty().trim()
        if (title.isEmpty()) return null
        val artist = metadata.getString(MediaMetadata.METADATA_KEY_ARTIST)
            ?: metadata.getString(MediaMetadata.METADATA_KEY_ALBUM_ARTIST).orEmpty()
        return IslandMusicData(
            packageName = controller.packageName.orEmpty(),
            title = title.take(MAX_TITLE_LENGTH),
            artist = artist.take(MAX_TITLE_LENGTH),
            album = metadata.getString(MediaMetadata.METADATA_KEY_ALBUM).orEmpty().take(MAX_TITLE_LENGTH),
            isPlaying = controller.playbackState?.state == PlaybackState.STATE_PLAYING
        )
    }

    private fun publishMusic(data: IslandMusicData?) {
        if (data == latestMusic) return
        latestMusic = data
        safely {
            val intent = Intent(ACTION_MUSIC)
                .setPackage(packageName)
                .putExtra(EXTRA_MUSIC_PACKAGE, data?.packageName)
                .putExtra(EXTRA_MUSIC_TITLE, data?.title)
                .putExtra(EXTRA_MUSIC_ARTIST, data?.artist)
                .putExtra(EXTRA_MUSIC_ALBUM, data?.album)
                .putExtra(EXTRA_MUSIC_PLAYING, data?.isPlaying ?: false)
            sendBroadcast(intent)
        }
    }

    private fun readText(extras: Bundle?, key: String): String {
        return try {
            extras?.getCharSequence(key)?.toString()?.trim().orEmpty()
        } catch (_: RuntimeException) {
            ""
        }
    }

    private fun applicationLabel(packageName: String?): String {
        if (packageName.isNullOrBlank()) return "Notification"
        return try {
            packageManager.getApplicationLabel(packageManager.getApplicationInfo(packageName, 0)).toString()
        } catch (_: Exception) {
            packageName
        }
    }

    private inline fun safely(action: () -> Unit) {
        try {
            action()
        } catch (_: RuntimeException) {
            // Notifications and media sessions can change while callbacks are being handled.
        }
    }

    companion object {
        const val ACTION_NOTIFICATION = "com.a7dynamicisland.NOTIFICATION"
        const val ACTION_NOTIFICATION_REMOVED = "com.a7dynamicisland.NOTIFICATION_REMOVED"
        const val ACTION_MUSIC = "com.a7dynamicisland.MUSIC"
        const val EXTRA_KEY = "notification_key"
        const val EXTRA_PACKAGE = "notification_package"
        const val EXTRA_TITLE = "notification_title"
        const val EXTRA_TEXT = "notification_text"
        const val EXTRA_PENDING_INTENT = "notification_pending_intent"
        const val EXTRA_MUSIC_PACKAGE = "music_package"
        const val EXTRA_MUSIC_TITLE = "music_title"
        const val EXTRA_MUSIC_ARTIST = "music_artist"
        const val EXTRA_MUSIC_ALBUM = "music_album"
        const val EXTRA_MUSIC_PLAYING = "music_playing"

        private const val MAX_TITLE_LENGTH = 160
        private const val MAX_BODY_LENGTH = 600

        @Volatile
        internal var latestNotification: IslandNotificationData? = null
            private set

        @Volatile
        internal var latestMusic: IslandMusicData? = null
            private set
    }
}

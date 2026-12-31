package com.a7dynamicisland

import android.animation.ObjectAnimator
import android.animation.ValueAnimator
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.app.Service
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.content.pm.ServiceInfo
import android.content.res.ColorStateList
import android.graphics.Color
import android.graphics.PixelFormat
import android.graphics.Typeface
import android.graphics.drawable.Drawable
import android.graphics.drawable.GradientDrawable
import android.os.BatteryManager
import android.os.Build
import android.os.IBinder
import android.provider.Settings
import android.view.Gravity
import android.view.MotionEvent
import android.view.View
import android.view.ViewConfiguration
import android.view.ViewGroup
import android.view.WindowManager
import android.view.animation.OvershootInterpolator
import android.widget.Button
import android.widget.ImageView
import android.widget.LinearLayout
import android.widget.ProgressBar
import android.widget.TextView

class IslandService : Service() {
    private lateinit var windowManager: WindowManager
    private lateinit var island: IslandContainer
    private lateinit var windowParams: WindowManager.LayoutParams
    private lateinit var glass: GradientDrawable
    private lateinit var indicator: View
    private lateinit var islandTitle: TextView
    private lateinit var batteryTitle: TextView
    private lateinit var batteryDetail: TextView
    private lateinit var batteryProgress: ProgressBar
    private lateinit var musicCard: LinearLayout
    private lateinit var musicTitle: TextView
    private lateinit var musicDetail: TextView
    private lateinit var notificationCard: LinearLayout
    private lateinit var notificationIcon: ImageView
    private lateinit var notificationTitle: TextView
    private lateinit var notificationText: TextView

    private var batteryPercent = -1
    private var batteryState = BatteryManager.BATTERY_STATUS_UNKNOWN
    private var notification: IslandNotificationData? = null
    private var music: IslandMusicData? = null
    private var state = IslandState.COMPACT
    private var receiverRegistered = false
    private var batteryCard: LinearLayout? = null
    private var sizeAnimator: ValueAnimator? = null
    private var chargingAnimator: ObjectAnimator? = null
    private var batteryAnimator: ValueAnimator? = null

    private val islandReceiver = object : BroadcastReceiver() {
        override fun onReceive(context: Context, intent: Intent) {
            when (intent.action) {
                Intent.ACTION_BATTERY_CHANGED -> updateBattery(intent)
                IslandNotificationListener.ACTION_NOTIFICATION -> receiveNotification(intent)
                IslandNotificationListener.ACTION_NOTIFICATION_REMOVED ->
                    clearNotification(intent.getStringExtra(IslandNotificationListener.EXTRA_KEY))
                IslandNotificationListener.ACTION_MUSIC -> receiveMusic(intent)
                ACTION_OFFSET_CHANGED -> {
                    val offset = intent.getIntExtra(EXTRA_OFFSET_DP, topOffsetDp())
                        .coerceIn(0, MAX_TOP_OFFSET_DP)
                    getSharedPreferences(PREFERENCES, MODE_PRIVATE)
                        .edit().putInt(KEY_TOP_OFFSET_DP, offset).apply()
                    updateTopOffset(offset)
                }
            }
        }
    }

    override fun onCreate() {
        super.onCreate()
        try {
            startAsForeground()
            if (!Settings.canDrawOverlays(this)) {
                stopSelf()
                return
            }
            windowManager = getSystemService(WINDOW_SERVICE) as WindowManager
            createIsland()
            addIsland()
            isRunning = true
            registerReceiver()
            IslandNotificationListener.latestNotification?.let(::showNotification)
            IslandNotificationListener.latestMusic?.let(::showMusic)
        } catch (_: RuntimeException) {
            isRunning = false
            stopForegroundCompat()
            stopSelf()
        }
    }

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int = START_NOT_STICKY

    private fun startAsForeground() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val channel = NotificationChannel(
                CHANNEL_ID,
                "Dynamic Island",
                NotificationManager.IMPORTANCE_LOW
            )
            getSystemService(NotificationManager::class.java)?.createNotificationChannel(channel)
        }
        var pendingFlags = PendingIntent.FLAG_UPDATE_CURRENT
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
            pendingFlags = pendingFlags or PendingIntent.FLAG_IMMUTABLE
        }
        val openApp = PendingIntent.getActivity(
            this,
            0,
            Intent(this, MainActivity::class.java),
            pendingFlags
        )
        val builder = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            Notification.Builder(this, CHANNEL_ID)
        } else {
            @Suppress("DEPRECATION")
            Notification.Builder(this)
        }
        val notification = builder
            .setContentTitle("Dynamic Island active")
            .setContentText("Tap to manage your island.")
            .setSmallIcon(android.R.drawable.ic_dialog_info)
            .setContentIntent(openApp)
            .setOngoing(true)
            .build()

        if (Build.VERSION.SDK_INT >= 34) {
            startForeground(
                NOTIFICATION_ID,
                notification,
                ServiceInfo.FOREGROUND_SERVICE_TYPE_SPECIAL_USE
            )
        } else {
            startForeground(NOTIFICATION_ID, notification)
        }
    }

    private fun createIsland() {
        island = IslandContainer(this)
        island.orientation = LinearLayout.VERTICAL
        island.setPadding(dp(15), dp(9), dp(15), dp(11))
        island.setClipToOutline(true)
        island.elevation = dp(10).toFloat()
        glass = GradientDrawable().apply {
            setColor(Color.argb(238, 18, 19, 25))
            cornerRadius = dp(30).toFloat()
            setStroke(dp(1), Color.argb(115, 225, 228, 255))
        }
        island.background = glass

        val header = LinearLayout(this).apply { gravity = Gravity.CENTER_VERTICAL }
        indicator = View(this).apply {
            background = rounded(Color.rgb(139, 124, 255), dp(6))
        }
        header.addView(indicator, LinearLayout.LayoutParams(dp(10), dp(10)))
        islandTitle = text("  Dynamic Island", 13, Color.WHITE, true)
        header.addView(islandTitle, LinearLayout.LayoutParams(0, dp(32), 1f))
        header.addView(text("⌄", 18, SUBTLE, false).apply {
            gravity = Gravity.CENTER
        }, LinearLayout.LayoutParams(dp(22), dp(30)))
        header.setOnClickListener { toggleIsland() }
        island.addView(header, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            dp(34)
        ))

        island.addView(createBatteryCard(), LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.WRAP_CONTENT
        ))
        notificationCard = createNotificationCard()
        notificationCard.visibility = View.GONE
        island.addView(notificationCard, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.WRAP_CONTENT
        ))
        island.setOnClickListener { toggleIsland() }
    }

    private fun createBatteryCard(): LinearLayout {
        val card = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(2), dp(8), dp(2), 0)
            visibility = View.GONE
        }
        batteryCard = card
        batteryTitle = text("Battery  --%", 16, Color.WHITE, true)
        card.addView(batteryTitle, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            dp(27)
        ))
        batteryDetail = text("Battery status unavailable", 12, SUBTLE, false)
        card.addView(batteryDetail, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            dp(23)
        ))
        batteryProgress = ProgressBar(this, null, android.R.attr.progressBarStyleHorizontal).apply {
            max = 100
            progressTintList = ColorStateList.valueOf(ACCENT)
            progressBackgroundTintList = ColorStateList.valueOf(Color.argb(48, 255, 255, 255))
        }
        card.addView(batteryProgress, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            dp(4)
        ).apply { topMargin = dp(5) })

        musicCard = LinearLayout(this).apply {
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(2), dp(8), dp(2), dp(2))
        }
        val musicGlyph = text("♫", 20, ACCENT, true)
        musicCard.addView(musicGlyph, LinearLayout.LayoutParams(dp(35), dp(40)))
        val musicCopy = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_VERTICAL
        }
        musicTitle = text("No media playing", 13, Color.WHITE, true).apply { maxLines = 1 }
        musicDetail = text("Music information appears here", 11, SUBTLE, false).apply { maxLines = 1 }
        musicCopy.addView(musicTitle)
        musicCopy.addView(musicDetail)
        musicCard.addView(musicCopy, LinearLayout.LayoutParams(0, dp(40), 1f))
        musicCard.visibility = View.GONE
        card.addView(musicCard)

        val actions = LinearLayout(this).apply { gravity = Gravity.CENTER_VERTICAL }
        actions.addView(actionButton("Settings", ::openSettings), actionParams())
        actions.addView(actionButton("Home", ::openLauncher), actionParams())
        actions.addView(actionButton("Minimize", ::collapse), actionParams())
        actions.addView(actionButton("Dismiss", ::dismissIsland), actionParams())
        card.addView(actions, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            dp(40)
        ).apply { topMargin = dp(3) })
        return card
    }

    private fun createNotificationCard(): LinearLayout {
        val card = LinearLayout(this).apply {
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(2), dp(8), dp(2), 0)
        }
        notificationIcon = ImageView(this).apply {
            scaleType = ImageView.ScaleType.CENTER_CROP
            background = rounded(Color.rgb(48, 49, 60), dp(12))
            clipToOutline = true
        }
        card.addView(notificationIcon, LinearLayout.LayoutParams(dp(42), dp(42)))
        val copy = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            gravity = Gravity.CENTER_VERTICAL
            setPadding(dp(11), 0, 0, 0)
        }
        notificationTitle = text("Notification", 14, Color.WHITE, true).apply { maxLines = 1 }
        notificationText = text("", 12, SUBTLE, false).apply { maxLines = 2 }
        copy.addView(notificationTitle)
        copy.addView(notificationText, LinearLayout.LayoutParams(
            ViewGroup.LayoutParams.MATCH_PARENT,
            ViewGroup.LayoutParams.WRAP_CONTENT
        ).apply { topMargin = dp(3) })
        card.addView(copy, LinearLayout.LayoutParams(0, dp(54), 1f))
        card.setOnClickListener { openNotification() }
        return card
    }

    private fun addIsland() {
        val screenWidth = resources.displayMetrics.widthPixels
        val compactWidth = minOf(dp(164), screenWidth - dp(24))
        val type = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            WindowManager.LayoutParams.TYPE_APPLICATION_OVERLAY
        } else {
            @Suppress("DEPRECATION")
            WindowManager.LayoutParams.TYPE_PHONE
        }
        windowParams = WindowManager.LayoutParams(
            compactWidth,
            dp(56),
            type,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or
                WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or
                WindowManager.LayoutParams.FLAG_NOT_TOUCH_MODAL,
            PixelFormat.TRANSLUCENT
        ).apply {
            gravity = Gravity.TOP or Gravity.CENTER_HORIZONTAL
            y = statusBarHeight() + dp(topOffsetDp())
        }
        windowManager.addView(island, windowParams)
    }

    private fun toggleIsland() {
        if (state == IslandState.COMPACT) expandBattery() else collapse()
    }

    private fun expandBattery() {
        changeState(IslandState.BATTERY)
    }

    private fun collapse() {
        changeState(IslandState.COMPACT)
    }

    private fun changeState(next: IslandState) {
        if (!::island.isInitialized) return
        val previous = state
        state = next
        batteryCard?.visibility = if (next == IslandState.BATTERY) View.VISIBLE else View.GONE
        notificationCard.visibility = if (next == IslandState.NOTIFICATION) View.VISIBLE else View.GONE
        val targetWidth = if (next == IslandState.COMPACT) compactWidth() else expandedWidth()
        val targetHeight = when (next) {
            IslandState.COMPACT -> dp(56)
            IslandState.BATTERY -> dp(if (music != null) 210 else 164)
            IslandState.NOTIFICATION -> dp(126)
        }
        sizeAnimator?.cancel()
        val startWidth = windowParams.width
        val startHeight = windowParams.height
        val startRadius = dp(if (previous == IslandState.COMPACT) 30 else 24).toFloat()
        val targetRadius = dp(if (next == IslandState.COMPACT) 30 else 24).toFloat()
        sizeAnimator = ValueAnimator.ofFloat(0f, 1f).apply {
            duration = 390
            interpolator = OvershootInterpolator(0.48f)
            addUpdateListener { animator ->
                val fraction = animator.animatedValue as Float
                windowParams.width = maxOf(
                    compactWidth(),
                    (startWidth + (targetWidth - startWidth) * fraction).toInt()
                )
                windowParams.height = maxOf(
                    dp(56),
                    (startHeight + (targetHeight - startHeight) * fraction).toInt()
                )
                glass.cornerRadius = startRadius + (targetRadius - startRadius) * fraction
                updateWindowLayout()
            }
            start()
        }
        updateBatteryViews()
        updateIndicator()
    }

    private fun registerReceiver() {
        val filter = IntentFilter(Intent.ACTION_BATTERY_CHANGED).apply {
            addAction(IslandNotificationListener.ACTION_NOTIFICATION)
            addAction(IslandNotificationListener.ACTION_NOTIFICATION_REMOVED)
            addAction(IslandNotificationListener.ACTION_MUSIC)
            addAction(ACTION_OFFSET_CHANGED)
        }
        try {
            val sticky = if (Build.VERSION.SDK_INT >= 33) {
                registerReceiver(islandReceiver, filter, Context.RECEIVER_NOT_EXPORTED)
            } else {
                @Suppress("DEPRECATION")
                registerReceiver(islandReceiver, filter)
            }
            receiverRegistered = true
            updateBattery(sticky)
        } catch (_: RuntimeException) {
            updateBattery(null)
        }
    }

    private fun updateBattery(intent: Intent?) {
        if (intent == null) {
            batteryPercent = -1
            batteryState = BatteryManager.BATTERY_STATUS_UNKNOWN
        } else {
            val level = intent.getIntExtra(BatteryManager.EXTRA_LEVEL, -1)
            val scale = intent.getIntExtra(BatteryManager.EXTRA_SCALE, -1)
            batteryPercent = if (level >= 0 && scale > 0) (level * 100f / scale).toInt() else -1
            batteryState = intent.getIntExtra(
                BatteryManager.EXTRA_STATUS,
                BatteryManager.BATTERY_STATUS_UNKNOWN
            )
        }
        updateBatteryViews()
        updateIndicator()
    }

    private fun updateBatteryViews() {
        if (!::batteryTitle.isInitialized) return
        if (batteryPercent < 0) {
            batteryTitle.text = "Battery  --%"
            batteryDetail.text = "Battery status unavailable"
            batteryProgress.progress = 0
            return
        }
        val charging = isCharging()
        val low = batteryPercent <= LOW_BATTERY_PERCENT
        batteryTitle.text = (if (charging) "⚡  " else "") + "Battery  $batteryPercent%"
        batteryDetail.text = when {
            low && charging -> "Low battery · charging"
            low -> "Low battery · save power"
            charging -> "Charging"
            else -> "Not charging"
        }
        batteryDetail.setTextColor(if (low) LOW_COLOR else SUBTLE)
        batteryAnimator?.cancel()
        batteryAnimator = ValueAnimator.ofInt(batteryProgress.progress, batteryPercent).apply {
            duration = 260
            addUpdateListener { batteryProgress.progress = it.animatedValue as Int }
            start()
        }
        batteryProgress.progressTintList = ColorStateList.valueOf(
            when {
                low -> LOW_COLOR
                charging -> CHARGING_COLOR
                else -> ACCENT
            }
        )
    }

    private fun updateIndicator() {
        if (!::indicator.isInitialized) return
        val color = when {
            batteryPercent in 0..LOW_BATTERY_PERCENT -> LOW_COLOR
            isCharging() -> CHARGING_COLOR
            else -> ACCENT
        }
        indicator.background = rounded(color, dp(6))
        chargingAnimator?.cancel()
        chargingAnimator = null
        indicator.alpha = 1f
        if (isCharging()) {
            chargingAnimator = ObjectAnimator.ofFloat(indicator, View.ALPHA, 1f, 0.42f, 1f).apply {
                duration = 900
                repeatCount = ValueAnimator.INFINITE
                repeatMode = ValueAnimator.RESTART
                start()
            }
        }
    }

    private fun isCharging(): Boolean =
        batteryState == BatteryManager.BATTERY_STATUS_CHARGING ||
            batteryState == BatteryManager.BATTERY_STATUS_FULL

    private fun receiveNotification(intent: Intent) {
        val pendingIntent = if (Build.VERSION.SDK_INT >= 33) {
            intent.getParcelableExtra(
                IslandNotificationListener.EXTRA_PENDING_INTENT,
                PendingIntent::class.java
            )
        } else {
            @Suppress("DEPRECATION")
            intent.getParcelableExtra(IslandNotificationListener.EXTRA_PENDING_INTENT) as? PendingIntent
        }
        showNotification(
            IslandNotificationData(
                key = intent.getStringExtra(IslandNotificationListener.EXTRA_KEY).orEmpty(),
                packageName = intent.getStringExtra(IslandNotificationListener.EXTRA_PACKAGE).orEmpty(),
                title = intent.getStringExtra(IslandNotificationListener.EXTRA_TITLE).orEmpty(),
                text = intent.getStringExtra(IslandNotificationListener.EXTRA_TEXT).orEmpty(),
                contentIntent = pendingIntent
            )
        )
    }

    private fun showNotification(data: IslandNotificationData) {
        notification = data
        notificationTitle.text = data.title.ifBlank { "Notification" }
        notificationText.text = data.text
        try {
            notificationIcon.setImageDrawable(packageManager.getApplicationIcon(data.packageName))
        } catch (_: Exception) {
            notificationIcon.setImageDrawable(null)
            notificationIcon.background = rounded(Color.rgb(48, 49, 60), dp(12))
        }
        islandTitle.text = "  ${data.title.ifBlank { "Notification" }}"
        changeState(IslandState.NOTIFICATION)
    }

    private fun clearNotification(key: String?) {
        if (notification?.key != key) return
        notification = null
        islandTitle.text = "  Dynamic Island"
        changeState(IslandState.BATTERY)
    }

    private fun receiveMusic(intent: Intent) {
        val title = intent.getStringExtra(IslandNotificationListener.EXTRA_MUSIC_TITLE)
        music = if (title.isNullOrBlank()) null else IslandMusicData(
            packageName = intent.getStringExtra(IslandNotificationListener.EXTRA_MUSIC_PACKAGE).orEmpty(),
            title = title,
            artist = intent.getStringExtra(IslandNotificationListener.EXTRA_MUSIC_ARTIST).orEmpty(),
            album = intent.getStringExtra(IslandNotificationListener.EXTRA_MUSIC_ALBUM).orEmpty(),
            isPlaying = intent.getBooleanExtra(IslandNotificationListener.EXTRA_MUSIC_PLAYING, false)
        )
        showMusic(music)
    }

    private fun showMusic(data: IslandMusicData?) {
        music = data
        if (!::musicTitle.isInitialized) return
        musicCard.visibility = if (data == null) View.GONE else View.VISIBLE
        if (data != null) {
            musicTitle.text = data.title
            val creator = data.artist.ifBlank { data.album }
            musicDetail.text = listOf(creator, if (data.isPlaying) "Playing" else "Paused")
                .filter(String::isNotBlank)
                .joinToString(" · ")
            if (state != IslandState.NOTIFICATION) islandTitle.text = "  ♫ ${data.title}"
        } else if (notification == null) {
            islandTitle.text = "  Dynamic Island"
        }
        if (state == IslandState.BATTERY) {
            changeState(IslandState.BATTERY)
        }
    }

    private fun openNotification() {
        val pendingIntent = notification?.contentIntent ?: return
        try {
            pendingIntent.send()
            collapse()
        } catch (_: Exception) {
            // A notification action can be canceled after the preview was received.
        }
    }

    private fun openSettings() = launch(Intent(Settings.ACTION_SETTINGS))

    private fun openLauncher() {
        launch(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_HOME))
    }

    private fun launch(intent: Intent) {
        try {
            startActivity(intent.addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
            collapse()
        } catch (_: RuntimeException) {
            // The overlay remains available if a device does not resolve a shortcut.
        }
    }

    private fun updateTopOffset(offsetDp: Int) {
        if (!::windowParams.isInitialized) return
        val target = statusBarHeight() + dp(offsetDp)
        ValueAnimator.ofInt(windowParams.y, target).apply {
            duration = 220
            addUpdateListener {
                windowParams.y = it.animatedValue as Int
                updateWindowLayout()
            }
            start()
        }
    }

    private fun updateWindowLayout() {
        try {
            if (::island.isInitialized && ::windowParams.isInitialized) {
                windowManager.updateViewLayout(island, windowParams)
            }
        } catch (_: RuntimeException) {
            stopSelf()
        }
    }

    private fun actionButton(title: String, action: () -> Unit) = Button(this).apply {
        text = title
        textSize = 10f
        isAllCaps = false
        minWidth = 0
        minimumWidth = 0
        setPadding(dp(2), 0, dp(2), 0)
        setOnClickListener { action() }
    }

    private fun actionParams() = LinearLayout.LayoutParams(0, dp(40), 1f).apply {
        setMargins(dp(1), 0, dp(1), 0)
    }

    private fun text(value: String, size: Int, color: Int, bold: Boolean) =
        TextView(this).apply {
            text = value
            textSize = size.toFloat()
            setTextColor(color)
            if (bold) setTypeface(Typeface.DEFAULT, Typeface.BOLD)
        }

    private fun rounded(color: Int, radius: Int) = GradientDrawable().apply {
        setColor(color)
        cornerRadius = radius.toFloat()
    }

    private fun compactWidth() =
        minOf(dp(164), resources.displayMetrics.widthPixels - dp(24))

    private fun expandedWidth() =
        minOf(dp(356), resources.displayMetrics.widthPixels - dp(24))

    private fun topOffsetDp() = getSharedPreferences(PREFERENCES, MODE_PRIVATE)
        .getInt(KEY_TOP_OFFSET_DP, DEFAULT_TOP_OFFSET_DP)
        .coerceIn(0, MAX_TOP_OFFSET_DP)

    private fun statusBarHeight(): Int = try {
        val id = resources.getIdentifier("status_bar_height", "dimen", "android")
        if (id > 0) resources.getDimensionPixelSize(id) else 0
    } catch (_: RuntimeException) {
        0
    }

    private fun dp(value: Int) = (value * resources.displayMetrics.density + 0.5f).toInt()

    private fun dismissIsland() = stopSelf()

    private fun onSwipe(upward: Boolean) {
        if (upward) collapse() else dismissIsland()
    }

    private fun stopForegroundCompat() {
        try {
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N) {
                stopForeground(STOP_FOREGROUND_REMOVE)
            } else {
                @Suppress("DEPRECATION")
                stopForeground(true)
            }
        } catch (_: RuntimeException) {
            // The service may not have reached its foreground state.
        }
    }

    override fun onDestroy() {
        isRunning = false
        chargingAnimator?.cancel()
        batteryAnimator?.cancel()
        sizeAnimator?.cancel()
        if (receiverRegistered) {
            try {
                unregisterReceiver(islandReceiver)
            } catch (_: RuntimeException) {
                // The receiver may already have been unregistered.
            }
            receiverRegistered = false
        }
        if (::island.isInitialized) {
            try {
                windowManager.removeView(island)
            } catch (_: RuntimeException) {
                // The system may already have detached the overlay.
            }
        }
        stopForegroundCompat()
        super.onDestroy()
    }

    override fun onBind(intent: Intent?): IBinder? = null

    private inner class IslandContainer(context: Context) : LinearLayout(context) {
        private val touchSlop = ViewConfiguration.get(context).scaledTouchSlop
        private var downX = 0f
        private var downY = 0f

        override fun onInterceptTouchEvent(event: MotionEvent): Boolean {
            if (event.actionMasked == MotionEvent.ACTION_DOWN) {
                downX = event.rawX
                downY = event.rawY
            } else if (event.actionMasked == MotionEvent.ACTION_MOVE) {
                if (kotlin.math.abs(event.rawX - downX) > touchSlop ||
                    kotlin.math.abs(event.rawY - downY) > touchSlop
                ) return true
            }
            return super.onInterceptTouchEvent(event)
        }

        override fun onTouchEvent(event: MotionEvent): Boolean {
            if (event.actionMasked == MotionEvent.ACTION_UP) {
                val dx = event.rawX - downX
                val dy = event.rawY - downY
                if (kotlin.math.abs(dx) > touchSlop || kotlin.math.abs(dy) > touchSlop) {
                    onSwipe(dy < -touchSlop)
                }
            }
            return true
        }
    }

    private enum class IslandState { COMPACT, BATTERY, NOTIFICATION }

    companion object {
        const val ACTION_OFFSET_CHANGED = "com.a7dynamicisland.OFFSET_CHANGED"
        const val EXTRA_OFFSET_DP = "offset_dp"
        const val PREFERENCES = "island_settings"
        const val KEY_TOP_OFFSET_DP = "top_offset_dp"

        @Volatile
        var isRunning = false
            private set

        private const val CHANNEL_ID = "dynamic_island_service"
        private const val NOTIFICATION_ID = 7
        private const val LOW_BATTERY_PERCENT = 20
        private const val DEFAULT_TOP_OFFSET_DP = 8
        private const val MAX_TOP_OFFSET_DP = 96
        private const val ACCENT = 0xFF8B7CFF.toInt()
        private const val SUBTLE = 0xFFB5B7C5.toInt()
        private const val LOW_COLOR = 0xFFFF7E5B.toInt()
        private const val CHARGING_COLOR = 0xFF69DCAE.toInt()
    }
}

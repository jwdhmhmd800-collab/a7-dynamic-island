package com.a7dynamicisland

import android.app.Activity
import android.app.NotificationManager
import android.Manifest
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.graphics.Color
import android.graphics.Typeface
import android.graphics.drawable.GradientDrawable
import android.net.Uri
import android.content.pm.PackageManager
import android.os.Build
import android.os.Bundle
import android.provider.Settings
import android.view.Gravity
import android.widget.Button
import android.widget.LinearLayout
import android.widget.ScrollView
import android.widget.SeekBar
import android.widget.TextView

class MainActivity : Activity() {
    private lateinit var overlayBadge: TextView
    private lateinit var notificationBadge: TextView
    private lateinit var serviceBadge: TextView
    private lateinit var offsetLabel: TextView
    private lateinit var offsetSlider: SeekBar
    private var offsetSliderReady = false
    private var startAfterNotificationPermission = false

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)

        val scroll = ScrollView(this).apply {
            setBackgroundColor(Color.rgb(15, 16, 20))
            isFillViewport = true
        }
        val page = LinearLayout(this).apply {
            orientation = LinearLayout.VERTICAL
            setPadding(dp(24), dp(36), dp(24), dp(28))
        }
        scroll.addView(page)

        page.addView(label("A7  /  PERSONAL OVERLAY", 11, ACCENT, true), fullWidth())
        page.addView(label("Dynamic Island", 30, Color.WHITE, true), fullWidth().apply {
            topMargin = dp(8)
        })
        page.addView(label(
            "A calm home for battery status and notifications, always one tap away.",
            15,
            SUBTLE,
            false
        ), fullWidth().apply { topMargin = dp(8) })

        addSection(page, "Permissions")
        overlayBadge = badge()
        page.addView(overlayBadge, fullWidth())
        page.addView(button("Allow display over other apps") {
            requestOverlayPermission()
        }, buttonParams())

        notificationBadge = badge()
        page.addView(notificationBadge, fullWidth().apply { topMargin = dp(14) })
        page.addView(button("Open notification access settings") {
            requestNotificationAccess()
        }, buttonParams())

        addSection(page, "Island position")
        offsetLabel = label("", 13, Color.rgb(210, 211, 222), true)
        page.addView(offsetLabel, fullWidth())
        offsetSlider = SeekBar(this).apply { max = MAX_TOP_OFFSET_DP }
        page.addView(offsetSlider, fullWidth().apply { topMargin = dp(5) })
        offsetSlider.setOnSeekBarChangeListener(object : SeekBar.OnSeekBarChangeListener {
            override fun onProgressChanged(seekBar: SeekBar?, progress: Int, fromUser: Boolean) {
                if (!offsetSliderReady) return
                offsetLabel.text = "Top offset  ·  $progress dp"
                getSharedPreferences(IslandService.PREFERENCES, MODE_PRIVATE)
                    .edit().putInt(IslandService.KEY_TOP_OFFSET_DP, progress).apply()
                sendBroadcast(
                    Intent(IslandService.ACTION_OFFSET_CHANGED)
                        .setPackage(packageName)
                        .putExtra(IslandService.EXTRA_OFFSET_DP, progress)
                )
            }

            override fun onStartTrackingTouch(seekBar: SeekBar?) = Unit
            override fun onStopTrackingTouch(seekBar: SeekBar?) = Unit
        })

        addSection(page, "Island service")
        serviceBadge = badge()
        page.addView(serviceBadge, fullWidth())
        page.addView(button("Start Dynamic Island") { startIsland() }, buttonParams())
        page.addView(button("Stop Dynamic Island") { stopIsland() }, buttonParams())

        setContentView(scroll)
        val offset = getSharedPreferences(IslandService.PREFERENCES, MODE_PRIVATE)
            .getInt(IslandService.KEY_TOP_OFFSET_DP, DEFAULT_TOP_OFFSET_DP)
            .coerceIn(0, MAX_TOP_OFFSET_DP)
        offsetSlider.progress = offset
        offsetLabel.text = "Top offset  ·  $offset dp"
        offsetSliderReady = true
        refreshStatuses()
    }

    override fun onResume() {
        super.onResume()
        refreshStatuses()
    }

    @Deprecated("Permission callback is retained for Android 10 compatibility.")
    override fun onRequestPermissionsResult(
        requestCode: Int,
        permissions: Array<out String>,
        grantResults: IntArray
    ) {
        super.onRequestPermissionsResult(requestCode, permissions, grantResults)
        if (requestCode == REQUEST_NOTIFICATIONS && startAfterNotificationPermission) {
            startAfterNotificationPermission = false
            startIslandService()
        }
    }

    private fun requestOverlayPermission() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M && !Settings.canDrawOverlays(this)) {
            safely {
                startActivity(
                    Intent(
                        Settings.ACTION_MANAGE_OVERLAY_PERMISSION,
                        Uri.parse("package:$packageName")
                    )
                )
            }
        } else {
            refreshStatuses()
        }
    }

    private fun requestNotificationAccess() {
        safely { startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_SETTINGS)) }
    }

    private fun startIsland() {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M && !Settings.canDrawOverlays(this)) {
            setBadge(overlayBadge, "Overlay access · Required before starting", false)
            requestOverlayPermission()
            return
        }
        if (Build.VERSION.SDK_INT >= 33 &&
            checkSelfPermission(Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            startAfterNotificationPermission = true
            setBadge(serviceBadge, "Service · Allow its notification to continue", false)
            requestPermissions(arrayOf(Manifest.permission.POST_NOTIFICATIONS), REQUEST_NOTIFICATIONS)
            return
        }
        startIslandService()
    }

    private fun startIslandService() {
        try {
            val service = Intent(this, IslandService::class.java)
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) startForegroundService(service)
            else startService(service)
            setBadge(serviceBadge, "Service · Starting", true)
        } catch (_: RuntimeException) {
            setBadge(serviceBadge, "Service · Could not start", false)
        }
    }

    private fun stopIsland() {
        try {
            stopService(Intent(this, IslandService::class.java))
            setBadge(serviceBadge, "Service · Stopped", false)
        } catch (_: RuntimeException) {
            setBadge(serviceBadge, "Service · Could not stop", false)
        }
    }

    private fun refreshStatuses() {
        if (!::overlayBadge.isInitialized) return
        val overlayAllowed = Build.VERSION.SDK_INT < Build.VERSION_CODES.M ||
            Settings.canDrawOverlays(this)
        setBadge(
            overlayBadge,
            if (overlayAllowed) "Overlay access · Ready" else "Overlay access · Needed",
            overlayAllowed
        )
        val notificationsAllowed = isNotificationAccessEnabled()
        setBadge(
            notificationBadge,
            if (notificationsAllowed) "Notification access · Ready"
            else "Notification access · Optional",
            notificationsAllowed
        )
        val running = IslandService.isRunning
        setBadge(serviceBadge, if (running) "Service · Running" else "Service · Stopped", running)
    }

    private fun isNotificationAccessEnabled(): Boolean {
        return try {
            val manager = getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
            manager?.isNotificationListenerAccessGranted(
                ComponentName(this, IslandNotificationListener::class.java)
            ) == true
        } catch (_: RuntimeException) {
            false
        }
    }

    private fun addSection(parent: LinearLayout, title: String) {
        parent.addView(label(title, 13, Color.rgb(149, 151, 167), true), fullWidth().apply {
            topMargin = dp(27)
            bottomMargin = dp(10)
        })
    }

    private fun badge(): TextView = label("", 12, Color.WHITE, true).apply {
        gravity = Gravity.CENTER_VERTICAL
        setPadding(dp(12), 0, dp(12), 0)
        minHeight = dp(34)
    }

    private fun setBadge(view: TextView, text: String, enabled: Boolean) {
        val color = if (enabled) Color.rgb(100, 212, 166) else Color.rgb(255, 159, 132)
        view.text = text
        view.setTextColor(color)
        view.background = GradientDrawable().apply {
            setColor(Color.argb(30, Color.red(color), Color.green(color), Color.blue(color)))
            cornerRadius = dp(20).toFloat()
            setStroke(dp(1), Color.argb(80, Color.red(color), Color.green(color), Color.blue(color)))
        }
    }

    private fun label(value: String, size: Int, color: Int, bold: Boolean): TextView =
        TextView(this).apply {
            text = value
            textSize = size.toFloat()
            setTextColor(color)
            if (bold) setTypeface(Typeface.DEFAULT, Typeface.BOLD)
        }

    private fun button(title: String, action: () -> Unit): Button =
        Button(this).apply {
            text = title
            isAllCaps = false
            setOnClickListener { action() }
        }

    private fun buttonParams() = fullWidth().apply { topMargin = dp(8) }

    private fun fullWidth() = LinearLayout.LayoutParams(
        LinearLayout.LayoutParams.MATCH_PARENT,
        LinearLayout.LayoutParams.WRAP_CONTENT
    )

    private fun safely(action: () -> Unit) {
        try {
            action()
        } catch (_: RuntimeException) {
            // The requested Settings screen may be unavailable on customized devices.
        }
    }

    private fun dp(value: Int) = (value * resources.displayMetrics.density + 0.5f).toInt()

    companion object {
        private const val ACCENT = 0xFF9C8FFF.toInt()
        private const val SUBTLE = 0xFFB1B3C1.toInt()
        private const val DEFAULT_TOP_OFFSET_DP = 8
        private const val MAX_TOP_OFFSET_DP = 96
        private const val REQUEST_NOTIFICATIONS = 34
    }
}

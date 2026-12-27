// SPDX-License-Identifier: GPL-3.0-or-later
package io.github.cs1o.senpu.service

import android.accessibilityservice.AccessibilityService
import android.annotation.SuppressLint
import android.app.Notification
import android.content.ActivityNotFoundException
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.Color
import android.graphics.PixelFormat
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import android.view.View
import android.view.WindowManager
import android.view.accessibility.AccessibilityEvent
import io.github.cs1o.senpu.Launcher
import io.github.cs1o.senpu.R
import io.github.cs1o.senpu.ui.Popup
import io.github.cs1o.senpu.ui.toast

/**
 * Sperrt den Bildschirm. Android erlaubt das nur einem Bedienungshilfen-Dienst.
 * Der Dienst bekommt keine Bildschirminhalte und wertet keine Ereignisse aus.
 */
class LockService : AccessibilityService() {
    override fun onServiceConnected() { instance = this }
    override fun onUnbind(intent: Intent?): Boolean {
        instance = null
        uncover()
        return super.onUnbind(intent)
    }
    override fun onAccessibilityEvent(event: AccessibilityEvent?) {}
    override fun onInterrupt() {}

    private val handler = Handler(Looper.getMainLooper())
    private var cover: View? = null
    private val screen = object : BroadcastReceiver() {
        override fun onReceive(c: Context, i: Intent) {
            if (i.action == Intent.ACTION_SCREEN_ON) uncover() else handler.postDelayed({ uncover() }, 350)
        }
    }

    /**
     * Android braucht zum Ausschalten einen Moment und zeigt dabei kurz Teile des Sperrbildschirms.
     * Eine schwarze Fläche über allem lässt das Display sofort dunkel wirken und verdeckt das Aufblitzen.
     */
    private fun lockNow(): Boolean {
        cover()
        val ok = performGlobalAction(GLOBAL_ACTION_LOCK_SCREEN)
        if (!ok) uncover()
        return ok
    }

    private fun cover() {
        if (cover != null) return
        val v = View(this).apply { setBackgroundColor(Color.BLACK) }
        val lp = WindowManager.LayoutParams(
            WindowManager.LayoutParams.MATCH_PARENT, WindowManager.LayoutParams.MATCH_PARENT,
            WindowManager.LayoutParams.TYPE_ACCESSIBILITY_OVERLAY,
            WindowManager.LayoutParams.FLAG_NOT_FOCUSABLE or WindowManager.LayoutParams.FLAG_LAYOUT_IN_SCREEN or WindowManager.LayoutParams.FLAG_LAYOUT_NO_LIMITS,
            PixelFormat.OPAQUE,
        )
        lp.fitInsetsTypes = 0
        lp.layoutInDisplayCutoutMode = WindowManager.LayoutParams.LAYOUT_IN_DISPLAY_CUTOUT_MODE_ALWAYS
        lp.windowAnimations = 0
        try {
            getSystemService(WindowManager::class.java).addView(v, lp)
        } catch (_: RuntimeException) {
            return
        }
        cover = v
        registerReceiver(screen, IntentFilter(Intent.ACTION_SCREEN_OFF).apply { addAction(Intent.ACTION_SCREEN_ON) })
        // Falls das Display wider Erwarten anbleibt, darf es nicht schwarz bleiben
        handler.postDelayed({ uncover() }, 2500)
    }

    private fun uncover() {
        handler.removeCallbacksAndMessages(null)
        val v = cover ?: return
        cover = null
        try {
            unregisterReceiver(screen)
            getSystemService(WindowManager::class.java).removeViewImmediate(v)
        } catch (_: IllegalArgumentException) {
        }
    }

    companion object {
        @SuppressLint("StaticFieldLeak")
        private var instance: LockService? = null
        val enabled get() = instance != null

        fun lock(host: Launcher) {
            if (instance?.lockNow() == true) return
            Popup(host).setTitle(R.string.lock_title).setMessage(R.string.lock_text)
                .setPositiveButton(R.string.open_settings) { _, _ -> openSettings(host) }
                .setNegativeButton(R.string.later, null).show()
        }

        fun openSettings(c: Context) = try {
            c.startActivity(Intent(Settings.ACTION_ACCESSIBILITY_SETTINGS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
        } catch (_: ActivityNotFoundException) {
        }

        /** Öffnet die Benachrichtigungen, bevorzugt über den Dienst, sonst über die Statusleiste. */
        @SuppressLint("WrongConstant", "PrivateApi")
        fun notifications(host: Launcher) {
            if (instance?.performGlobalAction(GLOBAL_ACTION_NOTIFICATIONS) == true) return
            try {
                val bar = host.getSystemService("statusbar")
                Class.forName("android.app.StatusBarManager").getMethod("expandNotificationsPanel").invoke(bar)
            } catch (_: Exception) {
                host.toast(R.string.notifications_fail)
            }
        }
    }
}

/** Zahl der Benachrichtigungen je App. Es wird nur gezählt, Inhalte liest der Launcher nicht. */
object Badges {
    private var counts: Map<String, Int> = emptyMap()
    val listeners = ArrayList<() -> Unit>()
    private val main = Handler(Looper.getMainLooper())

    fun count(pkg: String) = counts[pkg] ?: 0

    fun publish(next: Map<String, Int>) {
        main.post {
            if (next == counts) return@post
            counts = next
            listeners.toList().forEach { it() }
        }
    }

    fun allowed(c: Context): Boolean =
        Settings.Secure.getString(c.contentResolver, "enabled_notification_listeners").orEmpty().split(':')
            .any { ComponentName.unflattenFromString(it)?.packageName == c.packageName }

    fun openSettings(c: Context) {
        val me = ComponentName(c, BadgeService::class.java)
        try {
            c.startActivity(Intent(Settings.ACTION_NOTIFICATION_LISTENER_DETAIL_SETTINGS).putExtra(Settings.EXTRA_NOTIFICATION_LISTENER_COMPONENT_NAME, me.flattenToString()))
        } catch (_: ActivityNotFoundException) {
            c.startActivity(Intent("android.settings.ACTION_NOTIFICATION_LISTENER_SETTINGS"))
        }
    }
}

class BadgeService : NotificationListenerService() {
    private val handler = Handler(Looper.getMainLooper())
    private val recount = Runnable { count() }

    override fun onListenerConnected() = later()
    override fun onListenerDisconnected() = Badges.publish(emptyMap())
    override fun onNotificationPosted(n: StatusBarNotification?) = later()
    override fun onNotificationRemoved(n: StatusBarNotification?) = later()
    override fun onNotificationRankingUpdate(map: RankingMap?) = later()

    private fun later() {
        handler.removeCallbacks(recount)
        handler.postDelayed(recount, 200)
    }

    private fun count() {
        val active = try {
            activeNotifications ?: return
        } catch (_: RuntimeException) {
            return
        }
        val ranking = Ranking()
        val order = currentRanking
        val sums = HashMap<String, Int>()
        for (s in active) {
            val n = s.notification
            // Laufende Musik, Downloads und Sammeleinträge sind keine neuen Nachrichten
            if (s.isOngoing || !s.isClearable) continue
            if (n.flags and Notification.FLAG_GROUP_SUMMARY != 0) continue
            if (order != null && order.getRanking(s.key, ranking) && !ranking.canShowBadge()) continue
            sums.merge(s.packageName, maxOf(1, n.number), Int::plus)
        }
        Badges.publish(sums)
    }

    override fun onDestroy() {
        handler.removeCallbacks(recount)
        super.onDestroy()
    }
}

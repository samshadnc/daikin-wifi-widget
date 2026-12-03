/*
 * Daikin Control
 * Copyright (c) 2026 Mohamed Samshad. All rights reserved.
 * See LICENSE and USAGE_POLICY.md in the project root.
 */
package app.daikinctl.widget

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.Service
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import android.os.Handler
import android.os.IBinder
import android.os.Looper
import app.daikinctl.R

/**
 * Runs widget button taps as a short foreground service.
 *
 * Android 15+ (and Samsung with battery saver) blocks network access for apps in the background, so a widget's
 * broadcast receiver can't reach the AC. Starting a foreground service from a widget tap is explicitly allowed,
 * and while it runs the app counts as foreground and has network. It stops itself as soon as the command is done.
 */
class WidgetActionService : Service() {
    private val main = Handler(Looper.getMainLooper())
    private var active = 0

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        goForeground()
        if (intent == null) {
            stopIfIdle()
            return START_NOT_STICKY
        }
        active++
        AcWidgetProvider.handleAction(this, intent) {
            main.post {
                active--
                stopIfIdle()
            }
        }
        return START_NOT_STICKY
    }

    private fun stopIfIdle() {
        if (active <= 0) {
            stopForeground(STOP_FOREGROUND_REMOVE)
            stopSelf()
        }
    }

    // A shortService gets ~3 minutes; the work takes seconds, but stop cleanly if the system says time is up.
    override fun onTimeout(startId: Int) = stopSelf()
    override fun onTimeout(startId: Int, fgsType: Int) = stopSelf()

    private fun goForeground() {
        val nm = getSystemService(NotificationManager::class.java)
        if (nm.getNotificationChannel(CHANNEL) == null) {
            nm.createNotificationChannel(
                NotificationChannel(CHANNEL, "Widget commands", NotificationManager.IMPORTANCE_MIN).apply {
                    description = "Shown briefly while a widget button talks to the AC"
                    setShowBadge(false)
                },
            )
        }
        val n = Notification.Builder(this, CHANNEL)
            .setSmallIcon(R.drawable.ic_fan)
            .setContentTitle("Sending to AC…")
            .setOngoing(true)
            .build()
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE) {
            startForeground(NOTIFICATION_ID, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_SHORT_SERVICE)
        } else {
            startForeground(NOTIFICATION_ID, n)
        }
    }

    companion object {
        private const val CHANNEL = "widget_commands"
        private const val NOTIFICATION_ID = 1
    }
}

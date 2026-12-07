/*
 * Daikin Control
 * Copyright (c) 2026 Mohamed Samshad. All rights reserved.
 * See LICENSE and USAGE_POLICY.md in the project root.
 */
package app.daikinctl.widget

import android.app.AlarmManager
import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.Bundle
import android.os.SystemClock
import android.util.SizeF
import android.view.View
import android.widget.RemoteViews
import app.daikinctl.MainActivity
import app.daikinctl.R
import app.daikinctl.data.Control
import app.daikinctl.data.DaikinClient
import app.daikinctl.data.Device
import app.daikinctl.data.Fan
import app.daikinctl.data.Store
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.CoroutineStart
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeout
import kotlinx.coroutines.Job

/**
 * Home-screen widget: power, temperature −/+, fan speed.
 * Taps update the cached state and the widget immediately, then send the command to the adapter.
 */
class AcWidgetProvider : AppWidgetProvider() {

    // Network work never runs in this receiver: on Android 15+/Samsung, background apps have their network blocked
    // (APP_BACKGROUND / battery saver). Button taps go to WidgetActionService, a short foreground service, instead.
    override fun onUpdate(context: Context, mgr: AppWidgetManager, ids: IntArray) {
        val store = Store(context)
        ids.forEach { render(context, mgr, it, store, null) }
    }

    override fun onAppWidgetOptionsChanged(context: Context, mgr: AppWidgetManager, widgetId: Int, newOptions: Bundle) {
        render(context, mgr, widgetId, Store(context), null) // show/hide the preset row after a resize (pre-Android 12)
    }

    override fun onDeleted(context: Context, ids: IntArray) {
        val store = Store(context)
        ids.forEach { store.removeWidget(it) }
    }

    companion object {
        const val ACTION_POWER = "app.daikinctl.widget.POWER"
        const val ACTION_TEMP_UP = "app.daikinctl.widget.TEMP_UP"
        const val ACTION_TEMP_DOWN = "app.daikinctl.widget.TEMP_DOWN"
        const val ACTION_FAN = "app.daikinctl.widget.FAN"
        const val ACTION_REFRESH = "app.daikinctl.widget.REFRESH"
        const val ACTION_PRESET = "app.daikinctl.widget.PRESET"
        const val EXTRA_PRESET = "preset"
        /** Boost button: boost preset for 10 → 20 → 30 min; a 4th tap switches to the "after" preset now. */
        const val ACTION_BOOST = "app.daikinctl.widget.BOOST"
        /** Fired by an alarm when a boost ends: switch to the "after" preset. */
        const val ACTION_BOOST_END = "app.daikinctl.widget.BOOST_END"
        const val EXTRA_DEVICE = "device"
        const val EXTRA_END = "end"
        val BOOST_MINUTES = listOf(10, 20, 30)

        /** Widget height (dp) from which the preset row is shown. */
        private const val PRESET_ROW_MIN_HEIGHT = 150f
        private val PRESET_BUTTONS = intArrayOf(R.id.w_p1, R.id.w_p2, R.id.w_p3)

        /** Wait this long after the last tap before sending, so a burst of taps becomes one command. */
        private const val SETTLE_MS = 400L
        /** The adapter drops connections made right after a command; give it a moment before reading back. */
        private const val AFTER_SET_MS = 1_000L
        /** A worker "running" longer than this is stuck: it gets replaced instead of swallowing taps. */
        private const val STALE_MS = 25_000L

        private val scope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        private val lock = Any()
        private val desired = HashMap<String, Control>() // guarded by lock: latest state the user asked for
        private val workers = HashMap<String, Worker>()   // guarded by lock: at most one live worker per AC

        /** One network worker per AC; [waiters] are told when it is done (the service stops when all are done). */
        private class Worker(val started: Long) {
            lateinit var job: Job
            val waiters = mutableListOf<() -> Unit>()
        }

        /** Handle one widget button tap (called by WidgetActionService); [done] runs once the work is finished. */
        fun handleAction(context: Context, intent: Intent, done: () -> Unit) {
            val action = intent.action
            val widgetId = intent.getIntExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, -1)
            val store = Store(context)
            val device = intent.getStringExtra(EXTRA_DEVICE)?.let(store::device) ?: store.widgetDevice(widgetId)
            if (action == null || device == null) return done()

            if (action == ACTION_BOOST_END) return endBoost(context, store, device, intent.getLongExtra(EXTRA_END, 0), done)

            if (action == ACTION_REFRESH) {
                updateDevice(context, device.id, status = "Refreshing…")
                kick(context, device, done)
                return
            }

            // A tap only changes the *desired* state (instantly shown on the widget). Network traffic is handled by a
            // single worker per AC that sends just the latest desired state, so taps never queue up as separate commands.
            val changed = synchronized(lock) {
                val base = desired[device.id] ?: store.cachedControl(device.id) ?: return@synchronized false
                if (action != ACTION_BOOST) cancelBoost(context, device.id) // any other control overrides a boost
                val next = when (action) {
                    ACTION_BOOST -> boostTap(context, store, device, base)
                    ACTION_POWER -> base.copy(power = !base.power)
                    ACTION_TEMP_UP -> base.stepTemp(+0.5)
                    ACTION_TEMP_DOWN -> base.stepTemp(-0.5)
                    ACTION_FAN -> base.copy(fanRate = Fan.next(base.fanRate))
                    ACTION_PRESET -> store.presets().firstOrNull { it.name == intent.getStringExtra(EXTRA_PRESET) }
                        ?.applyTo(base) ?: base
                    else -> base
                }
                desired[device.id] = next
                store.cacheControl(device.id, next)
                true
            }
            // No cached state yet (first use): fetch it; the next tap will act on it.
            updateDevice(context, device.id, status = if (changed) "Sending…" else "Connecting…")
            kick(context, device, done)
        }

        /** Run the AC's worker, or hand this tap to the one already running (it sends the latest desired state). */
        private fun kick(context: Context, device: Device, done: () -> Unit) {
            synchronized(lock) {
                val cur = workers[device.id]
                if (cur != null && cur.job.isActive && SystemClock.elapsedRealtime() - cur.started < STALE_MS) {
                    cur.waiters.add(done)
                    return
                }
                if (cur != null) { // stuck: replace it; its taps are covered by the new worker
                    cur.job.cancel()
                    cur.waiters.forEach { it() }
                    cur.waiters.clear()
                }
                val w = Worker(SystemClock.elapsedRealtime())
                w.waiters.add(done)
                workers[device.id] = w
                w.job = scope.launch(start = CoroutineStart.LAZY) { runWorker(context.applicationContext, device, w) }
                w.job.start()
            }
        }

        private suspend fun runWorker(context: Context, device: Device, me: Worker) {
            val store = Store(context)
            var sent: Control? = null
            var status: String? = null
            val t0 = SystemClock.elapsedRealtime()
            fun ms() = SystemClock.elapsedRealtime() - t0
            try {
                withTimeout(STALE_MS) {
                    while (true) {
                        delay(SETTLE_MS)
                        val want = synchronized(lock) { desired[device.id] }
                        if (want != null && want != sent) {
                            val ts = ms()
                            DaikinClient.setControl(device, want)
                            sent = want
                            android.util.Log.i("AcWidget", "command sent: ${ms()} ms after tap (request ${ms() - ts} ms)")
                            delay(AFTER_SET_MS)
                            continue // the user may have tapped again while we were sending
                        }
                        // Settled: read back the real state. After a command it is best-effort (one try).
                        val c = if (sent != null) runCatching { DaikinClient.control(device, attempts = 1) }.getOrNull()
                        else DaikinClient.control(device)
                        // A command doesn't change room readings, so only read sensors on a plain refresh.
                        val sens = if (sent != null) null else runCatching { DaikinClient.sensors(device, attempts = 1) }.getOrNull()
                        val finished = synchronized(lock) {
                            val latest = desired[device.id]
                            if (latest != null && latest != sent) return@synchronized false // new tap: loop & send
                            // Deregister under the same lock as the check, so any later tap starts a fresh worker.
                            if (workers[device.id] === me) {
                                workers.remove(device.id)
                                desired.remove(device.id)
                            }
                            c?.let { store.cacheControl(device.id, it) }
                            sens?.let { store.cacheSensors(device.id, it) }
                            true
                        }
                        if (finished) {
                            android.util.Log.i("AcWidget", "widget updated: ${ms()} ms after tap (read back ${if (c != null) "ok" else "failed"})")
                            break
                        }
                    }
                }
            } catch (e: Exception) {
                android.util.Log.w("AcWidget", "worker failed for ${device.host}", e)
                status = if (sent != null) null else "Offline – not sent"
            } finally {
                val (owner, waiters) = synchronized(lock) {
                    val owner = workers[device.id] === me || workers[device.id] == null
                    if (workers[device.id] === me) {
                        workers.remove(device.id)
                        desired.remove(device.id)
                    }
                    owner to me.waiters.toList().also { me.waiters.clear() }
                }
                // A replaced worker stays silent; its replacement renders the widget.
                if (owner) updateDevice(context, device.id, status)
                waiters.forEach { it() }
            }
        }


        /** Boost button tap: start or lengthen the boost (10 → 20 → 30 min), or end it now. Returns the new state. */
        private fun boostTap(context: Context, store: Store, device: Device, base: Control): Control {
            val cur = store.boost(device.id)
            val nextMinutes = if (cur == null) BOOST_MINUTES.first() else BOOST_MINUTES.firstOrNull { it > cur.minutes }
            if (nextMinutes == null) { // past the longest: finish now
                cancelBoost(context, device.id)
                return if (base.power) store.afterPreset().applyTo(base) else base
            }
            val now = System.currentTimeMillis()
            val start = cur?.let { it.endAt - it.minutes * 60_000L } ?: now // a longer boost counts from the first tap
            val b = Store.Boost(nextMinutes, maxOf(start + nextMinutes * 60_000L, now + 60_000L))
            store.setBoost(device.id, b)
            scheduleBoostEnd(context, device.id, b.endAt)
            android.util.Log.i("AcWidget", "boost ${b.minutes} min, ends ${java.util.Date(b.endAt)}")
            return store.boostPreset().applyTo(base)
        }

        /** Stops a running boost without changing the AC (the user took control). */
        fun cancelBoost(context: Context, deviceId: String) {
            val store = Store(context)
            if (store.boostRecord(deviceId) == null) return
            store.setBoost(deviceId, null)
            context.getSystemService(AlarmManager::class.java).cancel(boostEndIntent(context, deviceId, 0))
        }

        private fun boostEndIntent(context: Context, deviceId: String, endAt: Long) = PendingIntent.getForegroundService(
            context, "boost:$deviceId".hashCode(),
            Intent(context, WidgetActionService::class.java).setAction(ACTION_BOOST_END)
                .putExtra(EXTRA_DEVICE, deviceId).putExtra(EXTRA_END, endAt),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
        )

        /** Exact alarm that also fires while the phone sleeps; it starts WidgetActionService, which has network access. */
        private fun scheduleBoostEnd(context: Context, deviceId: String, endAt: Long) {
            val am = context.getSystemService(AlarmManager::class.java)
            val pi = boostEndIntent(context, deviceId, endAt)
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S || am.canScheduleExactAlarms()) {
                am.setExactAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, endAt, pi)
            } else {
                am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, endAt, pi) // without exact alarms: may run late
            }
        }

        /** Boost time is up: switch to the "after" preset, unless the AC was turned off meanwhile. */
        private fun endBoost(context: Context, store: Store, device: Device, endAt: Long, done: () -> Unit) {
            val b = store.boostRecord(device.id)
            if (b == null || b.endAt != endAt) return done() // cancelled, or replaced by a longer boost with its own alarm
            store.setBoost(device.id, null)
            android.util.Log.i("AcWidget", "boost ended (${b.minutes} min): switching to ${store.afterPresetName}")
            scope.launch {
                // Read the real state first: the AC may have been switched off with the remote or another app.
                val fresh = runCatching { DaikinClient.control(device) }.getOrNull() ?: store.cachedControl(device.id)
                if (fresh == null || !fresh.power) {
                    fresh?.let { store.cacheControl(device.id, it) }
                    updateDevice(context, device.id)
                    return@launch done()
                }
                synchronized(lock) {
                    val next = store.afterPreset().applyTo(desired[device.id] ?: fresh)
                    desired[device.id] = next
                    store.cacheControl(device.id, next)
                }
                updateDevice(context, device.id, status = "Sending…")
                kick(context, device, done)
            }
        }

        /** Re-render every widget showing [deviceId] from the cache. */
        fun updateDevice(context: Context, deviceId: String, status: String? = null) {
            val mgr = AppWidgetManager.getInstance(context)
            val store = Store(context)
            ids(context).filter { store.widgetDevice(it)?.id == deviceId }.forEach { render(context, mgr, it, store, status) }
        }

        /** Re-render all widgets from cache (called by the app after it changes something). */
        fun updateAll(context: Context) {
            val mgr = AppWidgetManager.getInstance(context)
            val store = Store(context)
            ids(context).forEach { render(context, mgr, it, store, null) }
        }

        private fun ids(context: Context) =
            AppWidgetManager.getInstance(context).getAppWidgetIds(ComponentName(context, AcWidgetProvider::class.java))

        private fun render(context: Context, mgr: AppWidgetManager, widgetId: Int, store: Store, status: String?) {
            val views = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
                // Android 12+: launcher picks the layout matching the current size (presets only when tall enough).
                RemoteViews(
                    mapOf(
                        SizeF(100f, 80f) to build(context, widgetId, store, status, showPresets = false),
                        SizeF(100f, PRESET_ROW_MIN_HEIGHT) to build(context, widgetId, store, status, showPresets = true),
                    ),
                )
            } else {
                val h = mgr.getAppWidgetOptions(widgetId).getInt(AppWidgetManager.OPTION_APPWIDGET_MAX_HEIGHT, 0)
                build(context, widgetId, store, status, showPresets = h >= PRESET_ROW_MIN_HEIGHT)
            }
            mgr.updateAppWidget(widgetId, views)
        }

        private fun build(context: Context, widgetId: Int, store: Store, status: String?, showPresets: Boolean): RemoteViews {
            val v = RemoteViews(context.packageName, R.layout.widget_ac)
            val device = store.widgetDevice(widgetId)
            val openApp = PendingIntent.getActivity(
                context, 0, Intent(context, MainActivity::class.java),
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
            )
            v.setOnClickPendingIntent(R.id.w_info, openApp)

            if (device == null) {
                v.setTextViewText(R.id.w_name, "Daikin")
                v.setTextViewText(R.id.w_temp, "--")
                v.setTextViewText(R.id.w_status, "Open the app to add your AC")
                v.setTextViewText(R.id.w_room, "")
                return v
            }

            val c: Control? = store.cachedControl(device.id)
            val s = store.cachedSensors(device.id)
            v.setTextViewText(R.id.w_name, device.name)
            v.setTextViewText(R.id.w_temp, c?.targetTemp?.let { "${Control.fmtTemp(it)}°" } ?: (c?.acMode?.label ?: "--"))
            val state = when {
                c == null -> "No data"
                c.power -> "ON · ${c.acMode.label}"
                else -> "OFF · ${c.acMode.label}"
            }
            val boost = store.boost(device.id)
            val boostNote = boost?.let {
                "${store.afterPresetName} at ${android.text.format.DateFormat.getTimeFormat(context).format(java.util.Date(it.endAt))}"
            }
            v.setTextViewText(R.id.w_status, listOfNotNull(state, boostNote, status).joinToString(" · "))
            v.setTextViewText(
                R.id.w_room,
                listOfNotNull(s?.room?.let { "Room ${it}°" }, s?.humidity?.let { "$it%" }).joinToString(" · "),
            )
            v.setTextViewText(R.id.w_fan, "Fan ${c?.fanRate?.let(Fan::label) ?: "-"}")
            v.setInt(R.id.w_power, "setBackgroundResource", if (c?.power == true) R.drawable.w_btn_on else R.drawable.w_btn)
            v.setInt(R.id.w_temp, "setTextColor", if (c?.power == true) 0xFFFFFFFF.toInt() else 0x99FFFFFF.toInt())

            fun pi(action: String, n: Int) = PendingIntent.getForegroundService(
                context, widgetId * 20 + n,
                Intent(context, WidgetActionService::class.java).setAction(action)
                    .putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, widgetId),
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
            )
            v.setOnClickPendingIntent(R.id.w_power, pi(ACTION_POWER, 1))
            v.setOnClickPendingIntent(R.id.w_minus, pi(ACTION_TEMP_DOWN, 2))
            v.setOnClickPendingIntent(R.id.w_plus, pi(ACTION_TEMP_UP, 3))
            v.setOnClickPendingIntent(R.id.w_fan, pi(ACTION_FAN, 4))
            v.setOnClickPendingIntent(R.id.w_refresh, pi(ACTION_REFRESH, 5))

            val presets = if (showPresets) store.widgetPresets(widgetId) else emptyList()
            val showBoost = showPresets && store.widgetBoost(widgetId)
            v.setViewVisibility(R.id.w_presets, if (presets.isEmpty() && !showBoost) View.GONE else View.VISIBLE)
            v.setViewVisibility(R.id.w_boost, if (showBoost) View.VISIBLE else View.GONE)
            if (showBoost) {
                v.setTextViewText(R.id.w_boost, boost?.let { "Boost ${it.minutes}m" } ?: "Boost")
                v.setInt(R.id.w_boost, "setBackgroundResource", if (boost != null) R.drawable.w_btn_on else R.drawable.w_btn)
                v.setOnClickPendingIntent(R.id.w_boost, pi(ACTION_BOOST, 6))
            }
            PRESET_BUTTONS.forEachIndexed { i, id ->
                val p = presets.getOrNull(i)
                if (p == null) {
                    v.setViewVisibility(id, View.GONE)
                    return@forEachIndexed
                }
                v.setViewVisibility(id, View.VISIBLE)
                v.setTextViewText(id, p.name)
                v.setInt(id, "setBackgroundResource", if (c != null && p.matches(c)) R.drawable.w_btn_on else R.drawable.w_btn)
                v.setOnClickPendingIntent(
                    id,
                    PendingIntent.getForegroundService(
                        context, widgetId * 20 + 10 + i,
                        Intent(context, WidgetActionService::class.java).setAction(ACTION_PRESET)
                            .putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, widgetId)
                            .putExtra(EXTRA_PRESET, p.name),
                        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
                    ),
                )
            }
            return v
        }
    }
}

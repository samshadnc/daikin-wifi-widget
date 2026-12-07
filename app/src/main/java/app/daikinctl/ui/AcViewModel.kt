/*
 * Daikin Control
 * Copyright (c) 2026 Mohamed Samshad. All rights reserved.
 * See LICENSE and USAGE_POLICY.md in the project root.
 */
package app.daikinctl.ui

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import app.daikinctl.data.Control
import app.daikinctl.data.DaikinClient
import app.daikinctl.data.Device
import app.daikinctl.data.Discovered
import app.daikinctl.data.Preset
import app.daikinctl.data.Schedule
import app.daikinctl.data.Sensors
import app.daikinctl.data.Store
import app.daikinctl.data.WeekPower
import app.daikinctl.data.YearPower
import app.daikinctl.widget.AcWidgetProvider
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.util.UUID

data class UiState(
    val devices: List<Device> = emptyList(),
    val device: Device? = null,
    val control: Control? = null,
    val sensors: Sensors? = null,
    val basic: Map<String, String> = emptyMap(),
    val model: Map<String, String> = emptyMap(),
    val week: WeekPower? = null,
    val year: YearPower? = null,
    val holiday: Boolean? = null,
    val scheduleInfo: Map<String, String> = emptyMap(),
    val schedules: Map<Int, Schedule> = emptyMap(),
    val presets: List<Preset> = emptyList(),
    val price: Float = 0.30f,
    val currency: String = "$",
    val loading: Boolean = false,
    val sending: Boolean = false,
    val error: String? = null,
    val message: String? = null,
    val discovered: List<Discovered>? = null,
    val scanning: Boolean = false,
)

class AcViewModel(app: Application) : AndroidViewModel(app) {
    private val store = Store(app)
    private val _state = MutableStateFlow(UiState())
    val state = _state.asStateFlow()
    private var sendJob: Job? = null

    init {
        reloadDevices()
    }

    private fun reloadDevices() {
        val devices = store.devices()
        val dev = devices.firstOrNull { it.id == store.selectedDevice } ?: devices.firstOrNull()
        _state.update {
            it.copy(
                devices = devices, device = dev, presets = store.presets(), price = store.pricePerKwh, currency = store.currency,
                control = dev?.let { d -> store.cachedControl(d.id) },
                sensors = dev?.let { d -> store.cachedSensors(d.id) },
            )
        }
    }

    private val dev get() = _state.value.device

    fun clearMessages() = _state.update { it.copy(error = null, message = null) }

    private fun fail(e: Throwable) = _state.update { it.copy(error = e.message ?: e.javaClass.simpleName) }

    fun select(d: Device) {
        store.selectedDevice = d.id
        _state.update {
            it.copy(device = d, control = store.cachedControl(d.id), sensors = store.cachedSensors(d.id), basic = emptyMap(),
                model = emptyMap(), week = null, year = null, holiday = null, schedules = emptyMap(), scheduleInfo = emptyMap())
        }
        refresh(full = true)
    }

    /** Status (control + sensors). With [full], also device info. */
    fun refresh(full: Boolean = false) {
        val d = dev ?: return
        viewModelScope.launch {
            _state.update { it.copy(loading = true) }
            try {
                val c = DaikinClient.control(d)
                val s = DaikinClient.sensors(d)
                store.cacheControl(d.id, c)
                store.cacheSensors(d.id, s)
                if (sendJob?.isActive != true) _state.update { it.copy(control = c) }
                _state.update { it.copy(sensors = s, error = null) }
                if (full || _state.value.model.isEmpty()) {
                    val b = DaikinClient.basicInfo(d)
                    val m = DaikinClient.modelInfo(d)
                    _state.update { it.copy(basic = b, model = m) }
                }
                AcWidgetProvider.updateDevice(getApplication(), d.id)
            } catch (e: Exception) {
                fail(e)
            } finally {
                _state.update { it.copy(loading = false) }
            }
        }
    }

    /** Latest state the user asked for; a single worker sends only this (runs on the main thread, no locking needed). */
    private var desired: Control? = null

    /**
     * Apply a new control state optimistically. Only one send worker runs at a time and it always sends the
     * latest desired state, so rapid changes never queue up as separate commands.
     */
    fun change(transform: (Control) -> Control) {
        val d = dev ?: return
        val cur = _state.value.control ?: return
        val next = transform(cur)
        if (next == cur) return
        desired = next
        AcWidgetProvider.cancelBoost(getApplication(), d.id) // a change in the app overrides a widget boost
        _state.update { it.copy(control = next, sending = true) }
        store.cacheControl(d.id, next)
        AcWidgetProvider.updateDevice(getApplication(), d.id)
        if (sendJob?.isActive == true) return
        sendJob = viewModelScope.launch {
            val t0 = android.os.SystemClock.elapsedRealtime()
            var sent: Control? = null
            try {
                while (true) {
                    delay(500)
                    val want = desired
                    if (want != null && want != sent) {
                        DaikinClient.setControl(d, want)
                        sent = want
                        android.util.Log.i("AcApp", "command sent: ${android.os.SystemClock.elapsedRealtime() - t0} ms after tap")
                        continue
                    }
                    val c = DaikinClient.control(d)
                    if (desired != sent) continue // changed while reading back
                    desired = null
                    store.cacheControl(d.id, c)
                    _state.update { it.copy(control = c, error = null) }
                    AcWidgetProvider.updateDevice(getApplication(), d.id)
                    android.util.Log.i("AcApp", "confirmed: ${android.os.SystemClock.elapsedRealtime() - t0} ms after tap")
                    break
                }
            } catch (e: Exception) {
                desired = null
                fail(e)
            } finally {
                _state.update { it.copy(sending = false) }
            }
        }
    }

    // ---------------------------------------------------------------- energy
    fun loadEnergy() {
        val d = dev ?: return
        viewModelScope.launch {
            try {
                val w = DaikinClient.weekPower(d)
                val y = DaikinClient.yearPower(d)
                _state.update { it.copy(week = w, year = y) }
            } catch (e: Exception) {
                fail(e)
            }
        }
    }

    fun setPrice(price: Float, currency: String) {
        store.pricePerKwh = price
        store.currency = currency
        _state.update { it.copy(price = price, currency = currency) }
    }

    // ---------------------------------------------------------------- schedules
    fun loadSchedules() {
        val d = dev ?: return
        viewModelScope.launch {
            try {
                val info = DaikinClient.scheduleInfo(d)
                val hol = DaikinClient.holiday(d)
                val n = info["scdl_num"]?.toIntOrNull() ?: 3
                val sch = (1..n).associateWith { DaikinClient.schedule(d, it) }
                _state.update { it.copy(scheduleInfo = info, holiday = hol, schedules = sch) }
            } catch (e: Exception) {
                fail(e)
            }
        }
    }

    fun setHoliday(on: Boolean) {
        val d = dev ?: return
        viewModelScope.launch {
            try {
                DaikinClient.setHoliday(d, on)
                _state.update { it.copy(holiday = DaikinClient.holiday(d)) }
            } catch (e: Exception) {
                fail(e)
            }
        }
    }

    /** Writes a schedule, then reads it back to confirm the adapter stored exactly what was sent. */
    fun saveSchedule(s: Schedule) {
        val d = dev ?: return
        viewModelScope.launch {
            _state.update { it.copy(sending = true) }
            try {
                DaikinClient.setSchedule(d, s)
                delay(800)
                val back = DaikinClient.schedule(d, s.target)
                val ok = back.toQuery() == s.toQuery()
                _state.update {
                    it.copy(
                        schedules = it.schedules + (s.target to back),
                        message = if (ok) "Schedule ${s.target} saved" else null,
                        error = if (ok) null else "Adapter stored a different schedule than sent — please check it",
                    )
                }
            } catch (e: Exception) {
                fail(e)
            } finally {
                _state.update { it.copy(sending = false) }
            }
        }
    }

    // ---------------------------------------------------------------- presets
    fun applyPreset(p: Preset) = change { p.applyTo(it) }

    fun savePreset(name: String) {
        val c = _state.value.control ?: return
        val list = _state.value.presets.filterNot { it.name == name } + Preset(name, c.mode, c.stemp, c.fanRate, c.fanDir)
        store.savePresets(list)
        _state.update { it.copy(presets = list) }
        AcWidgetProvider.updateAll(getApplication())
    }

    fun deletePreset(p: Preset) {
        val list = _state.value.presets - p
        store.savePresets(list)
        _state.update { it.copy(presets = list) }
        AcWidgetProvider.updateAll(getApplication())
    }

    // ---------------------------------------------------------------- devices
    fun scan() {
        viewModelScope.launch {
            _state.update { it.copy(scanning = true) }
            val found = runCatching { DaikinClient.discover() }.getOrDefault(emptyList())
            _state.update { it.copy(discovered = found, scanning = false) }
        }
    }

    fun addDevice(name: String, host: String, key: String, onDone: () -> Unit) {
        viewModelScope.launch {
            _state.update { it.copy(sending = true, error = null) }
            try {
                val uuid = UUID.randomUUID().toString().replace("-", "")
                DaikinClient.register(host.trim(), uuid, key)
                val probe = Device("tmp", name, host.trim(), uuid, key.trim())
                val info = DaikinClient.basicInfo(probe)
                val id = info["mac"] ?: host.trim()
                val d = probe.copy(id = id, name = name.ifBlank { DaikinClient.decodeName(info["name"]).ifBlank { "AC" } })
                store.saveDevice(d)
                store.selectedDevice = d.id
                reloadDevices()
                select(d)
                onDone()
            } catch (e: Exception) {
                fail(e)
            } finally {
                _state.update { it.copy(sending = false) }
            }
        }
    }

    fun renameDevice(name: String) {
        val d = dev ?: return
        val n = d.copy(name = name)
        store.saveDevice(n)
        reloadDevices()
        AcWidgetProvider.updateAll(getApplication())
    }

    fun removeDevice() {
        val d = dev ?: return
        store.removeDevice(d.id)
        store.selectedDevice = null
        reloadDevices()
        _state.value.device?.let(::select)
        AcWidgetProvider.updateAll(getApplication())
    }
}

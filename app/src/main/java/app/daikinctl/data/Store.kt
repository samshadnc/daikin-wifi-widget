/*
 * Daikin Control
 * Copyright (c) 2026 Mohamed Samshad. All rights reserved.
 * See LICENSE and USAGE_POLICY.md in the project root.
 */
package app.daikinctl.data

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject

/** Small SharedPreferences-backed store: devices, presets, widget→device mapping and cached AC state. */
class Store(context: Context) {
    private val p = context.applicationContext.getSharedPreferences("daikin", Context.MODE_PRIVATE)

    // ---- devices
    fun devices(): List<Device> = arr("devices").map {
        Device(it.getString("id"), it.getString("name"), it.getString("host"), it.getString("uuid"), it.optString("key"))
    }

    fun saveDevice(d: Device) {
        val list = devices().filterNot { it.id == d.id } + d
        put("devices", list.map {
            JSONObject().put("id", it.id).put("name", it.name).put("host", it.host).put("uuid", it.uuid).put("key", it.key)
        })
    }

    fun removeDevice(id: String) {
        put("devices", arr("devices").filterNot { it.getString("id") == id })
        p.edit().remove("ctrl_$id").remove("sens_$id").apply()
    }

    fun device(id: String?) = devices().firstOrNull { it.id == id }

    var selectedDevice: String?
        get() = p.getString("selected", null)
        set(v) = p.edit().putString("selected", v).apply()

    // ---- widgets
    fun widgetDevice(widgetId: Int): Device? =
        device(p.getString("widget_$widgetId", null)) ?: devices().firstOrNull()

    fun setWidgetDevice(widgetId: Int, deviceId: String) = p.edit().putString("widget_$widgetId", deviceId).apply()
    fun removeWidget(widgetId: Int) =
        p.edit().remove("widget_$widgetId").remove("wpresets_$widgetId").remove("wboost_$widgetId").apply()

    /** Whether a widget shows the Boost button (in its preset row). */
    fun widgetBoost(widgetId: Int) = p.getBoolean("wboost_$widgetId", true)
    fun setWidgetBoost(widgetId: Int, on: Boolean) = p.edit().putBoolean("wboost_$widgetId", on).apply()

    /** Presets shown on a widget (max [WIDGET_PRESETS]); defaults to the first ones. Deleted presets drop out. */
    fun widgetPresets(widgetId: Int): List<Preset> {
        val all = presets()
        val raw = p.getString("wpresets_$widgetId", null) ?: return all.take(WIDGET_PRESETS)
        val names = runCatching { JSONArray(raw) }.getOrDefault(JSONArray()).let { a -> (0 until a.length()).map(a::getString) }
        return names.mapNotNull { n -> all.firstOrNull { it.name == n } }.take(WIDGET_PRESETS)
    }

    fun setWidgetPresets(widgetId: Int, names: List<String>) =
        p.edit().putString("wpresets_$widgetId", JSONArray(names.take(WIDGET_PRESETS)).toString()).apply()

    // ---- cached state (lets the widget render instantly and build commands without a round-trip)
    fun cachedControl(id: String) = p.getString("ctrl_$id", null)?.let { runCatching { Control.deserialize(it) }.getOrNull() }
    fun cacheControl(id: String, c: Control) = p.edit().putString("ctrl_$id", c.serialize()).apply()
    fun cachedSensors(id: String) = p.getString("sens_$id", null)?.let { runCatching { Sensors.deserialize(it) }.getOrNull() }
    fun cacheSensors(id: String, s: Sensors) = p.edit().putString("sens_$id", s.serialize()).apply()

    // ---- presets
    fun presets(): List<Preset> {
        if (!p.contains("presets")) return DEFAULT_PRESETS
        return arr("presets").map {
            Preset(it.getString("name"), it.getInt("mode"), it.getString("temp"), it.getString("fan"), it.getString("dir"))
        }
    }

    fun savePresets(list: List<Preset>) = put("presets", list.map {
        JSONObject().put("name", it.name).put("mode", it.mode).put("temp", it.temp).put("fan", it.fan).put("dir", it.dir)
    })

    // ---- boost: run one preset for a while, then switch to another
    /** A running boost on an AC: [minutes] long, ending at [endAt] (epoch ms). */
    data class Boost(val minutes: Int, val endAt: Long) {
        val active get() = endAt > System.currentTimeMillis()
    }

    /** The running boost, if any. */
    fun boost(deviceId: String): Boost? = boostRecord(deviceId)?.takeIf { it.active }

    /** The stored boost even if its time is up (the end alarm uses this). */
    fun boostRecord(deviceId: String): Boost? {
        val parts = p.getString("boost_$deviceId", null)?.split(':') ?: return null
        val m = parts.getOrNull(0)?.toIntOrNull() ?: return null
        val e = parts.getOrNull(1)?.toLongOrNull() ?: return null
        return Boost(m, e)
    }

    fun setBoost(deviceId: String, b: Boost?) =
        p.edit().apply { if (b == null) remove("boost_$deviceId") else putString("boost_$deviceId", "${b.minutes}:${b.endAt}") }.apply()

    var boostPresetName: String
        get() = p.getString("boost_preset", null) ?: "Quick cool"
        set(v) = p.edit().putString("boost_preset", v).apply()

    var afterPresetName: String
        get() = p.getString("after_preset", null) ?: "Sleep"
        set(v) = p.edit().putString("after_preset", v).apply()

    /** The preset a boost runs, and the one it switches to afterwards (built-in values if the preset was deleted). */
    fun boostPreset() = presets().firstOrNull { it.name == boostPresetName } ?: Preset("Quick cool", 3, "22.0", "7", "0")
    fun afterPreset() = presets().firstOrNull { it.name == afterPresetName } ?: Preset("Sleep", 3, "25.0", "B", "0")

    // ---- energy price per kWh (for cost estimates)
    var pricePerKwh: Float
        get() = p.getFloat("price", 0.30f)
        set(v) = p.edit().putFloat("price", v).apply()

    var currency: String
        get() = p.getString("currency", "$") ?: "$"
        set(v) = p.edit().putString("currency", v).apply()

    // ---- helpers
    private fun arr(key: String): List<JSONObject> {
        val a = runCatching { JSONArray(p.getString(key, "[]")) }.getOrDefault(JSONArray())
        return (0 until a.length()).map { a.getJSONObject(it) }
    }

    private fun put(key: String, items: List<JSONObject>) =
        p.edit().putString(key, JSONArray().apply { items.forEach { put(it) } }.toString()).apply()

    companion object {
        const val WIDGET_PRESETS = 3

        val DEFAULT_PRESETS = listOf(
            Preset("Sleep", 3, "26.0", "B", "0"),
            Preset("Quick cool", 3, "22.0", "7", "1"),
            Preset("Comfort", 3, "25.0", "A", "0"),
            Preset("Dry", 2, "M", "A", "0"),
        )
    }
}

/*
 * Daikin Control
 * Copyright (c) 2026 Mohamed Samshad. All rights reserved.
 * See LICENSE and USAGE_POLICY.md in the project root.
 */
package app.daikinctl.data

import java.util.Locale

data class Device(val id: String, val name: String, val host: String, val uuid: String, val key: String)

enum class AcMode(val code: Int, val label: String, val minT: Double, val maxT: Double) {
    AUTO(1, "Auto", 18.0, 30.0),
    COOL(3, "Cool", 18.0, 32.0),
    HEAT(4, "Heat", 10.0, 30.0),
    DRY(2, "Dry", 0.0, 0.0),
    FAN(6, "Fan", 0.0, 0.0);

    val hasTemp get() = this == AUTO || this == COOL || this == HEAT

    companion object {
        fun of(code: Int) = when (code) {
            0, 1, 7 -> AUTO
            2 -> DRY
            3 -> COOL
            4 -> HEAT
            6 -> FAN
            else -> AUTO
        }
    }
}

/** f_rate values: A = auto, B = indoor unit quiet, 3..7 = level 1..5. */
object Fan {
    val ALL = listOf("A", "B", "3", "4", "5", "6", "7")
    fun label(code: String) = when (code) {
        "A" -> "Auto"
        "B" -> "Quiet"
        else -> code.toIntOrNull()?.let { "${it - 2}" } ?: code
    }
    fun next(code: String) = ALL[(ALL.indexOf(code) + 1).mod(ALL.size)]
}

/** f_dir values. */
object Swing {
    val ALL = listOf("0", "1", "2", "3")
    fun label(code: String) = when (code) {
        "0" -> "Off"
        "1" -> "Up/Down"
        "2" -> "Left/Right"
        "3" -> "3D"
        else -> code
    }
}

data class Control(
    val power: Boolean,
    val mode: Int,
    val stemp: String,
    val shum: String,
    val fanRate: String,
    val fanDir: String,
    /** Per-mode memory reported by the unit (dt1..dt7, dh1..dh7, dfr1..dfr7, dfd1..dfd7). */
    val memory: Map<String, String> = emptyMap(),
) {
    val acMode get() = AcMode.of(mode)
    val targetTemp get() = stemp.toDoubleOrNull()

    fun withTemp(t: Double): Control {
        val m = acMode
        if (!m.hasTemp) return this
        val v = t.coerceIn(m.minT, m.maxT)
        return copy(stemp = fmtTemp(v), memory = memory + ("dt$mode" to fmtTemp(v)))
    }

    fun stepTemp(delta: Double) = targetTemp?.let { withTemp(it + delta) } ?: this

    /** Switching mode restores the temperature / fan / swing the unit remembers for that mode. */
    fun withMode(m: AcMode): Control {
        val c = m.code
        val t = memory["dt$c"]?.takeIf { it.isNotBlank() } ?: if (m.hasTemp) "25.0" else "--"
        val h = memory["dh$c"]?.takeIf { it.isNotBlank() } ?: if (m == AcMode.DRY) "AUTO" else "--"
        return copy(
            mode = c,
            stemp = if (m == AcMode.FAN) "--" else t,
            shum = if (m == AcMode.FAN) "--" else h,
            fanRate = memory["dfr$c"] ?: fanRate,
            fanDir = memory["dfd$c"] ?: fanDir,
        )
    }

    fun serialize(): String =
        (mapOf("pow" to if (power) "1" else "0", "mode" to "$mode", "stemp" to stemp, "shum" to shum,
            "f_rate" to fanRate, "f_dir" to fanDir) + memory).entries.joinToString(",") { "${it.key}=${it.value}" }

    companion object {
        fun fmtTemp(v: Double) = String.format(Locale.US, "%.1f", v)

        fun from(m: Map<String, String>) = Control(
            power = m["pow"] == "1",
            mode = m["mode"]?.toIntOrNull() ?: 0,
            stemp = m["stemp"] ?: "--",
            shum = m["shum"] ?: "--",
            fanRate = m["f_rate"] ?: "A",
            fanDir = m["f_dir"] ?: "0",
            memory = m.filterKeys { k ->
                listOf("dt", "dh", "dfr", "dfd").any { p -> k.startsWith(p) && k.drop(p.length).toIntOrNull() != null }
            },
        )

        fun deserialize(s: String) = from(DaikinClient.parse(s))
    }
}

data class Sensors(val room: Double?, val humidity: Int?, val outdoor: Double?, val compressorHz: Int?, val err: String) {
    fun serialize() = "htemp=${room ?: "-"},hhum=${humidity ?: "-"},otemp=${outdoor ?: "-"},cmpfreq=${compressorHz ?: "-"},err=$err"

    companion object {
        fun from(m: Map<String, String>) = Sensors(
            m["htemp"]?.toDoubleOrNull(), m["hhum"]?.toIntOrNull(), m["otemp"]?.toDoubleOrNull(),
            m["cmpfreq"]?.toIntOrNull(), m["err"] ?: "0",
        )
        fun deserialize(s: String) = from(DaikinClient.parse(s))
    }
}

/** Daily energy in kWh for the last 7 days, oldest first (last entry = today). */
data class WeekPower(val todayRuntimeMin: Int, val dailyKwh: List<Double>) {
    companion object {
        fun from(m: Map<String, String>) = WeekPower(
            m["today_runtime"]?.toIntOrNull() ?: 0,
            m["datas"].orEmpty().split('/').mapNotNull { it.toDoubleOrNull()?.div(1000.0) },
        )
    }
}

/** Monthly energy in kWh (Jan first). */
data class YearPower(val thisYear: List<Double>, val previousYear: List<Double>) {
    companion object {
        private fun list(s: String?) = s.orEmpty().split('/').mapNotNull { it.toDoubleOrNull() }
        fun from(m: Map<String, String>) = YearPower(list(m["this_year"]), list(m["previous_year"]))
    }
}

/**
 * One schedule entry, 18 chars: en(1) pow(1) mode(1) temp(4) time(4) fan(1) dir(1) humi(3) spmode(2).
 * '-' means "leave unchanged". time = minutes after midnight.
 */
data class ScheduleEvent(
    val enabled: Boolean,
    val power: Boolean,
    val minutes: Int,
    val mode: String = "-",
    val temp: String = "----",
    val fan: String = "-",
    val dir: String = "-",
    val humi: String = "---",
    val spmode: String = "--",
) {
    fun encode() = (if (enabled) "1" else "0") + (if (power) "1" else "0") + mode.take(1).padEnd(1, '-') +
        temp.take(4).padStart(4, '-') + String.format(Locale.US, "%04d", minutes) +
        fan.take(1).padEnd(1, '-') + dir.take(1).padEnd(1, '-') + humi.take(3).padEnd(3, '-') +
        spmode.take(2).padEnd(2, '-')

    val timeLabel get() = String.format(Locale.US, "%02d:%02d", minutes / 60, minutes % 60)

    fun describe(): String = buildString {
        append(if (power) "Turn ON" else "Turn OFF")
        if (power) {
            if (mode != "-") append(" · ").append(mode.toIntOrNull()?.let { AcMode.of(it).label } ?: mode)
            temp.trim('-').takeIf { it.isNotEmpty() }?.let { append(" · ${it.toDoubleOrNull() ?: it}°C") }
            if (fan != "-") append(" · fan ").append(Fan.label(fan))
        }
    }

    companion object {
        fun decode(s: String): ScheduleEvent? {
            if (s.length < 11) return null
            val p = s.padEnd(18, '-')
            return ScheduleEvent(
                enabled = p[0] == '1', power = p[1] == '1', mode = p.substring(2, 3), temp = p.substring(3, 7),
                minutes = p.substring(7, 11).toIntOrNull() ?: return null,
                fan = p.substring(11, 12), dir = p.substring(12, 13), humi = p.substring(13, 16), spmode = p.substring(16, 18),
            )
        }

        fun tempField(t: Double) = Control.fmtTemp(t).padStart(4, '0')
    }
}

data class Schedule(val target: Int, val enabled: Boolean, val days: Map<String, List<ScheduleEvent>>) {
    fun toQuery(): String = buildString {
        append("format=v1&target=$target&en_scdltimer=${if (enabled) 1 else 0}")
        for (d in DAYS) {
            val evs = days[d].orEmpty().sortedBy { it.minutes }.take(MAX_PER_DAY)
            append("&${d}c=${evs.size}")
            evs.forEachIndexed { i, e -> append("&$d${i + 1}=${e.encode()}") }
        }
    }

    companion object {
        val DAYS = listOf("mo", "tu", "we", "th", "fr", "sa", "su")
        val DAY_LABEL = mapOf("mo" to "Mon", "tu" to "Tue", "we" to "Wed", "th" to "Thu", "fr" to "Fri", "sa" to "Sat", "su" to "Sun")
        const val MAX_PER_DAY = 6

        fun from(m: Map<String, String>) = Schedule(
            target = m["target"]?.toIntOrNull() ?: 1,
            enabled = m["en_scdltimer"] == "1",
            days = DAYS.associateWith { d ->
                val n = m["${d}c"]?.toIntOrNull() ?: 0
                (1..n).mapNotNull { i -> m["$d$i"]?.let(ScheduleEvent::decode) }
            },
        )
    }
}

data class Preset(val name: String, val mode: Int, val temp: String, val fan: String, val dir: String) {
    fun applyTo(c: Control): Control {
        var n = c.withMode(AcMode.of(mode)).copy(power = true, fanRate = fan, fanDir = dir)
        temp.toDoubleOrNull()?.let { n = n.withTemp(it) }
        return n
    }

    /** True when the AC is currently running with this preset's settings. */
    fun matches(c: Control): Boolean =
        c.power && c.acMode == AcMode.of(mode) && c.fanRate == fan && c.fanDir == dir &&
            (temp.toDoubleOrNull()?.let { it == c.targetTemp } ?: true)

    fun describe() = buildString {
        append(AcMode.of(mode).label)
        temp.toDoubleOrNull()?.let { append(" ${it}°") }
        append(" · ${Fan.label(fan)}")
    }
}

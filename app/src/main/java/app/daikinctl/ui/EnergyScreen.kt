/*
 * Daikin Control
 * Copyright (c) 2026 Mohamed Samshad. All rights reserved.
 * See LICENSE and USAGE_POLICY.md in the project root.
 */
package app.daikinctl.ui

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Card
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import java.time.LocalDate
import java.time.format.TextStyle
import java.util.Locale

@Composable
fun EnergyScreen(s: UiState, vm: AcViewModel) {
    LaunchedEffect(s.device?.id) { vm.loadEnergy() }
    val w = s.week
    val y = s.year
    fun cost(kwh: Double) = "${s.currency}${String.format(Locale.US, "%.2f", kwh * s.price)}"
    fun kwh(v: Double) = String.format(Locale.US, if (v < 10) "%.1f" else "%.0f", v)

    Column(Modifier.verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(16.dp)) {
        if (w == null || y == null) {
            Text("Loading energy data…")
            return@Column
        }
        val today = w.dailyKwh.lastOrNull() ?: 0.0
        val weekTotal = w.dailyKwh.sum()
        val monthNow = LocalDate.now().monthValue
        val thisMonth = y.thisYear.getOrNull(monthNow - 1) ?: 0.0
        val yearTotal = y.thisYear.sum()

        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Stat("Today", "${kwh(today)} kWh", "${w.todayRuntimeMin / 60}h ${w.todayRuntimeMin % 60}m · ${cost(today)}", Modifier.weight(1f))
            Stat("Last 7 days", "${kwh(weekTotal)} kWh", cost(weekTotal), Modifier.weight(1f))
        }
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Stat("This month", "${kwh(thisMonth)} kWh", cost(thisMonth), Modifier.weight(1f))
            Stat("This year", "${kwh(yearTotal)} kWh", cost(yearTotal), Modifier.weight(1f))
        }

        val start = LocalDate.now().minusDays((w.dailyKwh.size - 1).toLong())
        ChartCard(
            "Daily energy (kWh)",
            w.dailyKwh,
            w.dailyKwh.indices.map { i ->
                val d = start.plusDays(i.toLong())
                if (i == w.dailyKwh.lastIndex) "Today" else d.dayOfWeek.getDisplayName(TextStyle.SHORT, Locale.getDefault())
            },
            ::kwh,
        )
        ChartCard(
            "Monthly energy ${LocalDate.now().year} (kWh)",
            y.thisYear,
            y.thisYear.indices.map { java.time.Month.of(it + 1).getDisplayName(TextStyle.NARROW, Locale.getDefault()) },
            ::kwh,
        )
        if (y.previousYear.any { it > 0 }) {
            ChartCard(
                "Monthly energy ${LocalDate.now().year - 1} (kWh)",
                y.previousYear,
                y.previousYear.indices.map { java.time.Month.of(it + 1).getDisplayName(TextStyle.NARROW, Locale.getDefault()) },
                ::kwh,
            )
        }
        Text(
            "Cost uses ${s.currency}${s.price}/kWh — change it under Settings. Figures are measured by the indoor unit.",
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.height(16.dp))
    }
}

@Composable
private fun Stat(title: String, value: String, sub: String, modifier: Modifier) {
    Card(modifier) {
        Column(Modifier.padding(14.dp)) {
            Text(title, style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Text(value, style = MaterialTheme.typography.titleLarge, fontWeight = FontWeight.SemiBold)
            Text(sub, style = MaterialTheme.typography.bodySmall)
        }
    }
}

@Composable
private fun ChartCard(title: String, values: List<Double>, labels: List<String>, fmt: (Double) -> String) {
    val bar = MaterialTheme.colorScheme.primary
    val last = MaterialTheme.colorScheme.tertiary
    val track = MaterialTheme.colorScheme.surfaceVariant
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp)) {
            Text(title, style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
            Spacer(Modifier.height(8.dp))
            val max = (values.maxOrNull() ?: 0.0).coerceAtLeast(0.001)
            // value labels
            Row(Modifier.fillMaxWidth()) {
                values.forEach {
                    Text(
                        if (it > 0) fmt(it) else "", Modifier.weight(1f), textAlign = TextAlign.Center,
                        style = MaterialTheme.typography.labelSmall,
                    )
                }
            }
            Canvas(Modifier.fillMaxWidth().height(120.dp)) {
                val n = values.size.coerceAtLeast(1)
                val slot = size.width / n
                val bw = slot * 0.6f
                values.forEachIndexed { i, v ->
                    val x = i * slot + (slot - bw) / 2
                    drawRoundRect(track, Offset(x, 0f), Size(bw, size.height), CornerRadius(6f))
                    val h = (v / max).toFloat() * size.height
                    drawRoundRect(
                        if (i == values.lastIndex) last else bar,
                        Offset(x, size.height - h), Size(bw, h), CornerRadius(6f),
                    )
                }
            }
            Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
                labels.forEach {
                    Text(it, Modifier.weight(1f), textAlign = TextAlign.Center, style = MaterialTheme.typography.labelSmall,
                        color = Color.Unspecified)
                }
            }
        }
    }
}

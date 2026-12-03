/*
 * Daikin Control
 * Copyright (c) 2026 Mohamed Samshad. All rights reserved.
 * See LICENSE and USAGE_POLICY.md in the project root.
 */
@file:OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)

package app.daikinctl.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TimeInput
import androidx.compose.material3.rememberTimePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableDoubleStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import app.daikinctl.R
import app.daikinctl.data.AcMode
import app.daikinctl.data.Control
import app.daikinctl.data.Fan
import app.daikinctl.data.Schedule
import app.daikinctl.data.ScheduleEvent

@Composable
fun ScheduleScreen(s: UiState, vm: AcViewModel) {
    LaunchedEffect(s.device?.id) { vm.loadSchedules() }
    val active = s.scheduleInfo["active_no"]?.toIntOrNull() ?: 1
    var target by remember { mutableIntStateOf(0) }
    if (target == 0 && s.schedules.isNotEmpty()) target = active
    val original = s.schedules[target]
    var draft by remember(original) { mutableStateOf(original) }
    var adding by remember { mutableStateOf(false) }

    Column(Modifier.verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Card(Modifier.fillMaxWidth()) {
            Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("Holiday mode", fontWeight = FontWeight.Bold)
                    Text("Pauses all schedules", style = MaterialTheme.typography.bodySmall)
                }
                Switch(s.holiday == true, { vm.setHoliday(it) }, enabled = s.holiday != null)
            }
        }

        if (s.schedules.isEmpty()) {
            Text("Loading schedules…")
            return@Column
        }

        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            s.schedules.keys.sorted().forEach { n ->
                val name = s.scheduleInfo["scdl${n}_name"].orEmpty().ifBlank { "Schedule $n" }
                FilterChip(target == n, { target = n }, label = { Text(if (n == active) "$name ★" else name) })
            }
        }
        Text(
            "★ = schedule set the unit is currently using. Times run on the adapter's own clock.",
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
        )

        val d = draft ?: return@Column
        Card(Modifier.fillMaxWidth()) {
            Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("Schedule enabled", Modifier.weight(1f), fontWeight = FontWeight.Bold)
                Switch(d.enabled, { draft = d.copy(enabled = it) })
            }
        }

        Schedule.DAYS.forEach { day ->
            val evs = d.days[day].orEmpty().sortedBy { it.minutes }
            Card(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(horizontal = 16.dp, vertical = 8.dp)) {
                    Text(Schedule.DAY_LABEL[day]!!, fontWeight = FontWeight.Bold)
                    if (evs.isEmpty()) Text("No events", style = MaterialTheme.typography.bodySmall)
                    evs.forEach { e ->
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(e.timeLabel, style = MaterialTheme.typography.titleMedium, modifier = Modifier.width(64.dp))
                            Text(e.describe(), Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium)
                            Switch(e.enabled, { on ->
                                draft = d.copy(days = d.days + (day to evs.map { if (it == e) it.copy(enabled = on) else it }))
                            })
                            IconButton({ draft = d.copy(days = d.days + (day to (evs - e))) }) {
                                Icon(Icons.Default.Delete, "Delete")
                            }
                        }
                    }
                }
            }
        }

        OutlinedButton(onClick = { adding = true }, modifier = Modifier.fillMaxWidth()) {
            Icon(Icons.Default.Add, null)
            Spacer(Modifier.width(8.dp))
            Text("Add event")
        }
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(onClick = { vm.saveSchedule(d) }, enabled = d != original && !s.sending) { Text("Save to AC") }
            TextButton(onClick = { draft = original }, enabled = d != original) { Text("Discard changes") }
        }
        Text(
            "Saving writes the schedule to the adapter and reads it back to confirm. Schedule editing is experimental — " +
                "check the result once in the official app.",
            style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
        )
        Spacer(Modifier.height(16.dp))
    }

    val d = draft
    if (adding && d != null) {
        EventDialog(
            onDismiss = { adding = false },
            onAdd = { days, ev ->
                var nd: Schedule = d
                days.forEach { day ->
                    val list = nd.days[day].orEmpty()
                    if (list.size < Schedule.MAX_PER_DAY) nd = nd.copy(days = nd.days + (day to (list + ev)))
                }
                draft = nd
                adding = false
            },
        )
    }
}

@Composable
private fun EventDialog(onDismiss: () -> Unit, onAdd: (Set<String>, ScheduleEvent) -> Unit) {
    val time = rememberTimePickerState(22, 0, is24Hour = true)
    var days by remember { mutableStateOf(Schedule.DAYS.toSet()) }
    var power by remember { mutableStateOf(true) }
    var mode by remember { mutableStateOf<AcMode?>(AcMode.COOL) }
    var temp by remember { mutableDoubleStateOf(25.0) }
    var setTemp by remember { mutableStateOf(true) }
    var fan by remember { mutableStateOf<String?>(null) }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Add schedule event") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                TimeInput(time)
                Text("Days", style = MaterialTheme.typography.titleSmall)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    Schedule.DAYS.forEach { day ->
                        FilterChip(day in days, { days = if (day in days) days - day else days + day },
                            label = { Text(Schedule.DAY_LABEL[day]!!.take(2)) })
                    }
                }
                Text("Action", style = MaterialTheme.typography.titleSmall)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(power, { power = true }, label = { Text("Turn ON") })
                    FilterChip(!power, { power = false }, label = { Text("Turn OFF") })
                }
                if (power) {
                    HorizontalDivider()
                    Text("Mode", style = MaterialTheme.typography.titleSmall)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        FilterChip(mode == null, { mode = null }, label = { Text("Keep") })
                        AcMode.entries.forEach { m -> FilterChip(mode == m, { mode = m }, label = { Text(m.label) }) }
                    }
                    if (mode?.hasTemp != false) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Switch(setTemp, { setTemp = it })
                            Spacer(Modifier.width(8.dp))
                            Text(if (setTemp) "Temperature" else "Keep temperature")
                        }
                        if (setTemp) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                FilledTonalIconButton({ temp = (temp - 0.5).coerceAtLeast(10.0) }) {
                                    Icon(painterResource(R.drawable.ic_minus), "Down", Modifier.size(18.dp))
                                }
                                Text("${Control.fmtTemp(temp)}°C", Modifier.padding(horizontal = 16.dp), style = MaterialTheme.typography.titleLarge)
                                FilledTonalIconButton({ temp = (temp + 0.5).coerceAtMost(32.0) }) {
                                    Icon(painterResource(R.drawable.ic_plus), "Up", Modifier.size(18.dp))
                                }
                            }
                        }
                    }
                    Text("Fan", style = MaterialTheme.typography.titleSmall)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                        FilterChip(fan == null, { fan = null }, label = { Text("Keep") })
                        Fan.ALL.forEach { f -> FilterChip(fan == f, { fan = f }, label = { Text(Fan.label(f)) }) }
                    }
                }
            }
        },
        confirmButton = {
            TextButton(enabled = days.isNotEmpty(), onClick = {
                val ev = ScheduleEvent(
                    enabled = true, power = power, minutes = time.hour * 60 + time.minute,
                    mode = if (power) mode?.code?.toString() ?: "-" else "-",
                    temp = if (power && setTemp && mode?.hasTemp != false) ScheduleEvent.tempField(temp) else "----",
                    fan = if (power) fan ?: "-" else "-",
                )
                onAdd(days, ev)
            }) { Text("Add") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancel") } },
    )
}

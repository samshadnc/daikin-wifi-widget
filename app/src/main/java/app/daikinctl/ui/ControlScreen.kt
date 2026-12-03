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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.AssistChip
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledIconButton
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButtonDefaults
import androidx.compose.material3.InputChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import app.daikinctl.R
import app.daikinctl.data.AcMode
import app.daikinctl.data.Control
import app.daikinctl.data.Fan
import app.daikinctl.data.Swing
import kotlin.math.roundToInt

@Composable
fun ControlScreen(s: UiState, vm: AcViewModel) {
    val c = s.control
    if (c == null) {
        Column(Modifier.padding(24.dp)) { Text(if (s.loading) "Connecting…" else "No data yet — tap refresh.") }
        return
    }
    Column(
        Modifier.verticalScroll(rememberScrollState()).padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp),
    ) {
        BatteryBanner()
        UpdateBanner()
        StatusCard(s, c, vm)
        Section("Mode") {
            AcMode.entries.forEach { m ->
                FilterChip(c.acMode == m, { vm.change { it.withMode(m) } }, label = { Text(m.label) })
            }
        }
        Section("Fan speed") {
            Fan.ALL.forEach { f ->
                FilterChip(c.fanRate == f, { vm.change { it.copy(fanRate = f) } }, label = { Text(Fan.label(f)) })
            }
        }
        if (s.model["en_fdir"] != "0") {
            val sup = s.model["s_fdir"]?.toIntOrNull() ?: 3
            Section("Swing") {
                Swing.ALL.filter { sup >= 3 || it == "0" || it == "1" }.forEach { d ->
                    FilterChip(c.fanDir == d, { vm.change { it.copy(fanDir = d) } }, label = { Text(Swing.label(d)) })
                }
            }
        }
        PresetSection(s, vm)
        Spacer(Modifier.height(16.dp))
    }
}

@Composable
private fun StatusCard(s: UiState, c: Control, vm: AcViewModel) {
    val on = c.power
    Card(
        Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(
            containerColor = if (on) MaterialTheme.colorScheme.primaryContainer else MaterialTheme.colorScheme.surfaceVariant,
        ),
    ) {
        Column(Modifier.padding(20.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(if (on) "ON · ${c.acMode.label}" else "OFF", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                    Text("Fan ${Fan.label(c.fanRate)} · Swing ${Swing.label(c.fanDir)}", style = MaterialTheme.typography.bodyMedium)
                }
                FilledIconButton(
                    onClick = { vm.change { it.copy(power = !it.power) } },
                    modifier = Modifier.size(64.dp),
                    colors = if (on) IconButtonDefaults.filledIconButtonColors()
                    else IconButtonDefaults.filledIconButtonColors(containerColor = MaterialTheme.colorScheme.outline),
                ) { Icon(painterResource(R.drawable.ic_power), "Power", Modifier.size(32.dp)) }
            }

            if (c.acMode.hasTemp) {
                val t = c.targetTemp ?: 25.0
                Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.Center, modifier = Modifier.fillMaxWidth()) {
                    FilledTonalIconButton({ vm.change { it.stepTemp(-0.5) } }, Modifier.size(56.dp)) {
                        Icon(painterResource(R.drawable.ic_minus), "Down")
                    }
                    Text(
                        "${Control.fmtTemp(t)}°", fontSize = 56.sp, fontWeight = FontWeight.Light,
                        modifier = Modifier.padding(horizontal = 24.dp),
                    )
                    FilledTonalIconButton({ vm.change { it.stepTemp(+0.5) } }, Modifier.size(56.dp)) {
                        Icon(painterResource(R.drawable.ic_plus), "Up")
                    }
                }
                var drag by remember(t) { mutableFloatStateOf(t.toFloat()) }
                val m = c.acMode
                Slider(
                    value = drag,
                    onValueChange = { drag = (it * 2).roundToInt() / 2f },
                    onValueChangeFinished = { vm.change { it.withTemp(drag.toDouble()) } },
                    valueRange = m.minT.toFloat()..m.maxT.toFloat(),
                    steps = ((m.maxT - m.minT) * 2).toInt() - 1,
                )
            } else {
                Text(
                    if (c.acMode == AcMode.DRY) "Dry mode — temperature is controlled automatically" else "Fan only — no temperature setting",
                    style = MaterialTheme.typography.bodyMedium,
                )
            }

            val sn = s.sensors
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
                Reading("Room", sn?.room?.let { "$it°" })
                Reading("Humidity", sn?.humidity?.let { "$it%" })
                Reading("Outdoor", sn?.outdoor?.let { "$it°" })
                Reading("Compressor", sn?.compressorHz?.let { if (it == 0) "idle" else "$it Hz" })
            }
            if (sn != null && sn.err != "0") Text("Unit error code: ${sn.err}", color = MaterialTheme.colorScheme.error)
        }
    }
}

@Composable
private fun Reading(label: String, value: String?) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Text(value ?: "–", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
        Text(label, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

@Composable
fun Section(title: String, content: @Composable () -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text(title, style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) { content() }
    }
}

@Composable
private fun PresetSection(s: UiState, vm: AcViewModel) {
    var saving by remember { mutableStateOf(false) }
    var editing by remember { mutableStateOf(false) }
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text("Presets", style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.primary, modifier = Modifier.weight(1f))
            TextButton(onClick = { editing = !editing }) { Text(if (editing) "Done" else "Edit") }
        }
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            s.presets.forEach { p ->
                if (editing) {
                    InputChip(
                        selected = false, onClick = { vm.deletePreset(p) }, label = { Text(p.name) },
                        trailingIcon = { Icon(Icons.Default.Close, "Delete", Modifier.size(16.dp)) },
                    )
                } else {
                    AssistChip(onClick = { vm.applyPreset(p) }, label = { Text("${p.name}  ·  ${p.describe()}") })
                }
            }
            AssistChip(onClick = { saving = true }, label = { Text("Save current") }, leadingIcon = { Icon(Icons.Default.Add, null) })
        }
    }
    if (saving) {
        var name by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { saving = false },
            title = { Text("Save current settings as preset") },
            text = { OutlinedTextField(name, { name = it }, label = { Text("Preset name") }, singleLine = true) },
            confirmButton = {
                TextButton(enabled = name.isNotBlank(), onClick = { vm.savePreset(name.trim()); saving = false }) { Text("Save") }
            },
            dismissButton = { TextButton(onClick = { saving = false }) { Text("Cancel") } },
        )
    }
}

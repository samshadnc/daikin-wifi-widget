/*
 * Daikin Control
 * Copyright (c) 2026 Mohamed Samshad. All rights reserved.
 * See LICENSE and USAGE_POLICY.md in the project root.
 */
package app.daikinctl.widget

import android.appwidget.AppWidgetManager
import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawingPadding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import app.daikinctl.data.Store
import app.daikinctl.ui.DaikinTheme

/**
 * Widget settings: which AC it controls and which presets (max 3) appear on it.
 * Opened when adding the widget (optional) or via long-press → widget settings.
 */
class WidgetConfigActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        val widgetId = intent?.extras?.getInt(AppWidgetManager.EXTRA_APPWIDGET_ID, AppWidgetManager.INVALID_APPWIDGET_ID)
            ?: AppWidgetManager.INVALID_APPWIDGET_ID
        val result = Intent().putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, widgetId)
        setResult(RESULT_CANCELED, result)
        if (widgetId == AppWidgetManager.INVALID_APPWIDGET_ID) return finish()

        val store = Store(this)
        val devices = store.devices()
        val presets = store.presets()

        setContent {
            DaikinTheme {
                var device by remember { mutableStateOf(store.widgetDevice(widgetId)?.id) }
                var chosen by remember { mutableStateOf(store.widgetPresets(widgetId).map { it.name }) }
                var boostOn by remember { mutableStateOf(store.widgetBoost(widgetId)) }
                var boostWith by remember { mutableStateOf(store.boostPresetName) }
                var boostAfter by remember { mutableStateOf(store.afterPresetName) }

                Surface(Modifier.fillMaxSize()) {
                    Column(Modifier.safeDrawingPadding().verticalScroll(rememberScrollState()).padding(vertical = 16.dp)) {
                        Text("Widget settings", style = MaterialTheme.typography.headlineSmall, modifier = Modifier.padding(16.dp))

                        Text("Air conditioner", style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.padding(horizontal = 16.dp))
                        if (devices.isEmpty()) {
                            Text("No AC added yet. Open Daikin Control first.", modifier = Modifier.padding(16.dp))
                        }
                        devices.forEach { d ->
                            ListItem(
                                headlineContent = { Text(d.name) },
                                supportingContent = { Text(d.host) },
                                leadingContent = { RadioButton(device == d.id, onClick = { device = d.id }) },
                                modifier = Modifier.clickable { device = d.id },
                            )
                        }

                        Text(
                            "Presets on widget (up to ${Store.WIDGET_PRESETS}, in this order)",
                            style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 16.dp),
                        )
                        Text(
                            "The preset row appears when the widget is at least 3 rows tall — resize it on the home screen.",
                            style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(horizontal = 16.dp),
                        )
                        if (presets.isEmpty()) {
                            Text("No presets yet. Create them on the app's Control tab.", modifier = Modifier.padding(16.dp))
                        }
                        presets.forEach { p ->
                            val idx = chosen.indexOf(p.name)
                            val full = chosen.size >= Store.WIDGET_PRESETS
                            fun toggle() {
                                chosen = if (idx >= 0) chosen - p.name else if (!full) chosen + p.name else chosen
                            }
                            ListItem(
                                headlineContent = { Text(if (idx >= 0) "${idx + 1}.  ${p.name}" else p.name) },
                                supportingContent = { Text(p.describe()) },
                                leadingContent = { Checkbox(idx >= 0, onCheckedChange = { toggle() }, enabled = idx >= 0 || !full) },
                                modifier = Modifier.clickable { toggle() },
                            )
                        }

                        Text(
                            "Boost button",
                            style = MaterialTheme.typography.titleMedium, color = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 16.dp),
                        )
                        Text(
                            "Tap Boost to run a preset for 10 minutes; tap again for 20 or 30. When the time is up it " +
                                "switches to the second preset. A 4th tap switches now; any other button cancels the timer.",
                            style = MaterialTheme.typography.bodySmall, modifier = Modifier.padding(horizontal = 16.dp),
                        )
                        ListItem(
                            headlineContent = { Text("Show Boost button") },
                            leadingContent = { Checkbox(boostOn, onCheckedChange = { boostOn = it }) },
                            modifier = Modifier.clickable { boostOn = !boostOn },
                        )
                        if (boostOn && presets.isNotEmpty()) {
                            Text("Boost with", style = MaterialTheme.typography.labelLarge, modifier = Modifier.padding(horizontal = 16.dp))
                            presets.forEach { p ->
                                ListItem(
                                    headlineContent = { Text(p.name) },
                                    supportingContent = { Text(p.describe()) },
                                    leadingContent = { RadioButton(boostWith == p.name, onClick = { boostWith = p.name }) },
                                    modifier = Modifier.clickable { boostWith = p.name },
                                )
                            }
                            Text("Then switch to", style = MaterialTheme.typography.labelLarge,
                                modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 8.dp))
                            presets.forEach { p ->
                                ListItem(
                                    headlineContent = { Text(p.name) },
                                    supportingContent = { Text(p.describe()) },
                                    leadingContent = { RadioButton(boostAfter == p.name, onClick = { boostAfter = p.name }) },
                                    modifier = Modifier.clickable { boostAfter = p.name },
                                )
                            }
                        }

                        Button(
                            onClick = {
                                device?.let { store.setWidgetDevice(widgetId, it) }
                                store.setWidgetPresets(widgetId, chosen)
                                store.setWidgetBoost(widgetId, boostOn)
                                store.boostPresetName = boostWith
                                store.afterPresetName = boostAfter
                                AcWidgetProvider.updateAll(this@WidgetConfigActivity)
                                // Activity is in the foreground here, so it may start the service directly.
                                startForegroundService(
                                    Intent(this@WidgetConfigActivity, WidgetActionService::class.java)
                                        .setAction(AcWidgetProvider.ACTION_REFRESH)
                                        .putExtra(AppWidgetManager.EXTRA_APPWIDGET_ID, widgetId),
                                )
                                setResult(RESULT_OK, result)
                                finish()
                            },
                            enabled = device != null,
                            modifier = Modifier.fillMaxWidth().padding(16.dp),
                        ) { Text("Save") }
                    }
                }
            }
        }
    }
}

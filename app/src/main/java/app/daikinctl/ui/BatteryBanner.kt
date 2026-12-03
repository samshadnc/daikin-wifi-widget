/*
 * Daikin Control
 * Copyright (c) 2026 Mohamed Samshad. All rights reserved.
 * See LICENSE and USAGE_POLICY.md in the project root.
 */
package app.daikinctl.ui

import android.annotation.SuppressLint
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.PowerManager
import android.provider.Settings
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect

/** True when the app's battery usage is "Unrestricted" (exempt from battery optimisation). */
fun isBatteryUnrestricted(ctx: Context): Boolean =
    ctx.getSystemService(PowerManager::class.java).isIgnoringBatteryOptimizations(ctx.packageName)

/** Asks Android to set battery usage to Unrestricted; falls back to the app's settings page. */
@SuppressLint("BatteryLife") // personal sideloaded app: the widget needs background network access
fun requestBatteryUnrestricted(ctx: Context) {
    val pkg = Uri.parse("package:${ctx.packageName}")
    val ask = Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, pkg)
    val details = Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, pkg)
    runCatching { ctx.startActivity(ask) }.onFailure { runCatching { ctx.startActivity(details) } }
}

/** Shown on the Control screen until battery usage is Unrestricted, which the widget needs to reach the AC. */
@Composable
fun BatteryBanner() {
    val ctx = LocalContext.current
    var unrestricted by remember { mutableStateOf(isBatteryUnrestricted(ctx)) }
    LifecycleResumeEffect(Unit) {
        unrestricted = isBatteryUnrestricted(ctx) // re-check when returning from Settings
        onPauseOrDispose { }
    }
    if (unrestricted) return

    Card(
        Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.tertiaryContainer),
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text("Let the widget work in the background", fontWeight = FontWeight.Bold)
            Text(
                "Your phone blocks the internet for apps in the background, so the home-screen widget can't reach " +
                    "the AC. Set this app's battery usage to Unrestricted.",
                style = MaterialTheme.typography.bodyMedium,
            )
            Text(
                "Or manually: Settings → Apps → Daikin Control → Battery → Unrestricted",
                style = MaterialTheme.typography.bodySmall,
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(onClick = { requestBatteryUnrestricted(ctx) }) { Text("Allow") }
                TextButton(onClick = {
                    runCatching {
                        ctx.startActivity(
                            Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:${ctx.packageName}")),
                        )
                    }
                }) { Text("Open app settings") }
            }
        }
    }
}

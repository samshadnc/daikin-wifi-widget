/*
 * Daikin Control
 * Copyright (c) 2026 Mohamed Samshad. All rights reserved.
 * See LICENSE and USAGE_POLICY.md in the project root.
 */
package app.daikinctl.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Card
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp

object About {
    const val DEVELOPER = "Mohamed Samshad"
    const val EMAIL = "samshadnc@pm.me"
    const val WEBSITE = "samshadnc.com"
    const val REPO = "https://github.com/samshadnc/daikin-wifi-widget"
    const val RELEASES = "$REPO/releases/latest"

    val POLICY: List<Pair<String, String>> = listOf(
        "Purpose" to
            "Daikin Control is a personal project, made solely for personal use and educational purposes: " +
            "learning how a home appliance can be controlled over a local network. It is not a commercial product.",
        "Not affiliated with Daikin" to
            "This app is independent and is not made, endorsed, sponsored or supported by Daikin Industries, Ltd. " +
            "\"Daikin\" is a trademark of its owner and is used here only to describe the hardware this app works with. " +
            "Using this app may not be supported by the manufacturer of your air conditioner.",
        "Use at your own risk" to
            "The app is provided \"as is\", without warranty of any kind. You use it entirely at your own risk. " +
            "The developer is not liable for any damage, loss, injury, energy cost or other consequence arising from " +
            "its use, including effects on your air conditioner, its Wi-Fi adapter or its warranty.",
        "Lawful and responsible use only" to
            "Use the app only with air conditioners that you own or are authorised to control. " +
            "You must not use it, or any part of it, to access, control or interfere with equipment or networks " +
            "belonging to others, or for any unlawful, harmful or malicious purpose.",
        "No commercial use without permission" to
            "You may not sell, license, rent, redistribute for payment, include in a paid product or service, " +
            "or otherwise make money from this app, its source code or any part of it, without the developer's " +
            "prior written permission.",
        "No responsibility for misuse" to
            "The developer has no control over how others use, modify or redistribute this app, and accepts no " +
            "responsibility or liability for any misuse of it, or for any version altered by someone else. " +
            "Anyone who uses the app is solely responsible for how they use it.",
        "Acceptance" to
            "By installing or using the app, you agree to these terms. For questions or permission requests, " +
            "contact the developer at $EMAIL.",
    )
}

/** About card for the Settings tab: developer details, version and the usage policy. */
@Composable
fun AboutCard() {
    val ctx = LocalContext.current
    val uri = LocalUriHandler.current
    var showPolicy by remember { mutableStateOf(false) }
    var showLicenses by remember { mutableStateOf(false) }
    val version = remember {
        runCatching { ctx.packageManager.getPackageInfo(ctx.packageName, 0).versionName }.getOrNull() ?: "-"
    }
    val link = MaterialTheme.colorScheme.primary

    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text("About", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
            InfoRow("App", "Daikin Control $version")
            InfoRow("Developer", About.DEVELOPER)
            Row(Modifier.fillMaxWidth()) {
                Text("Email", Modifier.weight(1f), color = MaterialTheme.colorScheme.onSurfaceVariant)
                TextButton(onClick = { runCatching { uri.openUri("mailto:${About.EMAIL}") } }, contentPadding = androidx.compose.foundation.layout.PaddingValues(0.dp)) {
                    Text(About.EMAIL, color = link, textDecoration = TextDecoration.Underline)
                }
            }
            Row(Modifier.fillMaxWidth()) {
                Text("Website", Modifier.weight(1f), color = MaterialTheme.colorScheme.onSurfaceVariant)
                TextButton(onClick = { runCatching { uri.openUri("https://${About.WEBSITE}") } }, contentPadding = androidx.compose.foundation.layout.PaddingValues(0.dp)) {
                    Text(About.WEBSITE, color = link, textDecoration = TextDecoration.Underline)
                }
            }
            Row(Modifier.fillMaxWidth()) {
                Text("Source code", Modifier.weight(1f), color = MaterialTheme.colorScheme.onSurfaceVariant)
                TextButton(onClick = { runCatching { uri.openUri(About.REPO) } }, contentPadding = androidx.compose.foundation.layout.PaddingValues(0.dp)) {
                    Text("GitHub", color = link, textDecoration = TextDecoration.Underline)
                }
            }
            Text(
                "For personal and educational use only. Not affiliated with Daikin.",
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = { app.daikinctl.data.Updater.check(ctx, manual = true) }) { Text("Check for updates") }
                OutlinedButton(onClick = { showPolicy = true }) { Text("Usage policy") }
            }
            UpdateSettings()
            UpdateBanner()
            TextButton(onClick = { showLicenses = true }, contentPadding = androidx.compose.foundation.layout.PaddingValues(0.dp)) {
                Text("Open-source licenses")
            }
        }
    }

    if (showLicenses) LicensesDialog { showLicenses = false }

    if (showPolicy) {
        AlertDialog(
            onDismissRequest = { showPolicy = false },
            title = { Text("Usage policy") },
            text = {
                Column(
                    Modifier.heightIn(max = 480.dp).verticalScroll(rememberScrollState()),
                    verticalArrangement = Arrangement.spacedBy(12.dp),
                ) {
                    About.POLICY.forEach { (heading, body) ->
                        Column {
                            Text(heading, fontWeight = FontWeight.Bold)
                            Text(body, style = MaterialTheme.typography.bodyMedium)
                        }
                    }
                    Text(
                        "© ${java.time.Year.now()} ${About.DEVELOPER} · ${About.WEBSITE}",
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            },
            confirmButton = { TextButton(onClick = { showPolicy = false }) { Text("Close") } },
        )
    }
}

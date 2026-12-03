/*
 * Daikin Control
 * Copyright (c) 2026 Mohamed Samshad. All rights reserved.
 * See LICENSE and USAGE_POLICY.md in the project root.
 */
package app.daikinctl.ui

import android.os.Build
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.LifecycleResumeEffect
import app.daikinctl.data.Updater
import app.daikinctl.data.Updater.State

/** Card on the Control screen while an update is available, downloading or waiting for the user. */
@Composable
fun UpdateBanner() {
    val ctx = LocalContext.current
    val uri = LocalUriHandler.current
    val st by Updater.state.collectAsState()

    // Coming back from "Install unknown apps": continue the install if it was allowed.
    LifecycleResumeEffect(st) {
        val s = st
        if (s is State.NeedsPermission &&
            (Build.VERSION.SDK_INT < Build.VERSION_CODES.O || ctx.packageManager.canRequestPackageInstalls())
        ) {
            Updater.install(ctx, s.release, s.apk)
        }
        onPauseOrDispose { }
    }

    val release = when (val s = st) {
        is State.Available -> s.release
        is State.Downloading -> s.release
        is State.NeedsPermission -> s.release
        is State.Installing -> s.release
        is State.Failed -> s.release ?: return
        else -> return
    }

    Card(
        Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer),
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text("Version ${release.version} is available", fontWeight = FontWeight.Bold)
            when (val s = st) {
                is State.Available -> {
                    highlights(release.notes).forEach {
                        Text("•  $it", style = MaterialTheme.typography.bodyMedium)
                    }
                    val size = if (release.size > 0) " Download: %.1f MB.".format(release.size / 1_048_576.0) else ""
                    Text(
                        "You have ${Updater.currentVersion(ctx)}.$size Updating keeps your air conditioners, presets and widgets.",
                        style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(onClick = { Updater.update(ctx, release) }) { Text("Update") }
                        TextButton(onClick = { runCatching { uri.openUri(release.page) } }) { Text("What's new") }
                        TextButton(onClick = { Updater.dismiss() }) { Text("Later") }
                    }
                }
                is State.Downloading -> {
                    Text("Downloading… ${(s.progress * 100).toInt()}%", style = MaterialTheme.typography.bodyMedium)
                    LinearProgressIndicator(progress = { s.progress }, modifier = Modifier.fillMaxWidth())
                }
                is State.NeedsPermission -> {
                    Text(
                        "Android needs your OK once: allow Daikin Control to install updates, then come back here.",
                        style = MaterialTheme.typography.bodyMedium,
                    )
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(onClick = { Updater.openInstallPermission(ctx) }) { Text("Allow") }
                        TextButton(onClick = { Updater.dismiss() }) { Text("Later") }
                    }
                }
                is State.Installing -> {
                    Text("Tap Update on Android's prompt to finish.", style = MaterialTheme.typography.bodyMedium)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(onClick = { Updater.install(ctx, s.release, s.apk) }) { Text("Install") }
                        TextButton(onClick = { Updater.dismiss() }) { Text("Later") }
                    }
                }
                is State.Failed -> {
                    Text(s.message, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.error)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(onClick = { Updater.update(ctx, release) }) { Text("Try again") }
                        TextButton(onClick = { Updater.dismiss() }) { Text("Later") }
                    }
                }
                else -> Unit
            }
        }
    }
}

/** Update controls for the About card: check now, and the monthly check switch. */
@Composable
fun UpdateSettings() {
    val ctx = LocalContext.current
    val st by Updater.state.collectAsState()
    var auto by remember { mutableStateOf(Updater.autoCheckEnabled(ctx)) }

    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text("Check for updates monthly")
            Text(
                "Asks GitHub when you open the app, at most once a month. Nothing about you or your AC is sent.",
                style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant,
            )
        }
        Switch(checked = auto, onCheckedChange = { auto = it; Updater.setAutoCheck(ctx, it) })
    }
    val status = when (val s = st) {
        State.Checking -> "Checking…"
        State.UpToDate -> "You have the latest version."
        is State.Failed -> if (s.release == null) s.message else null
        else -> Updater.lastChecked(ctx).takeIf { it > 0 }?.let { // an available update shows as UpdateBanner
            "Last checked " + java.text.DateFormat.getDateInstance(java.text.DateFormat.MEDIUM).format(java.util.Date(it))
        }
    }
    status?.let { Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary) }
}

/** Up to three short bullet points from a release's notes (Markdown "- " lines, formatting removed). */
internal fun highlights(notes: String): List<String> =
    notes.lineSequence()
        .map { it.trim() }
        .filter { it.startsWith("- ") || it.startsWith("* ") }
        .map { line ->
            line.drop(2)
                .replace(Regex("""\[([^\]]+)]\([^)]*\)"""), "$1") // [text](link) -> text
                .replace("**", "").replace("`", "").replace("*", "").trim()
        }
        .filter { it.isNotEmpty() }
        .map { if (it.length > 110) it.take(107).trimEnd() + "…" else it }
        .take(3)
        .toList()

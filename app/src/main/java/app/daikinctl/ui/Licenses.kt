/*
 * Daikin Control
 * Copyright (c) 2026 Mohamed Samshad. All rights reserved.
 * See LICENSE and USAGE_POLICY.md in the project root.
 */
package app.daikinctl.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** Third-party components bundled in the app. All are under the Apache License 2.0 (no NOTICE files). */
object OpenSourceLicenses {
    data class Component(val name: String, val copyright: String, val url: String)

    val COMPONENTS = listOf(
        Component(
            "AndroidX: Activity, Annotation, Arch Core, Autofill, Collection, Concurrent, Core, CustomView, Emoji2, " +
                "Graphics, Interpolator, Lifecycle, ProfileInstaller, SavedState, Startup, Tracing, VersionedParcelable",
            "Copyright The Android Open Source Project", "https://developer.android.com/jetpack/androidx",
        ),
        Component(
            "Jetpack Compose: Runtime, UI, Foundation, Animation, Material, Material 3",
            "Copyright The Android Open Source Project", "https://developer.android.com/jetpack/compose",
        ),
        Component("Kotlin Standard Library", "Copyright JetBrains s.r.o. and Kotlin Programming Language contributors", "https://kotlinlang.org"),
        Component("kotlinx.coroutines", "Copyright JetBrains s.r.o. and Kotlin Programming Language contributors", "https://github.com/Kotlin/kotlinx.coroutines"),
        Component("JetBrains Java Annotations", "Copyright JetBrains s.r.o.", "https://github.com/JetBrains/java-annotations"),
        Component("Guava ListenableFuture", "Copyright The Guava Authors", "https://github.com/google/guava"),
    )
}

@Composable
fun LicensesDialog(onDismiss: () -> Unit) {
    val ctx = LocalContext.current
    val apache = remember {
        runCatching { ctx.assets.open("licenses/APACHE-2.0.txt").bufferedReader().use { it.readText() } }
            .getOrDefault("See https://www.apache.org/licenses/LICENSE-2.0")
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Open-source licenses") },
        text = {
            Column(Modifier.heightIn(max = 520.dp).verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    "This app includes the following open-source software, each licensed under the Apache License, " +
                        "Version 2.0. The app's own code is not open source (see Usage policy).",
                    style = MaterialTheme.typography.bodySmall,
                )
                OpenSourceLicenses.COMPONENTS.forEach { c ->
                    Column {
                        Text(c.name, fontWeight = FontWeight.Bold, style = MaterialTheme.typography.bodyMedium)
                        Text(c.copyright, style = MaterialTheme.typography.bodySmall)
                        Text(c.url, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary)
                    }
                }
                HorizontalDivider()
                Text(apache, fontFamily = FontFamily.Monospace, fontSize = 9.sp, lineHeight = 11.sp)
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Close") } },
    )
}

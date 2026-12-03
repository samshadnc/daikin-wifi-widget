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
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.ArrowDropDown
import androidx.compose.material.icons.filled.DateRange
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.ListItem
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import app.daikinctl.R
import app.daikinctl.data.DaikinClient
import kotlinx.coroutines.delay

@Composable
fun App(vm: AcViewModel = viewModel()) {
    val s by vm.state.collectAsStateWithLifecycle()
    var adding by rememberSaveable { mutableStateOf(false) }
    var tab by rememberSaveable { mutableIntStateOf(0) }
    val snackbar = remember { SnackbarHostState() }
    val owner = LocalLifecycleOwner.current
    val ctx = androidx.compose.ui.platform.LocalContext.current

    // Look for a new version on GitHub, at most once a month (if enabled in Settings → About).
    LaunchedEffect(Unit) { app.daikinctl.data.Updater.checkIfDue(ctx) }

    LaunchedEffect(s.error, s.message) {
        (s.error ?: s.message)?.let {
            vm.clearMessages()
            snackbar.showSnackbar(it)
        }
    }
    // Poll status every 30 s while the app is in the foreground.
    LaunchedEffect(s.device?.id) {
        if (s.device == null) return@LaunchedEffect
        owner.lifecycle.repeatOnLifecycle(Lifecycle.State.RESUMED) {
            vm.refresh(full = true)
            while (true) {
                delay(30_000)
                vm.refresh()
            }
        }
    }

    if (s.devices.isEmpty() || adding) {
        AddDeviceScreen(vm, s, onDone = { adding = false }, onCancel = if (s.devices.isNotEmpty()) ({ adding = false }) else null)
        return
    }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { DeviceSelector(s, vm) },
                actions = {
                    if (s.loading || s.sending) CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
                    IconButton(onClick = { vm.refresh(full = true) }) {
                        Icon(painterResource(R.drawable.ic_refresh), "Refresh")
                    }
                },
            )
        },
        bottomBar = {
            NavigationBar {
                NavigationBarItem(tab == 0, { tab = 0 }, { Icon(Icons.Default.Home, null) }, label = { Text("Control") })
                NavigationBarItem(tab == 1, { tab = 1 }, { Icon(Icons.Default.Info, null) }, label = { Text("Energy") })
                NavigationBarItem(tab == 2, { tab = 2 }, { Icon(Icons.Default.DateRange, null) }, label = { Text("Schedule") })
                NavigationBarItem(tab == 3, { tab = 3 }, { Icon(Icons.Default.Settings, null) }, label = { Text("Settings") })
            }
        },
        snackbarHost = { SnackbarHost(snackbar) },
    ) { pad ->
        Column(Modifier.padding(pad).fillMaxSize()) {
            when (tab) {
                0 -> ControlScreen(s, vm)
                1 -> EnergyScreen(s, vm)
                2 -> ScheduleScreen(s, vm)
                else -> SettingsScreen(s, vm, onAdd = { adding = true })
            }
        }
    }
}

@Composable
private fun DeviceSelector(s: UiState, vm: AcViewModel) {
    var open by remember { mutableStateOf(false) }
    Row(verticalAlignment = Alignment.CenterVertically) {
        TextButton(onClick = { open = true }) {
            Text(s.device?.name ?: "Daikin", style = MaterialTheme.typography.titleLarge)
            if (s.devices.size > 1) Icon(Icons.Default.ArrowDropDown, null)
        }
        DropdownMenu(open, { open = false }) {
            s.devices.forEach { d ->
                DropdownMenuItem(text = { Text("${d.name}  (${d.host})") }, onClick = { open = false; vm.select(d) })
            }
        }
    }
}

// ------------------------------------------------------------------------ add device

@Composable
fun AddDeviceScreen(vm: AcViewModel, s: UiState, onDone: () -> Unit, onCancel: (() -> Unit)?) {
    var name by rememberSaveable { mutableStateOf("") }
    var host by rememberSaveable { mutableStateOf("") }
    var key by rememberSaveable { mutableStateOf("") }
    LaunchedEffect(Unit) { vm.scan() }

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text("Add air conditioner") },
                navigationIcon = { if (onCancel != null) TextButton(onClick = onCancel) { Text("Cancel") } },
            )
        },
    ) { pad ->
        Column(
            Modifier.padding(pad).padding(16.dp).verticalScroll(rememberScrollState()),
            verticalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text("Units found on this Wi-Fi", style = MaterialTheme.typography.titleMedium)
            if (s.scanning) LinearProgressIndicator(Modifier.fillMaxWidth())
            val known = s.devices.map { it.id }.toSet()
            s.discovered?.forEach { d ->
                Card(onClick = { host = d.host; name = d.name }, Modifier.fillMaxWidth()) {
                    ListItem(
                        headlineContent = { Text(d.name.ifBlank { "Daikin AC" }) },
                        supportingContent = { Text("${d.host} · ${d.mac}" + if (d.mac in known) " · already added" else "") },
                    )
                }
            }
            if (s.discovered?.isEmpty() == true && !s.scanning) {
                Text("No units answered. Make sure the phone is on the same Wi-Fi, or enter the IP manually.")
            }
            OutlinedButton(onClick = { vm.scan() }, enabled = !s.scanning) { Text("Scan again") }

            HorizontalDivider()
            OutlinedTextField(name, { name = it }, label = { Text("Name") }, singleLine = true, modifier = Modifier.fillMaxWidth())
            OutlinedTextField(host, { host = it.trim() }, label = { Text("IP address") }, singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Uri), modifier = Modifier.fillMaxWidth())
            OutlinedTextField(key, { key = it.trim() }, label = { Text("KEY (13 digits, on the adapter sticker)") }, singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number), modifier = Modifier.fillMaxWidth())
            Text(
                "The KEY is printed on the Wi-Fi adapter (BRP072C) next to SSID and MAC. It is used once to register this phone.",
                style = MaterialTheme.typography.bodySmall,
            )
            s.error?.let { Text(it, color = MaterialTheme.colorScheme.error) }
            Button(
                onClick = { vm.addDevice(name, host, key, onDone) },
                enabled = host.isNotBlank() && key.isNotBlank() && !s.sending,
                modifier = Modifier.fillMaxWidth(),
            ) {
                if (s.sending) CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp) else Icon(Icons.Default.Add, null)
                Spacer(Modifier.size(8.dp))
                Text("Register & add")
            }
        }
    }
}

// ------------------------------------------------------------------------ settings

@Composable
fun SettingsScreen(s: UiState, vm: AcViewModel, onAdd: () -> Unit) {
    var rename by remember { mutableStateOf(false) }
    var confirmRemove by remember { mutableStateOf(false) }
    var price by remember(s.price) { mutableStateOf(s.price.toString()) }
    var currency by remember(s.currency) { mutableStateOf(s.currency) }
    val b = s.basic
    val m = s.model

    Column(Modifier.verticalScroll(rememberScrollState()).padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Card(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text("This unit", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                InfoRow("Name in app", s.device?.name ?: "-")
                InfoRow("Name on adapter", DaikinClient.decodeName(b["name"]).ifBlank { "-" })
                InfoRow("IP address", s.device?.host ?: "-")
                InfoRow("MAC", b["mac"] ?: "-")
                InfoRow("Firmware", b["ver"]?.replace('_', '.') ?: "-")
                InfoRow("Adapter mode", b["adp_mode"] ?: "-")
                InfoRow("Model code", m["model"] ?: "-")
                InfoRow("Swing support", when (m["s_fdir"]) { "1" -> "Up/Down"; "3" -> "Up/Down + Left/Right"; null -> "-"; else -> m["s_fdir"]!! })
                InfoRow("Status", if (b["err"] == "0" || b["err"] == null) "OK" else "Error ${b["err"]}")
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedButton(onClick = { rename = true }) { Text("Rename") }
                    OutlinedButton(onClick = { confirmRemove = true }) { Text("Remove") }
                }
            }
        }

        Card(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Electricity price", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(currency, { currency = it.take(3) }, label = { Text("Currency") }, singleLine = true, modifier = Modifier.weight(1f))
                    OutlinedTextField(price, { price = it }, label = { Text("Per kWh") }, singleLine = true,
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal), modifier = Modifier.weight(2f))
                }
                Button(onClick = { price.toFloatOrNull()?.let { vm.setPrice(it, currency) } }) { Text("Save") }
            }
        }

        Button(onClick = onAdd, modifier = Modifier.fillMaxWidth()) {
            Icon(Icons.Default.Add, null)
            Spacer(Modifier.size(8.dp))
            Text("Add another AC")
        }

        Card(Modifier.fillMaxWidth()) {
            Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text("Control from outside home", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                Text(
                    "This app talks to the AC directly on your home Wi-Fi (no Daikin cloud). To use it away from home, " +
                        "set up a VPN into your home network (e.g. Tailscale with a subnet router or WireGuard on the router). " +
                        "The same IP addresses then work from anywhere.",
                    style = MaterialTheme.typography.bodyMedium,
                )
            }
        }
        AboutCard()
        Spacer(Modifier.height(24.dp))
    }

    if (rename) {
        var n by remember { mutableStateOf(s.device?.name.orEmpty()) }
        AlertDialog(
            onDismissRequest = { rename = false },
            title = { Text("Rename") },
            text = { OutlinedTextField(n, { n = it }, singleLine = true) },
            confirmButton = { TextButton(onClick = { vm.renameDevice(n); rename = false }) { Text("Save") } },
            dismissButton = { TextButton(onClick = { rename = false }) { Text("Cancel") } },
        )
    }
    if (confirmRemove) {
        AlertDialog(
            onDismissRequest = { confirmRemove = false },
            title = { Text("Remove ${s.device?.name}?") },
            text = { Text("The AC is only removed from this app. You can add it again with its KEY.") },
            confirmButton = { TextButton(onClick = { vm.removeDevice(); confirmRemove = false }) { Text("Remove") } },
            dismissButton = { TextButton(onClick = { confirmRemove = false }) { Text("Cancel") } },
        )
    }
}

@Composable
fun InfoRow(label: String, value: String) {
    Row(Modifier.fillMaxWidth()) {
        Text(label, Modifier.weight(1f), color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(value, fontWeight = FontWeight.Medium)
    }
}

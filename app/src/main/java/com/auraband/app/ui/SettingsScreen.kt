package com.auraband.app.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.auraband.app.AppPermission
import com.auraband.app.AppPermissions
import com.auraband.app.AuraApp
import com.auraband.app.alert.Messages
import com.auraband.app.ble.BandStatus
import com.auraband.app.ble.ConnectionState
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import androidx.compose.ui.platform.LocalContext

/** Wearer name, live-update options, permissions and background status, band pairing, test tools. */
@Composable
fun SettingsScreen(
    app: AuraApp,
    permissionTick: Int,
    onRequestPermission: (AppPermission) -> Unit,
    modifier: Modifier = Modifier,
) {
    val settings = app.settings
    val ble = app.bleManager
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val contacts by settings.contacts.collectAsState(initial = emptyList())
    val savedBand by ble.savedBand.collectAsState()
    val connection by ble.connection.collectAsState()

    // ---- name ----
    var nameField by remember { mutableStateOf("") }
    var nameSaved by remember { mutableStateOf(false) }
    // ---- live updates ----
    var interval by remember { mutableFloatStateOf(2f) }
    var duration by remember { mutableFloatStateOf(20f) }
    LaunchedEffect(Unit) {
        nameField = settings.wearerName.first()
        interval = settings.liveUpdateIntervalMin.first().toFloat()
        duration = settings.liveUpdateDurationMin.first().toFloat()
    }

    // ---- test SMS ----
    var sending by remember { mutableStateOf(false) }
    var results by remember { mutableStateOf<List<String>>(emptyList()) }
    var devOpen by remember { mutableStateOf(false) }
    var confirmForget by remember { mutableStateOf(false) }

    val smsGranted = remember(permissionTick) { app.smsSender.hasPermission() }
    val missing = remember(permissionTick) { AppPermissions.missing(context) }

    fun sendTest() {
        scope.launch {
            sending = true
            results = listOf("Getting location...")
            val loc = app.locationHelper.getBestLocation()
            val text = Messages.test(settings.wearerName.first(), loc, System.currentTimeMillis())
            val lines = mutableListOf<String>()
            for (c in contacts) {
                val r = app.smsSender.send(c.phone, text)
                lines += if (r.success) "OK: sent to ${c.name} (${c.phone})" else "FAILED: ${c.name} (${c.phone}) - ${r.error}"
                results = lines.toList()
                if (loc != null) { // the Maps link is a separate SMS, like in a real alert
                    val link = app.smsSender.send(c.phone, Messages.mapLinkSms(loc))
                    lines += if (link.success) "OK: map link sent to ${c.name}" else "FAILED: map link to ${c.name} - ${link.error}"
                    results = lines.toList()
                }
            }
            sending = false
        }
    }

    ScreenColumn(title = "Settings", modifier = modifier) {

        // ---------------- name ----------------
        SectionCard(title = "Your name") {
            Text("Used in the alert SMS, e.g. \"Keerat may need help\".", style = MaterialTheme.typography.bodySmall)
            OutlinedTextField(
                value = nameField,
                onValueChange = { nameField = it; nameSaved = false },
                label = { Text("Name") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth(),
            )
            OutlinedButton(onClick = { scope.launch { settings.setWearerName(nameField); nameSaved = true } }) {
                Text(if (nameSaved) "Saved" else "Save name")
            }
        }

        // ---------------- live updates ----------------
        SectionCard(title = "Live location updates") {
            Text(
                "After the alert, your contacts get your new position every few minutes. " +
                    "A message is sent only if you moved more than 25 m, or every 3rd time anyway.",
                style = MaterialTheme.typography.bodySmall,
            )
            Text("Every ${interval.toInt()} min", style = MaterialTheme.typography.titleSmall)
            Slider(
                value = interval,
                onValueChange = { interval = it },
                onValueChangeFinished = { scope.launch { settings.setLiveUpdateIntervalMin(interval.toInt()) } },
                valueRange = 1f..10f,
                steps = 8,
            )
            Text("For ${duration.toInt()} min", style = MaterialTheme.typography.titleSmall)
            Slider(
                value = duration,
                onValueChange = { duration = it },
                onValueChangeFinished = { scope.launch { settings.setLiveUpdateDurationMin(duration.toInt()) } },
                valueRange = 5f..60f,
                steps = 10,
            )
        }

        // ---------------- permissions + background ----------------
        SectionCard(title = "Permissions and background") {
            AppPermissions.all().forEach { perm ->
                val ok = AppPermissions.isGranted(context, perm) && permissionTick >= 0
                val canAskNow = perm in missing
                CheckRow(
                    ok = ok,
                    title = perm.title,
                    subtitle = if (ok) null else perm.why,
                    actionLabel = if (canAskNow) "Allow" else null,
                    onAction = { onRequestPermission(perm) },
                )
            }
            BackgroundSetupRows(app, permissionTick)
        }

        // ---------------- band ----------------
        SectionCard(title = "Your band") {
            Text(
                if (savedBand != null) "Paired band: ..${savedBand!!.takeLast(5)}  (only this band can trigger alerts)"
                else "No band paired yet. Tap Connect on the Home tab with your band switched on.",
                style = MaterialTheme.typography.bodyMedium,
            )
            Row(horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                if (connection == ConnectionState.DISCONNECTED) {
                    Button(onClick = { ble.connect() }) { Text("Connect") }
                } else {
                    OutlinedButton(onClick = { ble.disconnect() }) { Text("Disconnect") }
                }
                if (savedBand != null) {
                    OutlinedButton(onClick = { confirmForget = true }) { Text("Forget band") }
                }
            }
        }

        // ---------------- test ----------------
        SectionCard(title = "Test") {
            Text("Sends a clearly marked TEST SMS (with your location) to every contact.", style = MaterialTheme.typography.bodySmall)
            Button(
                onClick = { sendTest() },
                enabled = smsGranted && contacts.isNotEmpty() && !sending,
                modifier = Modifier.fillMaxWidth(),
            ) { Text(if (sending) "Sending..." else "Send test SMS") }
            if (!smsGranted) Text("Allow the SMS permission first.", style = MaterialTheme.typography.bodySmall)
            if (contacts.isEmpty()) Text("Add at least one contact first.", style = MaterialTheme.typography.bodySmall)
            results.forEach { Text(it, style = MaterialTheme.typography.bodyMedium) }
        }

        // ---------------- developer tools (folded away) ----------------
        Row(
            Modifier
                .fillMaxWidth()
                .clickable { devOpen = !devOpen }
                .padding(vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text("Developer tools", style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Icon(if (devOpen) Icons.Filled.ExpandLess else Icons.Filled.ExpandMore, contentDescription = null)
        }
        if (devOpen) {
            SectionCard(title = "Simulate the band") {
                Text(
                    "Runs the real emergency flow (location, SMS, notifications) as if the band had sent it. " +
                        "Your contacts WILL receive an SMS.",
                    style = MaterialTheme.typography.bodySmall,
                )
                OutlinedButton(onClick = { app.coordinator.simulate(BandStatus.Alert("SOS")) }, modifier = Modifier.fillMaxWidth()) {
                    Text("Simulate alert (SOS)")
                }
                OutlinedButton(onClick = { app.coordinator.simulate(BandStatus.Cancelled) }, modifier = Modifier.fillMaxWidth()) {
                    Text("Simulate cancel")
                }
            }
        }
    }

    if (confirmForget) {
        AlertDialog(
            onDismissRequest = { confirmForget = false },
            title = { Text("Forget this band?") },
            text = { Text("The app will disconnect and pair again the next time you tap Connect.") },
            confirmButton = {
                TextButton(onClick = { ble.forgetBand(); confirmForget = false }) { Text("Forget") }
            },
            dismissButton = { TextButton(onClick = { confirmForget = false }) { Text("Keep") } },
        )
    }
}

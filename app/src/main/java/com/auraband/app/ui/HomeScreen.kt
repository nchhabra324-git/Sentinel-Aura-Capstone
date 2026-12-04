package com.auraband.app.ui

import android.content.Intent
import android.net.Uri
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.BluetoothSearching
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.Map
import androidx.compose.material.icons.filled.Shield
import androidx.compose.material.icons.filled.Vibration
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material.icons.filled.BluetoothDisabled
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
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
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.auraband.app.AppPermission
import com.auraband.app.AppPermissions
import com.auraband.app.AuraApp
import com.auraband.app.ble.BandStatus
import com.auraband.app.ble.BleConstants
import com.auraband.app.ble.ConnectionState
import com.auraband.app.service.BatteryHelper
import com.auraband.app.ui.theme.StatusColors
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private enum class Hero { ALERT, PENDING, PROTECTED, SEARCHING, PICK, RECONNECTING, OFF }

/** Dashboard: one big status card, the buttons you need, the setup checklist and the last alert. */
@Composable
fun HomeScreen(
    app: AuraApp,
    permissionTick: Int,
    permissionsDeniedOnce: Boolean,
    onRequestPermission: (AppPermission) -> Unit,
    onOpenAppSettings: () -> Unit,
    onGoto: (Int) -> Unit,
    modifier: Modifier = Modifier,
) {
    val ble = app.bleManager
    val context = LocalContext.current
    val connection by ble.connection.collectAsState()
    val status by ble.status.collectAsState()
    val wantConnected by ble.wantConnected.collectAsState()
    val message by ble.message.collectAsState()
    val log by ble.log.collectAsState()
    val foundBands by ble.foundBands.collectAsState()
    val savedBand by ble.savedBand.collectAsState()
    val episode by app.coordinator.state.collectAsState()
    val contacts by app.settings.contacts.collectAsState(initial = emptyList())
    val wearerName by app.settings.wearerName.collectAsState(initial = "")
    val oemDone by app.settings.oemSetupDone.collectAsState(initial = false)

    val hero = when {
        episode?.active == true -> Hero.ALERT
        status is BandStatus.Pending -> Hero.PENDING
        connection == ConnectionState.CONNECTED -> Hero.PROTECTED
        savedBand == null && connection == ConnectionState.SCANNING && foundBands.size > 1 -> Hero.PICK
        connection == ConnectionState.SCANNING || connection == ConnectionState.CONNECTING -> Hero.SEARCHING
        wantConnected -> Hero.RECONNECTING
        else -> Hero.OFF
    }

    ScreenColumn(
        title = "Aura Band",
        subtitle = if (wearerName.isNotBlank()) "Protecting $wearerName" else "Your safety companion",
        modifier = modifier,
    ) {
        HeroCard(
            hero = hero,
            status = status,
            episodeStatus = episode?.status,
            episodeSource = episode?.source,
            mapUrl = episode?.mapUrl,
            hasSavedBand = savedBand != null,
            onCancel = { app.coordinator.cancelByUser() },
            onConnect = { ble.connect() },
        )

        message?.let {
            Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodyMedium)
        }

        // ---- First-time pairing: several bands nearby, so ask which one is yours ----
        if (hero == Hero.PICK) {
            SectionCard(title = "Which band is yours?") {
                Text(
                    "More than one Aura Band is nearby. Pick yours; the app remembers it and ignores all others.",
                    style = MaterialTheme.typography.bodyMedium,
                )
                foundBands.forEach { band ->
                    Row(
                        Modifier.fillMaxWidth(),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.SpaceBetween,
                    ) {
                        Column {
                            Text("Aura Band ..${band.address.takeLast(5)}", fontWeight = FontWeight.Medium)
                            Text(signalText(band.rssi), style = MaterialTheme.typography.bodySmall)
                        }
                        FilledTonalButton(onClick = { ble.pickBand(band.address) }) { Text("This one") }
                    }
                }
            }
        }

        // ---- Buttons ----
        val connected = connection == ConnectionState.CONNECTED
        Row(horizontalArrangement = Arrangement.spacedBy(12.dp), modifier = Modifier.fillMaxWidth()) {
            FilledTonalButton(
                onClick = { ble.sendCommand(BleConstants.CMD_FIND) },
                enabled = connected,
                modifier = Modifier.weight(1f),
            ) {
                Icon(Icons.Filled.Vibration, contentDescription = null, modifier = Modifier.size(18.dp))
                Text("  Find my band")
            }
            if (!wantConnected) {
                Button(onClick = { ble.connect() }, modifier = Modifier.weight(1f)) { Text("Connect") }
            } else {
                OutlinedButton(onClick = { ble.disconnect() }, modifier = Modifier.weight(1f)) {
                    Text(if (connected) "Disconnect" else "Stop")
                }
            }
        }

        // ---- Setup checklist ----
        SetupChecklist(
            app = app,
            permissionTick = permissionTick,
            permissionsDeniedOnce = permissionsDeniedOnce,
            hasContacts = contacts.isNotEmpty(),
            hasName = wearerName.isNotBlank(),
            oemDone = oemDone,
            onRequestPermission = onRequestPermission,
            onOpenAppSettings = onOpenAppSettings,
            onGoto = onGoto,
        )

        // ---- Last alert ----
        episode?.takeIf { !it.active }?.let { ep ->
            val started = SimpleDateFormat("EEE dd MMM, HH:mm", Locale.getDefault()).format(Date(ep.startedAt))
            SectionCard(title = "Last alert") {
                Text("$started - ${BandStatus.sourceText(ep.source)}", fontWeight = FontWeight.Medium)
                Text(ep.status, style = MaterialTheme.typography.bodyMedium)
                TextButton(onClick = { onGoto(2) }) { Text("See details in History") }
            }
        }

        // ---- Technical log (folded away) ----
        var logOpen by remember { mutableStateOf(false) }
        Row(
            Modifier
                .fillMaxWidth()
                .clickable { logOpen = !logOpen }
                .padding(vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text("Technical log", style = MaterialTheme.typography.titleSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            Icon(if (logOpen) Icons.Filled.ExpandLess else Icons.Filled.ExpandMore, contentDescription = null)
        }
        if (logOpen) {
            SectionCard {
                if (log.isEmpty()) Text("Nothing yet.", style = MaterialTheme.typography.bodySmall)
                log.take(25).forEach { Text(it, style = MaterialTheme.typography.bodySmall) }
            }
        }
    }
}

private fun signalText(rssi: Int) = when {
    rssi >= -60 -> "Signal: strong (very close)"
    rssi >= -75 -> "Signal: medium"
    else -> "Signal: weak (far away)"
}

// =========================================================================================
//  The big status card
// =========================================================================================

@Composable
private fun HeroCard(
    hero: Hero,
    status: BandStatus,
    episodeStatus: String?,
    episodeSource: String?,
    mapUrl: String?,
    hasSavedBand: Boolean,
    onCancel: () -> Unit,
    onConnect: () -> Unit,
) {
    val context = LocalContext.current
    val color: Color
    val icon: ImageVector
    val title: String
    val subtitle: String
    when (hero) {
        Hero.ALERT -> {
            color = StatusColors.Alert; icon = Icons.Filled.Warning
            title = "Alert in progress"
            subtitle = episodeStatus ?: "Help is being called"
        }
        Hero.PENDING -> {
            color = StatusColors.Warn; icon = Icons.Filled.Warning
            title = ((status as? BandStatus.Pending)?.source?.let { BandStatus.sourceText(it) }) ?: "Check"
            subtitle = "Sending an alert in a few seconds unless you cancel."
        }
        Hero.PROTECTED -> {
            color = StatusColors.Ok; icon = Icons.Filled.Shield
            title = "You're protected"
            subtitle = "Band connected and OK"
        }
        Hero.SEARCHING -> {
            color = StatusColors.Info; icon = Icons.Filled.BluetoothSearching
            title = if (hasSavedBand) "Connecting to your band" else "Looking for your band"
            subtitle = "Keep the band switched on and close to the phone."
        }
        Hero.PICK -> {
            color = StatusColors.Info; icon = Icons.Filled.BluetoothSearching
            title = "Choose your band"
            subtitle = "Several bands found - pick yours below."
        }
        Hero.RECONNECTING -> {
            color = StatusColors.Warn; icon = Icons.Filled.BluetoothDisabled
            title = "Band not connected"
            subtitle = "Trying to reconnect automatically..."
        }
        Hero.OFF -> {
            color = StatusColors.Idle; icon = Icons.Filled.BluetoothDisabled
            title = "Not connected"
            subtitle = "Tap Connect to link your band."
        }
    }

    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = MaterialTheme.shapes.large,
        colors = CardDefaults.cardColors(containerColor = color, contentColor = Color.White),
    ) {
        Column(Modifier.padding(22.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(14.dp)) {
                if (hero == Hero.SEARCHING) {
                    CircularProgressIndicator(color = Color.White, strokeWidth = 3.dp, modifier = Modifier.size(40.dp))
                } else {
                    Icon(icon, contentDescription = null, modifier = Modifier.size(40.dp))
                }
                Column {
                    Text(title, style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
                    Text(subtitle, style = MaterialTheme.typography.bodyMedium)
                }
            }

            if (hero == Hero.ALERT || hero == Hero.PENDING) {
                if (hero == Hero.ALERT && episodeSource != null) {
                    Text(BandStatus.sourceText(episodeSource), style = MaterialTheme.typography.titleMedium)
                }
                Button(
                    onClick = onCancel,
                    modifier = Modifier.fillMaxWidth(),
                    colors = ButtonDefaults.buttonColors(containerColor = Color.White, contentColor = color),
                ) { Text("I'M OK - CANCEL", fontWeight = FontWeight.Bold) }
                if (hero == Hero.ALERT && mapUrl != null) {
                    OutlinedButton(
                        onClick = { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(mapUrl))) },
                        modifier = Modifier.fillMaxWidth(),
                        colors = ButtonDefaults.outlinedButtonColors(contentColor = Color.White),
                    ) {
                        Icon(Icons.Filled.Map, contentDescription = null, modifier = Modifier.size(18.dp))
                        Text("  Open my location")
                    }
                }
            }
            if (hero == Hero.OFF) {
                Button(
                    onClick = onConnect,
                    colors = ButtonDefaults.buttonColors(containerColor = Color.White, contentColor = color),
                ) { Text("Connect") }
            }
            if (hero == Hero.PROTECTED) {
                LinearProgressIndicator(
                    progress = { 1f },
                    modifier = Modifier.fillMaxWidth(),
                    color = Color.White.copy(alpha = 0.7f),
                    trackColor = Color.White.copy(alpha = 0.2f),
                )
            }
        }
    }
}

// =========================================================================================
//  "Get ready" checklist
// =========================================================================================

@Composable
private fun SetupChecklist(
    app: AuraApp,
    permissionTick: Int,
    permissionsDeniedOnce: Boolean,
    hasContacts: Boolean,
    hasName: Boolean,
    oemDone: Boolean,
    onRequestPermission: (AppPermission) -> Unit,
    onOpenAppSettings: () -> Unit,
    onGoto: (Int) -> Unit,
) {
    val context = LocalContext.current
    // permissionTick is read so this is re-checked after the user answers a permission dialog.
    val missing = remember(permissionTick) { AppPermissions.missing(context) }
    val allPermissionItems = remember { AppPermissions.all() }
    val batteryOk = remember(permissionTick) { BatteryHelper.isIgnoringBatteryOptimizations(context) }
    val hasOemStep = remember { BatteryHelper.oemGuide() != null }

    // total steps and how many are done
    val permsDone = allPermissionItems.count { AppPermissions.isGranted(context, it) }
    val total = allPermissionItems.size + 1 + (if (hasOemStep) 1 else 0) + 2
    val done = permsDone + (if (batteryOk) 1 else 0) + (if (hasOemStep && oemDone) 1 else 0) +
        (if (hasContacts) 1 else 0) + (if (hasName) 1 else 0)

    if (done >= total) {
        Card(
            modifier = Modifier.fillMaxWidth(),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceContainer),
        ) {
            Row(Modifier.padding(14.dp), verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                Icon(Icons.Filled.CheckCircle, contentDescription = null, tint = StatusColors.Ok)
                Text("Everything is set up", fontWeight = FontWeight.Medium)
            }
        }
        return
    }

    SectionCard(title = "Get ready  ($done of $total)") {
        LinearProgressIndicator(progress = { done.toFloat() / total }, modifier = Modifier.fillMaxWidth())

        missing.forEach { perm ->
            CheckRow(
                ok = false,
                title = perm.title,
                subtitle = perm.why + (perm.hint?.let { "  $it" } ?: ""),
                actionLabel = "Allow",
                onAction = { onRequestPermission(perm) },
            )
        }
        if (missing.isNotEmpty() && permissionsDeniedOnce) {
            Text(
                "If a permission dialog does not appear, Android is blocking it. Open the app's settings and allow it there.",
                style = MaterialTheme.typography.bodySmall,
            )
            OutlinedButton(onClick = onOpenAppSettings) { Text("Open app settings") }
        }

        BackgroundSetupRows(app, permissionTick)

        CheckRow(
            ok = hasContacts,
            title = "Add an emergency contact",
            subtitle = "Who should get the SMS?",
            actionLabel = "Add",
            onAction = { onGoto(1) },
        )
        CheckRow(
            ok = hasName,
            title = "Enter your name",
            subtitle = "It appears in the alert SMS.",
            actionLabel = "Set",
            onAction = { onGoto(3) },
        )
    }
}

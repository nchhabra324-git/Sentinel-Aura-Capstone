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
import androidx.compose.material.icons.filled.Cancel
import androidx.compose.material.icons.filled.CheckCircle
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Map
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.auraband.app.AuraApp
import com.auraband.app.ble.BandStatus
import com.auraband.app.data.db.AlertWithSms
import com.auraband.app.ui.theme.StatusColors
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Every alert episode: when, why, where, and which SMS went to whom. */
@Composable
fun HistoryScreen(app: AuraApp, modifier: Modifier = Modifier) {
    val alerts by app.database.alertDao().observeAll().collectAsState(initial = emptyList())
    val scope = rememberCoroutineScope()
    var confirmClear by remember { mutableStateOf(false) }

    ScreenColumn(
        title = "History",
        subtitle = if (alerts.isEmpty()) "Alerts will appear here." else "${alerts.size} alert(s) recorded on this phone.",
        modifier = modifier,
    ) {
        if (alerts.isEmpty()) {
            SectionCard {
                Column(
                    Modifier.fillMaxWidth().padding(vertical = 18.dp),
                    horizontalAlignment = Alignment.CenterHorizontally,
                    verticalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    Icon(Icons.Filled.History, contentDescription = null, modifier = Modifier.size(48.dp), tint = MaterialTheme.colorScheme.outline)
                    Text("No alerts yet", style = MaterialTheme.typography.titleMedium)
                    Text(
                        "That is good news. When the band raises an alert, or you test it, it is recorded here.",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            }
        } else {
            alerts.forEach { AlertCard(it) }
            TextButton(onClick = { confirmClear = true }) { Text("Clear history") }
        }
    }

    if (confirmClear) {
        AlertDialog(
            onDismissRequest = { confirmClear = false },
            title = { Text("Clear all history?") },
            text = { Text("This only removes the list on this phone. It cannot be undone.") },
            confirmButton = {
                TextButton(onClick = {
                    scope.launch { app.database.alertDao().clearAll() }
                    confirmClear = false
                }) { Text("Clear") }
            },
            dismissButton = { TextButton(onClick = { confirmClear = false }) { Text("Keep") } },
        )
    }
}

@Composable
private fun AlertCard(item: AlertWithSms) {
    val context = LocalContext.current
    val alert = item.alert
    var open by remember { mutableStateOf(false) }
    val whenText = SimpleDateFormat("EEE dd MMM yyyy, HH:mm", Locale.getDefault()).format(Date(alert.startedAt))
    val sent = item.sms.count { it.success }
    val failed = item.sms.count { !it.success }
    val falseAlarm = item.sms.isEmpty()

    SectionCard(modifier = Modifier.clickable { open = !open }) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Icon(
                Icons.Filled.Warning,
                contentDescription = null,
                tint = if (falseAlarm) StatusColors.Warn else StatusColors.Alert,
                modifier = Modifier.size(30.dp),
            )
            Column(Modifier.weight(1f)) {
                Text(BandStatus.sourceText(alert.source), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                Text(whenText, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Icon(if (open) Icons.Filled.ExpandLess else Icons.Filled.ExpandMore, contentDescription = null)
        }
        Text(alert.outcome, style = MaterialTheme.typography.bodyMedium)
        if (!falseAlarm) {
            Text(
                "$sent SMS sent" + if (failed > 0) ", $failed failed" else "",
                style = MaterialTheme.typography.labelLarge,
                color = if (failed > 0) MaterialTheme.colorScheme.error else StatusColors.Ok,
            )
        }

        if (open) {
            if (alert.latitude != null && alert.longitude != null) {
                val url = String.format(Locale.US, "https://maps.google.com/?q=%.6f,%.6f", alert.latitude, alert.longitude)
                FilledTonalButton(onClick = { context.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url))) }) {
                    Icon(Icons.Filled.Map, contentDescription = null, modifier = Modifier.size(18.dp))
                    Text("  Open location on map")
                }
            } else {
                Text("No location was available.", style = MaterialTheme.typography.bodySmall)
            }
            val timeFmt = SimpleDateFormat("HH:mm:ss", Locale.getDefault())
            item.sms.sortedBy { it.time }.forEach { sms ->
                Row(verticalAlignment = Alignment.Top, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    Icon(
                        if (sms.success) Icons.Filled.CheckCircle else Icons.Filled.Cancel,
                        contentDescription = if (sms.success) "Sent" else "Failed",
                        tint = if (sms.success) StatusColors.Ok else MaterialTheme.colorScheme.error,
                        modifier = Modifier.size(18.dp),
                    )
                    Text(
                        "${timeFmt.format(Date(sms.time))}  ${sms.kind} to ${sms.contactName}" +
                            if (sms.success) "" else " - FAILED (${sms.error})",
                        style = MaterialTheme.typography.bodySmall,
                    )
                }
            }
            if (alert.endedAt != null) {
                Text(
                    "Ended ${SimpleDateFormat("HH:mm:ss", Locale.getDefault()).format(Date(alert.endedAt))}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                )
            }
        }
    }
}

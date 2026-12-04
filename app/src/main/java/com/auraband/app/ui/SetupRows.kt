package com.auraband.app.ui

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.material3.AlertDialog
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
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.auraband.app.AuraApp
import com.auraband.app.service.BatteryHelper
import kotlinx.coroutines.launch

/**
 * The two "keep running in the background" rows, shared by the Home checklist and the Settings screen:
 *   1. Android's battery optimisation (the system "Allow Aura Band to run in the background?" dialog)
 *   2. Phone-brand steps (Xiaomi/Oppo/Vivo/Samsung...: Autostart, lock in recents...)
 */
@Composable
fun BackgroundSetupRows(app: AuraApp, permissionTick: Int) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()

    var batteryOk by remember(permissionTick) { mutableStateOf(BatteryHelper.isIgnoringBatteryOptimizations(context)) }
    val batteryLauncher = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) {
        batteryOk = BatteryHelper.isIgnoringBatteryOptimizations(context)
    }
    CheckRow(
        ok = batteryOk,
        title = "Run in the background",
        subtitle = "Stops Android putting Aura Band to sleep to save battery.",
        actionLabel = "Allow",
        onAction = {
            try {
                batteryLauncher.launch(BatteryHelper.requestIgnoreIntent(context))
            } catch (e: Exception) {
                context.startActivity(BatteryHelper.appDetailsIntent(context))
            }
        },
    )

    val guide = remember { BatteryHelper.oemGuide() }
    if (guide != null) {
        val done by app.settings.oemSetupDone.collectAsState(initial = false)
        var showSteps by remember { mutableStateOf(false) }
        CheckRow(
            ok = done,
            title = "${guide.brand}: Autostart and lock",
            subtitle = "This phone brand closes background apps. A few settings stop that.",
            actionLabel = "Show steps",
            onAction = { showSteps = true },
        )
        if (showSteps) {
            AlertDialog(
                onDismissRequest = { showSteps = false },
                title = { Text("${guide.brand} settings") },
                text = {
                    Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        guide.steps.forEachIndexed { i, step ->
                            Text("${i + 1}. $step", style = MaterialTheme.typography.bodyMedium)
                        }
                        OutlinedButton(onClick = { BatteryHelper.openAutostartSettings(context) }, modifier = Modifier) {
                            Text("Open the settings page")
                        }
                    }
                },
                confirmButton = {
                    TextButton(onClick = {
                        scope.launch { app.settings.setOemSetupDone(true) }
                        showSteps = false
                    }) { Text("I did these steps") }
                },
                dismissButton = { TextButton(onClick = { showSteps = false }) { Text("Later") } },
            )
        }
    }
}

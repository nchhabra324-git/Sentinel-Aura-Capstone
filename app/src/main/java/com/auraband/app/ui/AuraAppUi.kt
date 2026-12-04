package com.auraband.app.ui

import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.History
import androidx.compose.material.icons.filled.Home
import androidx.compose.material.icons.filled.People
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.Icon
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import com.auraband.app.AppPermission
import com.auraband.app.AuraApp
import com.auraband.app.ui.theme.AuraTheme

private data class Tab(val label: String, val icon: ImageVector)

/** The bottom tab bar and the screen that belongs to each tab. */
@Composable
fun AuraAppUi(
    app: AuraApp,
    permissionTick: Int,
    permissionsDeniedOnce: Boolean,
    onRequestPermission: (AppPermission) -> Unit,
    onOpenAppSettings: () -> Unit,
) {
    var tab by rememberSaveable { mutableIntStateOf(0) }
    val tabs = listOf(
        Tab("Home", Icons.Filled.Home),
        Tab("Contacts", Icons.Filled.People),
        Tab("History", Icons.Filled.History),
        Tab("Settings", Icons.Filled.Settings),
    )

    AuraTheme {
        Scaffold(
            bottomBar = {
                NavigationBar {
                    tabs.forEachIndexed { index, item ->
                        NavigationBarItem(
                            selected = tab == index,
                            onClick = { tab = index },
                            icon = { Icon(item.icon, contentDescription = null) },
                            label = { Text(item.label) },
                            alwaysShowLabel = true,
                        )
                    }
                }
            },
        ) { innerPadding ->
            val modifier = Modifier.padding(innerPadding)
            when (tab) {
                0 -> HomeScreen(
                    app = app,
                    permissionTick = permissionTick,
                    permissionsDeniedOnce = permissionsDeniedOnce,
                    onRequestPermission = onRequestPermission,
                    onOpenAppSettings = onOpenAppSettings,
                    onGoto = { tab = it },
                    modifier = modifier,
                )
                1 -> ContactsScreen(app.settings, modifier)
                2 -> HistoryScreen(app, modifier)
                else -> SettingsScreen(app, permissionTick, onRequestPermission, modifier)
            }
        }
    }
}

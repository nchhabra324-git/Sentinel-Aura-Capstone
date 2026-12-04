package com.auraband.app.service

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.os.Build
import android.os.PowerManager
import android.provider.Settings

/** What the user must do on this phone brand so Android does not kill the app in the background. */
data class OemGuide(val brand: String, val steps: List<String>)

object BatteryHelper {

    /** true = Android will not put Aura Band to sleep to save battery. */
    fun isIgnoringBatteryOptimizations(context: Context): Boolean =
        context.getSystemService(PowerManager::class.java).isIgnoringBatteryOptimizations(context.packageName)

    /** Shows Android's own "Allow Aura Band to run in the background?" dialog. */
    fun requestIgnoreIntent(context: Context): Intent =
        Intent(Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS, Uri.parse("package:${context.packageName}"))

    fun appDetailsIntent(context: Context): Intent =
        Intent(Settings.ACTION_APPLICATION_DETAILS_SETTINGS, Uri.parse("package:${context.packageName}"))

    /** Brand-specific instructions, or null for phones (Pixel, Motorola...) that need nothing extra. */
    fun oemGuide(): OemGuide? {
        val maker = Build.MANUFACTURER.lowercase()
        return when {
            maker.contains("xiaomi") || maker.contains("redmi") || maker.contains("poco") -> OemGuide(
                "Xiaomi / Redmi / Poco",
                listOf(
                    "Settings > Apps > Manage apps > Aura Band > turn ON \"Autostart\".",
                    "On the same page open \"Battery saver\" and choose \"No restrictions\".",
                    "Open Recent apps, then long-press the Aura Band card and tap the padlock (Lock). This stops \"swipe away\" from killing the app.",
                )
            )
            maker.contains("oppo") || maker.contains("realme") || maker.contains("oneplus") -> OemGuide(
                "Oppo / Realme / OnePlus",
                listOf(
                    "Settings > Apps > Aura Band > turn ON \"Auto-launch\" (or Startup manager).",
                    "Settings > Battery > Aura Band > choose \"Allow background activity\" / \"Don't optimise\".",
                    "In Recent apps, pull down on the Aura Band card (or tap its menu) and Lock it.",
                )
            )
            maker.contains("vivo") || maker.contains("iqoo") -> OemGuide(
                "Vivo / iQOO",
                listOf(
                    "Settings > Apps > Aura Band > turn ON \"Autostart\".",
                    "Settings > Battery > Background power consumption > Aura Band > \"Allow\".",
                    "In Recent apps, lock the Aura Band card.",
                )
            )
            maker.contains("samsung") -> OemGuide(
                "Samsung",
                listOf(
                    "Settings > Battery > Background usage limits > make sure Aura Band is NOT in \"Sleeping apps\" or \"Deep sleeping apps\".",
                    "Settings > Apps > Aura Band > Battery > choose \"Unrestricted\".",
                )
            )
            maker.contains("huawei") || maker.contains("honor") -> OemGuide(
                "Huawei / Honor",
                listOf(
                    "Settings > Apps > Aura Band > Battery > turn OFF \"Manage automatically\", then turn ON Auto-launch, Secondary launch and Run in background.",
                )
            )
            else -> null
        }
    }

    /** Opens the brand's "Autostart" screen if it exists; otherwise this app's details page. Returns the intent that worked. */
    fun openAutostartSettings(context: Context) {
        val candidates = listOf(
            ComponentName("com.miui.securitycenter", "com.miui.permcenter.autostart.AutoStartManagementActivity"),
            ComponentName("com.coloros.safecenter", "com.coloros.safecenter.permission.startup.StartupAppListActivity"),
            ComponentName("com.oppo.safe", "com.oppo.safe.permission.startup.StartupAppListActivity"),
            ComponentName("com.vivo.permissionmanager", "com.vivo.permissionmanager.activity.BgStartUpManagerActivity"),
            ComponentName("com.huawei.systemmanager", "com.huawei.systemmanager.startupmgr.ui.StartupNormalAppListActivity"),
        )
        for (name in candidates) {
            try {
                context.startActivity(Intent().setComponent(name).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
                return
            } catch (_: Exception) {
                // not this brand - try the next one
            }
        }
        context.startActivity(appDetailsIntent(context).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }
}

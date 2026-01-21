package com.example.zenjob_automation.receiver

import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.provider.Settings
import android.text.TextUtils
import android.util.Log
import com.example.zenjob_automation.service.ZenjobAccessibilityService

class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        if (intent.action == Intent.ACTION_BOOT_COMPLETED ||
            intent.action == "android.intent.action.QUICKBOOT_POWERON") {
            
            Log.d("BootReceiver", "Device booted, checking services...")
            
            // Verify services are enabled
            val accessibilityEnabled = isAccessibilityServiceEnabled(context)
            val notificationEnabled = isNotificationServiceEnabled(context)
            
            if (accessibilityEnabled && notificationEnabled) {
                Log.d("BootReceiver", "✅ All services active and will auto-start")
            } else {
                Log.w("BootReceiver", "⚠️ Some services not enabled:")
                Log.w("BootReceiver", "  Accessibility: $accessibilityEnabled")
                Log.w("BootReceiver", "  Notification: $notificationEnabled")
            }
        }
    }
    
    private fun isAccessibilityServiceEnabled(context: Context): Boolean {
        val accessibilityServices = Settings.Secure.getString(
            context.contentResolver,
            Settings.Secure.ENABLED_ACCESSIBILITY_SERVICES
        ) ?: return false

        val serviceName = ComponentName(
            context.packageName,
            ZenjobAccessibilityService::class.java.name
        ).flattenToString()

        return accessibilityServices.contains(serviceName, ignoreCase = true)
    }
    
    private fun isNotificationServiceEnabled(context: Context): Boolean {
        val pkgName = context.packageName
        val flat = Settings.Secure.getString(
            context.contentResolver,
            "enabled_notification_listeners"
        )
        if (!TextUtils.isEmpty(flat)) {
            val names = flat.split(":").toTypedArray()
            for (name in names) {
                val componentName = ComponentName.unflattenFromString(name)
                if (componentName != null) {
                    if (TextUtils.equals(pkgName, componentName.packageName)) {
                        return true
                    }
                }
            }
        }
        return false
    }
}

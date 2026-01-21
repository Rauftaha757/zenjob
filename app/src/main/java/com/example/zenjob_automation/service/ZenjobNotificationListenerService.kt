package com.example.zenjob_automation.service

import android.app.KeyguardManager
import android.app.Notification
import android.content.Context
import android.content.Intent
import android.os.Build
import android.os.PowerManager
import android.service.notification.NotificationListenerService
import android.service.notification.StatusBarNotification
import android.util.Log
import com.example.zenjob_automation.utils.PreferenceManager
import kotlinx.coroutines.*

class ZenjobNotificationListenerService : NotificationListenerService() {

    companion object {
        private const val TAG = "ZenjobNotificationListener"
        private const val ZENJOB_PACKAGE = "com.zenjob" // Update with actual Zenjob package name
        
        var instance: ZenjobNotificationListenerService? = null
            private set
    }

    private lateinit var preferenceManager: PreferenceManager
    private val scope = CoroutineScope(Dispatchers.Main + SupervisorJob())
    private var wakeLock: PowerManager.WakeLock? = null
    private var keyguardLock: KeyguardManager.KeyguardLock? = null

    override fun onCreate() {
        super.onCreate()
        instance = this
        preferenceManager = PreferenceManager(this)
        
        // Initialize wake lock
        val powerManager = getSystemService(Context.POWER_SERVICE) as PowerManager
        wakeLock = powerManager.newWakeLock(
            PowerManager.SCREEN_BRIGHT_WAKE_LOCK or 
            PowerManager.ACQUIRE_CAUSES_WAKEUP or
            PowerManager.ON_AFTER_RELEASE,
            "ZenjobAutomation::WakeLock"
        ).apply {
            setReferenceCounted(false)
        }
        
        // Initialize keyguard lock (for older Android versions)
        @Suppress("DEPRECATION")
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) {
            val keyguardManager = getSystemService(Context.KEYGUARD_SERVICE) as KeyguardManager
            keyguardLock = keyguardManager.newKeyguardLock("ZenjobAutomation")
        }
        
        Log.d(TAG, "✅ Notification Listener Service created with wake lock")
    }

    override fun onDestroy() {
        super.onDestroy()
        releaseWakeLock()
        instance = null
        scope.cancel()
        Log.d(TAG, "❌ Notification Listener Service destroyed")
    }

    override fun onNotificationPosted(sbn: StatusBarNotification) {
        super.onNotificationPosted(sbn)
        
        if (sbn == null) {
            Log.w(TAG, "⚠️ Received null notification")
            return
        }
        
        val packageName = sbn.packageName
        Log.d(TAG, "📬 Notification received from: $packageName")
        
        // Check if notification is from Zenjob app
        if (!isZenjobPackage(packageName)) {
            return
        }

        // Check if auto-apply is enabled
        if (!preferenceManager.isAutoApplyEnabled()) {
            Log.d(TAG, "⏭️ Auto-apply disabled, ignoring notification")
            return
        }
        
        val notification = sbn.notification ?: return
        val extras = notification.extras
        
        val title = extras?.getCharSequence(Notification.EXTRA_TITLE)?.toString() ?: ""
        val text = extras?.getCharSequence(Notification.EXTRA_TEXT)?.toString() ?: ""
        val bigText = extras?.getCharSequence(Notification.EXTRA_BIG_TEXT)?.toString() ?: ""
        val subText = extras?.getCharSequence(Notification.EXTRA_SUB_TEXT)?.toString() ?: ""
        
        Log.d(TAG, "📋 Notification details:")
        Log.d(TAG, "  Title: $title")
        Log.d(TAG, "  Text: $text")
        if (bigText.isNotEmpty()) Log.d(TAG, "  BigText: $bigText")
        if (subText.isNotEmpty()) Log.d(TAG, "  SubText: $subText")
        
        // Check if this is a job-related notification
        if (isJobNotification(title, text, bigText, subText)) {
            Log.d(TAG, "🎯 Job notification detected!")
            handleJobNotification(notification, sbn)
        } else {
            Log.d(TAG, "⏭️ Not a job notification, ignoring")
        }
    }

    override fun onNotificationRemoved(sbn: StatusBarNotification) {
        super.onNotificationRemoved(sbn)
        // Handle notification removal if needed
    }

    private fun isZenjobPackage(packageName: String): Boolean {
        val possiblePackages = listOf(
            "com.zenjob",
            "com.zenjob.app",
            "de.zenjob",
            "de.zenjob.android"
        )
        
        return possiblePackages.any { 
            packageName.equals(it, ignoreCase = true) 
        } || packageName.contains("zenjob", ignoreCase = true)
    }

    private fun isJobNotification(
        title: String,
        text: String,
        bigText: String,
        subText: String
    ): Boolean {
        val combined = "$title $text $bigText $subText".lowercase()
        
        // Keywords that indicate a job notification
        val jobKeywords = listOf(
            // English
            "job", "work", "shift", "helper", "worker",
            "paid travel", "technology", "help wanted",
            "position", "opening", "opportunity",
            "application", "applied", "apply",
            // German
            "arbeit", "schicht", "helfer", "arbeiter",
            "stelle", "stellenangebot", "job angebot",
            "bewerbung", "beworben", "bewerben"
        )
        
        // Payment indicators
        val hasPayment = combined.contains("€") || 
                        combined.contains("eur") ||
                        combined.contains("/h") ||
                        combined.matches(Regex(".*\\d+[.,]\\d+.*"))
        
        // Check for job keywords
        val hasJobKeyword = jobKeywords.any { 
            combined.contains(it, ignoreCase = true) 
        }
        
        return hasJobKeyword || hasPayment
    }

    private fun handleJobNotification(
        notification: Notification,
        sbn: StatusBarNotification
    ) {
        scope.launch {
            try {
                // 🔓 WAKE AND UNLOCK THE DEVICE
                acquireWakeLock()
                unlockScreen()
                
                // Set flag for accessibility service
                ZenjobAccessibilityService.shouldAutoApply = true
                Log.d(TAG, "🚩 Auto-apply flag set")
                
                delay(1000) // Wait for screen to wake
                
                // Try to open the notification
                val contentIntent = notification.contentIntent
                if (contentIntent != null) {
                    Log.d(TAG, "🚀 Opening notification...")
                    
                    // For Android 10+ (API 29+)
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                        val options = android.app.ActivityOptions.makeBasic()
                        options.setPendingIntentBackgroundActivityStartMode(
                            android.app.ActivityOptions.MODE_BACKGROUND_ACTIVITY_START_ALLOWED
                        )
                        contentIntent.send(
                            this@ZenjobNotificationListenerService,
                            0,
                            null,
                            null,
                            null,
                            null,
                            options.toBundle()
                        )
                    } else {
                        contentIntent.send()
                    }
                    
                    // Wait for app to open, then trigger accessibility service
                    delay(2000)
                    
                    val accessibilityService = ZenjobAccessibilityService.instance
                    if (accessibilityService != null) {
                        Log.d(TAG, "✓ Triggering accessibility service")
                        accessibilityService.handleJobApplicationPage()
                    } else {
                        Log.e(TAG, "❌ Accessibility service not available!")
                    }
                    
                    // Release wake lock after 10 seconds
                    delay(10000)
                    releaseWakeLock()
                    
                } else {
                    Log.w(TAG, "⚠️ No content intent, trying to open app directly")
                    openZenjobApp(sbn.packageName)
                }
                
            } catch (e: Exception) {
                Log.e(TAG, "❌ Error handling notification", e)
                releaseWakeLock()
            }
        }
    }

    private fun openZenjobApp(packageName: String) {
        try {
            val launchIntent = packageManager.getLaunchIntentForPackage(packageName)
            if (launchIntent != null) {
                launchIntent.addFlags(
                    Intent.FLAG_ACTIVITY_NEW_TASK or
                    Intent.FLAG_ACTIVITY_CLEAR_TOP
                )
                
                // Add flags for waking screen (these are handled by wake lock and activity window flags)
                // The wake lock will wake the screen, and the activity will show when screen is on
                
                startActivity(launchIntent)
                Log.d(TAG, "✓ Opened Zenjob app")
                
                // Trigger accessibility service after delay
                scope.launch {
                    delay(3000)
                    ZenjobAccessibilityService.instance?.handleJobApplicationPage()
                    
                    // Release wake lock
                    delay(10000)
                    releaseWakeLock()
                }
            } else {
                Log.e(TAG, "❌ Could not get launch intent for package: $packageName")
                releaseWakeLock()
            }
        } catch (e: Exception) {
            Log.e(TAG, "❌ Error opening Zenjob app", e)
            releaseWakeLock()
        }
    }
    
    private fun acquireWakeLock() {
        try {
            if (wakeLock?.isHeld == false) {
                wakeLock?.acquire(15000) // 15 seconds max
                Log.d(TAG, "🔆 Wake lock acquired - screen should wake")
            }
        } catch (e: Exception) {
            Log.e(TAG, "Error acquiring wake lock", e)
        }
    }

    private fun releaseWakeLock() {
        try {
            if (wakeLock?.isHeld == true) {
                wakeLock?.release()
                Log.d(TAG, "🔅 Wake lock released")
            }
        } catch (e: Exception) {
            Log.e(TAG, "Error releasing wake lock", e)
        }
    }

    @Suppress("DEPRECATION")
    private fun unlockScreen() {
        try {
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) {
                // Old method (deprecated but works on older devices)
                keyguardLock?.disableKeyguard()
                Log.d(TAG, "🔓 Keyguard disabled (old method)")
            } else {
                // Modern method - the activity flags and wake lock handle this
                Log.d(TAG, "🔓 Using modern unlock method (activity flags)")
            }
        } catch (e: Exception) {
            Log.e(TAG, "Error unlocking screen", e)
        }
    }
}

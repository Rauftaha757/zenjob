package com.example.zenjob_automation.service

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.graphics.Path
import android.os.Handler
import android.os.Looper
import android.util.Log
import android.view.accessibility.AccessibilityEvent
import android.view.accessibility.AccessibilityNodeInfo
import com.example.zenjob_automation.utils.PreferenceManager

class ZenjobAccessibilityService : AccessibilityService() {

    companion object {
        private const val TAG = "ZenjobAccessibility"
        
        var instance: ZenjobAccessibilityService? = null
            private set
        
        var shouldAutoApply = false
    }

    private lateinit var preferenceManager: PreferenceManager
    private val handler = Handler(Looper.getMainLooper())
    private var isProcessing = false
    private var retryCount = 0
    private val maxRetries = 3

    override fun onServiceConnected() {
        super.onServiceConnected()
        instance = this
        preferenceManager = PreferenceManager(this)
        Log.d(TAG, "Accessibility Service connected")
    }

    override fun onDestroy() {
        super.onDestroy()
        handler.removeCallbacksAndMessages(null)
        instance = null
        Log.d(TAG, "Accessibility Service destroyed")
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent) {
        when (event.eventType) {
            AccessibilityEvent.TYPE_WINDOW_STATE_CHANGED -> {
                val packageName = event.packageName?.toString() ?: ""
                Log.d(TAG, "Window state changed: $packageName")
                
                // Check if Zenjob app is in foreground
                if (packageName.contains("zenjob", ignoreCase = true)) {
                    handler.postDelayed({
                        if (shouldAutoApply && !isProcessing) {
                            waitForJobPageLoad()
                        }
                    }, 1500)
                }
            }
        }
    }

    override fun onInterrupt() {
        Log.d(TAG, "Accessibility Service interrupted")
    }

    fun handleJobApplicationPage() {
        if (isProcessing) {
            Log.d(TAG, "Already processing, ignoring duplicate call")
            return
        }
        
        if (!preferenceManager.isAutoApplyEnabled()) {
            Log.d(TAG, "Auto-apply disabled")
            shouldAutoApply = false
            return
        }
        
        waitForJobPageLoad()
    }

    private fun waitForJobPageLoad(attempt: Int = 0) {
        if (attempt >= 20) { // Max 10 seconds (20 * 500ms)
            handleError("Page load timeout")
            return
        }

        val rootNode = rootInActiveWindow
        if (rootNode == null) {
            handler.postDelayed({
                waitForJobPageLoad(attempt + 1)
            }, 500)
            return
        }

        if (isJobPageVisible(rootNode)) {
            Log.d(TAG, "Job page detected, processing application...")
            isProcessing = true
            retryCount = 0
            handler.postDelayed({
                processJobApplication(rootNode)
            }, 500)
        } else {
            handler.postDelayed({
                waitForJobPageLoad(attempt + 1)
            }, 500)
        }
    }

    private fun isJobPageVisible(rootNode: AccessibilityNodeInfo): Boolean {
        val pageText = getAllText(rootNode).lowercase()
        
        val hasPrice = pageText.contains("€") || 
                      pageText.matches(Regex(".*\\d+[.,]\\d+.*"))
        val hasLocation = pageText.contains("location") || 
                         pageText.contains("standort") ||
                         pageText.contains("adresse")
        val hasActionButton = pageText.contains("apply") || 
                             pageText.contains("bewerb") ||
                             pageText.contains("book") ||
                             pageText.contains("buchen")
        
        val isJobPage = hasPrice && hasLocation && hasActionButton
        
        Log.d(TAG, "Page check: price=$hasPrice, location=$hasLocation, button=$hasActionButton, isJobPage=$isJobPage")
        
        return isJobPage
    }

    private fun getAllText(node: AccessibilityNodeInfo, depth: Int = 0): String {
        // Prevent stack overflow on deep hierarchies
        if (depth >= 50) {
            return ""
        }
        
        val text = StringBuilder()
        val nodeText = node.text?.toString() ?: ""
        val contentDesc = node.contentDescription?.toString() ?: ""
        
        if (nodeText.isNotEmpty()) text.append(nodeText).append(" ")
        if (contentDesc.isNotEmpty()) text.append(contentDesc).append(" ")
        
        for (i in 0 until node.childCount) {
            val child = node.getChild(i)
            if (child != null) {
                try {
                    text.append(getAllText(child, depth + 1))
                } finally {
                    child.recycle()
                }
            }
        }
        
        return text.toString()
    }

    private fun processJobApplication(rootNode: AccessibilityNodeInfo) {
        Log.d(TAG, "Processing job application...")
        
        // Search for the "Apply job" or "Book job" button
        val buttonTexts = listOf(
            "apply job",
            "apply",
            "book job",
            "book",
            "bewerben", // German
            "job buchen", // German
            "jetzt bewerben", // German
            "apply now",
            "explore alternative jobs" // Sometimes this button appears
        )

        var buttonFound = false
        
        // Strategy 1: Search by text
        for (buttonText in buttonTexts) {
            val buttonNodes = rootNode.findAccessibilityNodeInfosByText(buttonText)
            
            try {
                if (buttonNodes.isNotEmpty()) {
                    Log.d(TAG, "Found button with text: $buttonText")
                    val buttonNode = buttonNodes[0]
                    
                    if (clickNodeWithRetry(buttonNode)) {
                        buttonFound = true
                        // Recycle remaining nodes
                        for (i in 1 until buttonNodes.size) {
                            try {
                                buttonNodes[i].recycle()
                            } catch (e: Exception) {
                                // Ignore
                            }
                        }
                        break
                    }
                }
            } finally {
                // Recycle all nodes from this search
                buttonNodes.forEach { node ->
                    if (node != buttonNodes[0] || !buttonFound) {
                        try {
                            node.recycle()
                        } catch (e: Exception) {
                            // Ignore
                        }
                    }
                }
            }
        }

        // Strategy 2: Search by content description
        if (!buttonFound) {
            Log.d(TAG, "Trying to find button by content description...")
            val buttonNodes = rootNode.findAccessibilityNodeInfosByText("apply")
            try {
                if (buttonNodes.isNotEmpty()) {
                    if (clickNodeWithRetry(buttonNodes[0])) {
                        buttonFound = true
                    }
                }
            } finally {
                buttonNodes.forEach { node ->
                    try {
                        node.recycle()
                    } catch (e: Exception) {
                        // Ignore
                    }
                }
            }
        }

        // Strategy 3: Find bottom-most clickable button
        if (!buttonFound) {
            buttonFound = findAndClickBottomButton(rootNode)
        }

        // Strategy 4: Find by class name
        if (!buttonFound) {
            buttonFound = findButtonByClassName(rootNode)
        }

        if (buttonFound) {
            Log.d(TAG, "✅ Successfully clicked apply button")
            handler.postDelayed({
                verifyApplicationSuccess()
            }, 2000)
        } else {
            handleError("No apply button found")
        }
    }

    private fun clickNodeWithRetry(node: AccessibilityNodeInfo): Boolean {
        try {
            // Method 1: Direct click
            if (node.isClickable) {
                if (node.performAction(AccessibilityNodeInfo.ACTION_CLICK)) {
                    Log.d(TAG, "✅ Clicked node directly")
                    return true
                }
            }

            // Method 2: Try parent (up to 5 levels)
            var parent = node.parent
            var attempts = 0
            while (parent != null && attempts < 5) {
                try {
                    if (parent.isClickable) {
                        if (parent.performAction(AccessibilityNodeInfo.ACTION_CLICK)) {
                            Log.d(TAG, "✅ Clicked parent node (level $attempts)")
                            return true
                        }
                    }
                    val nextParent = parent.parent
                    if (attempts < 4) { // Don't recycle on last iteration
                        parent.recycle()
                    }
                    parent = nextParent
                    attempts++
                } catch (e: Exception) {
                    Log.e(TAG, "Error accessing parent node", e)
                    parent?.recycle()
                    break
                }
            }
            parent?.recycle()

            // Method 3: Gesture click
            val rect = android.graphics.Rect()
            node.getBoundsInScreen(rect)
            if (rect.width() > 0 && rect.height() > 0) {
                val x = rect.centerX().toFloat()
                val y = rect.centerY().toFloat()
                if (performGestureClick(x, y)) {
                    Log.d(TAG, "✅ Clicked using gesture")
                    return true
                }
            }

            // Method 4: Focus then click
            if (node.isFocusable) {
                if (node.performAction(AccessibilityNodeInfo.ACTION_FOCUS)) {
                    handler.postDelayed({
                        if (node.performAction(AccessibilityNodeInfo.ACTION_CLICK)) {
                            Log.d(TAG, "✅ Clicked after focus")
                        }
                    }, 200)
                    return true
                }
            }

            return false
        } catch (e: Exception) {
            Log.e(TAG, "Error in clickNodeWithRetry", e)
            return false
        }
    }

    private fun performGestureClick(x: Float, y: Float): Boolean {
        val path = Path().apply {
            moveTo(x, y)
        }
        
        val gesture = GestureDescription.Builder()
            .addStroke(GestureDescription.StrokeDescription(path, 0, 100))
            .build()
        
        return dispatchGesture(gesture, object : GestureResultCallback() {
            override fun onCompleted(gestureDescription: GestureDescription?) {
                Log.d(TAG, "Gesture click completed")
            }
            
            override fun onCancelled(gestureDescription: GestureDescription?) {
                Log.d(TAG, "Gesture click cancelled")
            }
        }, null)
    }

    private fun findAndClickBottomButton(rootNode: AccessibilityNodeInfo): Boolean {
        Log.d(TAG, "Searching for bottom button...")
        
        val allNodes = mutableListOf<AccessibilityNodeInfo>()
        collectAllNodes(rootNode, allNodes)
        
        try {
            // Find buttons that are clickable
            val clickableButtons = allNodes.filter { 
                it.isClickable && 
                (it.className?.toString()?.contains("Button", ignoreCase = true) == true ||
                 it.className?.toString()?.contains("MaterialButton", ignoreCase = true) == true)
            }
            
            if (clickableButtons.isNotEmpty()) {
                // Get the last button (usually at the bottom)
                val bottomButton = clickableButtons.lastOrNull()
                bottomButton?.let {
                    val text = it.text?.toString() ?: it.contentDescription?.toString() ?: ""
                    Log.d(TAG, "Found bottom button: $text")
                    
                    // Only click if it seems like an apply button
                    if (text.contains("apply", ignoreCase = true) || 
                        text.contains("book", ignoreCase = true) ||
                        text.contains("bewerb", ignoreCase = true)) {
                        val result = clickNodeWithRetry(it)
                        // Don't recycle here - clickNodeWithRetry handles it
                        return result
                    }
                }
            }
        } finally {
            // Recycle all collected nodes except rootNode
            allNodes.forEach { node ->
                if (node != rootNode) {
                    try {
                        node.recycle()
                    } catch (e: Exception) {
                        // Ignore - node might already be recycled
                    }
                }
            }
        }
        
        return false
    }

    private fun findButtonByClassName(rootNode: AccessibilityNodeInfo): Boolean {
        val allNodes = mutableListOf<AccessibilityNodeInfo>()
        collectAllNodes(rootNode, allNodes)
        
        try {
            // Look for buttons with specific class names
            val buttonClasses = listOf("Button", "MaterialButton", "AppCompatButton")
            
            for (className in buttonClasses) {
                val buttons = allNodes.filter { 
                    it.className?.toString()?.contains(className, ignoreCase = true) == true &&
                    it.isClickable
                }
                
                if (buttons.isNotEmpty()) {
                    // Try the last button (likely at bottom)
                    val button = buttons.lastOrNull()
                    button?.let {
                        val text = it.text?.toString() ?: it.contentDescription?.toString() ?: ""
                        Log.d(TAG, "Found button by class: $className, text: $text")
                        
                        // Only click if it seems like an apply button
                        if (text.contains("apply", ignoreCase = true) || 
                            text.contains("book", ignoreCase = true) ||
                            text.contains("bewerb", ignoreCase = true)) {
                            val result = clickNodeWithRetry(it)
                            // Don't recycle here - clickNodeWithRetry handles it
                            return result
                        }
                    }
                }
            }
        } finally {
            // Recycle all collected nodes except rootNode
            allNodes.forEach { node ->
                if (node != rootNode) {
                    try {
                        node.recycle()
                    } catch (e: Exception) {
                        // Ignore - node might already be recycled
                    }
                }
            }
        }
        
        return false
    }

    private fun collectAllNodes(node: AccessibilityNodeInfo, list: MutableList<AccessibilityNodeInfo>) {
        list.add(node)
        for (i in 0 until node.childCount) {
            node.getChild(i)?.let { child ->
                collectAllNodes(child, list)
            }
        }
    }

    private fun verifyApplicationSuccess() {
        // Check if we're still on the same page or if we moved to a confirmation page
        val rootNode = rootInActiveWindow
        if (rootNode != null) {
            try {
                val pageText = getAllText(rootNode).lowercase()
                
                // Check for success indicators
                val successKeywords = listOf(
                    "success", "erfolg", "applied", "beworben",
                    "confirmation", "bestätigung", "thank you", "danke"
                )
                
                val isSuccess = successKeywords.any { pageText.contains(it) }
                
                if (isSuccess) {
                    Log.d(TAG, "✅ Application appears successful!")
                    preferenceManager.incrementJobsAppliedCount()
                    preferenceManager.setLastAppliedTime(System.currentTimeMillis())
                }
            } finally {
                // Note: Don't recycle rootNode - it's managed by the system
            }
        }
        
        // Reset state
        isProcessing = false
        shouldAutoApply = false
        retryCount = 0
    }

    private fun handleError(error: String) {
        Log.e(TAG, "❌ Error: $error")
        
        if (retryCount < maxRetries) {
            retryCount++
            Log.d(TAG, "Retrying... (attempt $retryCount/$maxRetries)")
            
            handler.postDelayed({
                isProcessing = false
                waitForJobPageLoad()
            }, 3000)
        } else {
            Log.e(TAG, "Max retries reached")
            isProcessing = false
            shouldAutoApply = false
            retryCount = 0
        }
    }
}

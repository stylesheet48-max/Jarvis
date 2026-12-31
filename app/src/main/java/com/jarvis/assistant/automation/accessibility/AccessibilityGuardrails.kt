package com.jarvis.assistant.automation.accessibility

import android.app.KeyguardManager
import android.content.Context
import android.os.Build
import android.os.PowerManager
import android.text.InputType
import android.view.accessibility.AccessibilityNodeInfo
import android.view.accessibility.AccessibilityWindowInfo

/**
 * Security & privacy guardrails adapted from Joyride's SkydiveWindows / SkydiveEditor.
 * Enforces sensitive-field blocking, system dialog protection, and lock-state checks
 * while maintaining compatibility with Jarvis minSdk 26.
 */
object AccessibilityGuardrails {

    private val BLOCKED_PACKAGES = setOf(
        "com.android.permissioncontroller",
        "com.google.android.permissioncontroller",
        "com.android.packageinstaller",
        "com.google.android.packageinstaller"
    )

    private val SYSTEM_PANEL_IDS = listOf(
        "notification_stack_scroller",
        "qs_panel",
        "quick_settings_panel",
        "volume_panel_expand_view_contents"
    )

    fun isSensitiveInputType(inputType: Int): Boolean {
        val masked = inputType and (InputType.TYPE_MASK_CLASS or InputType.TYPE_MASK_VARIATION)
        return masked == (InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_PASSWORD) ||
            masked == (InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_VISIBLE_PASSWORD) ||
            masked == (InputType.TYPE_CLASS_TEXT or InputType.TYPE_TEXT_VARIATION_WEB_PASSWORD) ||
            masked == (InputType.TYPE_CLASS_NUMBER or InputType.TYPE_NUMBER_VARIATION_PASSWORD)
    }

    fun isSensitiveNode(node: AccessibilityNodeInfo?): Boolean {
        if (node == null) return false
        if (node.isPassword) return true
        if (isSensitiveInputType(node.inputType)) return true
        if (Build.VERSION.SDK_INT >= 34 && node.isAccessibilityDataSensitive) return true
        return false
    }

    fun isDeviceInteractiveAndUnlocked(context: Context): Boolean {
        val keyguard = context.getSystemService(Context.KEYGUARD_SERVICE) as? KeyguardManager
        val power = context.getSystemService(Context.POWER_SERVICE) as? PowerManager
        if (keyguard?.isKeyguardLocked == true) return false
        if (power != null && !power.isInteractive) return false
        return true
    }

    fun isBlockedPackage(pkg: String): Boolean = pkg in BLOCKED_PACKAGES

    fun isNavigationAllowed(
        windowType: Int,
        pkg: String,
        root: AccessibilityNodeInfo?
    ): Boolean {
        if (pkg.isBlank()) return false
        if (pkg in BLOCKED_PACKAGES) return false
        if (windowType != AccessibilityWindowInfo.TYPE_APPLICATION &&
            windowType != AccessibilityWindowInfo.TYPE_SYSTEM
        ) {
            return false
        }
        return when (pkg) {
            "com.android.systemui" -> root?.let { isSystemNavigationPanel(it) } == true
            else -> windowType == AccessibilityWindowInfo.TYPE_APPLICATION
        }
    }

    private fun isSystemNavigationPanel(root: AccessibilityNodeInfo): Boolean {
        return try {
            for (id in SYSTEM_PANEL_IDS) {
                if (root.findAccessibilityNodeInfosByViewId("com.android.systemui:id/$id").isNotEmpty()) {
                    return true
                }
            }
            // Shallow BFS only near root to detect Compose VolumePanel without expensive tree walk.
            val pending = ArrayDeque<AccessibilityNodeInfo>()
            pending.add(root)
            var remaining = 24
            while (pending.isNotEmpty()) {
                val node = pending.removeFirst()
                if (node.viewIdResourceName == "com.android.systemui:id/VolumePanel") return true
                val limit = minOf(node.childCount, remaining)
                for (i in 0 until limit) {
                    remaining--
                    node.getChild(i)?.let(pending::addLast)
                }
            }
            false
        } catch (_: RuntimeException) {
            false
        }
    }
}

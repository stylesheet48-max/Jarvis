package com.jarvis.assistant.automation.accessibility

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.InputMethod
import android.os.Build
import android.os.Bundle
import android.os.SystemClock
import android.text.InputType
import android.util.Log
import android.view.KeyEvent
import android.view.View
import android.view.accessibility.AccessibilityNodeInfo
import android.view.inputmethod.EditorInfo
import androidx.annotation.RequiresApi

/**
 * No-clipboard text editor engine adapted from Joyride's SkydiveEditor & LegacyEditor.
 * - On Android 13+ (API 33+): uses AccessibilityService.InputMethod.currentInputConnection.commitText()
 *   so rich-text editors (Samsung Notes, WebViews, chats) accept text without clobbering the clipboard.
 * - On Android 8.0–12L (API 26–32) or when no IME is bound: uses safe ACTION_SET_TEXT + selection edits.
 */
object JarvisImeEditor {
    private const val TAG = "JarvisImeEditor"

    fun isTextInput(inputType: Int): Boolean =
        (inputType and InputType.TYPE_MASK_CLASS) == InputType.TYPE_CLASS_TEXT &&
            !AccessibilityGuardrails.isSensitiveInputType(inputType)

    /**
     * Commits text directly via Android 13+ Accessibility InputMethod without touching the clipboard.
     * Returns true ONLY if the commit was actually dispatched to a verified, non-sensitive target.
     */
    fun commitTextNoClipboard(
        service: AccessibilityService,
        expectedPackage: String?,
        text: String,
        replaceExisting: Boolean = false
    ): Boolean {
        if (text.isEmpty() || text.length > 8192) return false
        if (Build.VERSION.SDK_INT < 33) return false
        return commitViaInputMethodApi33(service, expectedPackage, text, replaceExisting)
    }

    @RequiresApi(33)
    private fun commitViaInputMethodApi33(
        service: AccessibilityService,
        expectedPackage: String?,
        text: String,
        replaceExisting: Boolean
    ): Boolean {
        return try {
            val ime: InputMethod = service.inputMethod ?: return false
            val info: EditorInfo = ime.currentInputEditorInfo ?: return false
            if (!ime.currentInputStarted) return false
            if (AccessibilityGuardrails.isSensitiveInputType(info.inputType)) {
                Log.w(TAG, "Blocked IME commitText on sensitive input field")
                return false
            }
            val pkg = info.packageName.orEmpty()
            if (pkg.isBlank() || AccessibilityGuardrails.isBlockedPackage(pkg)) return false
            if (!expectedPackage.isNullOrBlank() && pkg != expectedPackage) return false
            val connection = ime.currentInputConnection ?: return false
            if (replaceExisting) {
                connection.performContextMenuAction(android.R.id.selectAll)
            }
            connection.commitText(text, 1, null)
            Log.i(TAG, "Committed text directly via IME (no clipboard, length=${text.length}, pkg=$pkg)")
            true
        } catch (e: Exception) {
            Log.w(TAG, "IME commitText failed: ${e.message}")
            false
        }
    }

    /**
     * Safe keyboard/editor navigation (Tab never activates Send/Go/Done).
     */
    fun sendEditorKey(
        service: AccessibilityService,
        focusedNode: AccessibilityNodeInfo?,
        chord: String
    ): Boolean {
        val normalized = chord.lowercase()
        if (Build.VERSION.SDK_INT >= 33) {
            val handled = sendKeyApi33(service, focusedNode, normalized)
            if (handled) return true
        }
        return sendKeyLegacy(focusedNode, normalized)
    }

    @RequiresApi(33)
    private fun sendKeyApi33(
        service: AccessibilityService,
        focusedNode: AccessibilityNodeInfo?,
        chord: String
    ): Boolean {
        val ime = service.inputMethod ?: return false
        val info = ime.currentInputEditorInfo ?: return false
        if (!ime.currentInputStarted || AccessibilityGuardrails.isSensitiveInputType(info.inputType)) return false
        val connection = ime.currentInputConnection ?: return false

        if (chord == "ctrl+a") {
            connection.performContextMenuAction(android.R.id.selectAll)
            return true
        }
        if (chord == "tab") {
            val action = info.imeOptions and EditorInfo.IME_MASK_ACTION
            if (action == EditorInfo.IME_ACTION_NEXT || (info.imeOptions and EditorInfo.IME_FLAG_NAVIGATE_NEXT) != 0) {
                connection.performEditorAction(EditorInfo.IME_ACTION_NEXT)
                return true
            }
            return false
        }

        val key = chord.substringAfterLast('+')
        val keyCode = when (key) {
            "backspace" -> KeyEvent.KEYCODE_DEL
            "delete" -> KeyEvent.KEYCODE_FORWARD_DEL
            "left" -> KeyEvent.KEYCODE_DPAD_LEFT
            "right" -> KeyEvent.KEYCODE_DPAD_RIGHT
            "up" -> KeyEvent.KEYCODE_DPAD_UP
            "down" -> KeyEvent.KEYCODE_DPAD_DOWN
            "home" -> KeyEvent.KEYCODE_MOVE_HOME
            "end" -> KeyEvent.KEYCODE_MOVE_END
            "enter", "return" -> {
                val action = info.imeOptions and EditorInfo.IME_MASK_ACTION
                if ((info.imeOptions and EditorInfo.IME_FLAG_NO_ENTER_ACTION) == 0 &&
                    (action == EditorInfo.IME_ACTION_NEXT || action == EditorInfo.IME_ACTION_PREVIOUS)
                ) {
                    connection.performEditorAction(action)
                    return true
                }
                if (focusedNode != null && AccessibilityGuardrails.isSensitiveNode(focusedNode)) return false
                KeyEvent.KEYCODE_ENTER
            }
            else -> return false
        }
        val meta = (if ("ctrl+" in chord) KeyEvent.META_CTRL_ON else 0) or
            (if ("shift+" in chord) KeyEvent.META_SHIFT_ON else 0)
        val now = SystemClock.uptimeMillis()
        connection.sendKeyEvent(KeyEvent(now, now, KeyEvent.ACTION_DOWN, keyCode, 0, meta))
        connection.sendKeyEvent(KeyEvent(now, now, KeyEvent.ACTION_UP, keyCode, 0, meta))
        return true
    }

    private fun sendKeyLegacy(node: AccessibilityNodeInfo?, chord: String): Boolean {
        if (node == null || AccessibilityGuardrails.isSensitiveNode(node)) return false
        val existing = if (Build.VERSION.SDK_INT >= 26 && node.isShowingHintText) "" else node.text?.toString().orEmpty()
        val start = minOf(node.textSelectionStart, node.textSelectionEnd).coerceIn(0, existing.length)
        val end = maxOf(node.textSelectionStart, node.textSelectionEnd).coerceIn(start, existing.length)

        return when (chord) {
            "ctrl+a" -> existing.isNotEmpty() && node.selectRange(0, existing.length)
            "tab" -> {
                val next = node.focusSearch(View.FOCUS_FORWARD) ?: return false
                if (!next.isVisibleToUser || !next.isEnabled || !next.isEditable ||
                    AccessibilityGuardrails.isSensitiveNode(next)
                ) return false
                next.performAction(AccessibilityNodeInfo.ACTION_FOCUS)
            }
            "backspace" -> {
                val from = if (start == end && start > 0) existing.offsetByCodePoints(start, -1) else start
                if (from == end) return false
                node.replaceTextAndCursor(existing.removeRange(from, end), from)
            }
            "delete" -> {
                val to = if (start == end && end < existing.length) existing.offsetByCodePoints(end, 1) else end
                if (start == to) return false
                node.replaceTextAndCursor(existing.removeRange(start, to), start)
            }
            "home" -> node.selectRange(0, 0)
            "end" -> node.selectRange(existing.length, existing.length)
            "left" -> {
                val c = if (start != end || start == 0) start else existing.offsetByCodePoints(start, -1)
                node.selectRange(c, c)
            }
            "right" -> {
                val c = if (start != end || end == existing.length) end else existing.offsetByCodePoints(end, 1)
                node.selectRange(c, c)
            }
            else -> false
        }
    }

    private fun AccessibilityNodeInfo.selectRange(start: Int, end: Int): Boolean {
        return performAction(AccessibilityNodeInfo.ACTION_SET_SELECTION, Bundle().apply {
            putInt(AccessibilityNodeInfo.ACTION_ARGUMENT_SELECTION_START_INT, start)
            putInt(AccessibilityNodeInfo.ACTION_ARGUMENT_SELECTION_END_INT, end)
        })
    }

    private fun AccessibilityNodeInfo.replaceTextAndCursor(value: String, cursor: Int): Boolean {
        val ok = performAction(AccessibilityNodeInfo.ACTION_SET_TEXT, Bundle().apply {
            putCharSequence(AccessibilityNodeInfo.ACTION_ARGUMENT_SET_TEXT_CHARSEQUENCE, value)
        })
        if (ok) selectRange(cursor, cursor)
        return ok
    }
}

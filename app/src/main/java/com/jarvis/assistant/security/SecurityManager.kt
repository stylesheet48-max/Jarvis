package com.jarvis.assistant.security

import android.app.AlertDialog
import android.content.Context
import com.jarvis.assistant.BuildConfig
import kotlin.system.exitProcess

/**
 * JARVIS ASSISTANT — SECURITY MODULE
 * Developer       : Mahesh Sir (@_mahesh_356)
 * Copyright © 2026: Mahesh Sir. All Rights Reserved.
 * GitHub          : https://github.com/stylesheet48-max/Jarvis
 */
object SecurityManager {

    val DEVELOPER_NAME: String get() = BuildConfig.DEVELOPER_NAME
    val COPYRIGHT_NOTICE: String get() = "Copyright © 2026 ${BuildConfig.COPYRIGHT_OWNER}. All Rights Reserved."
    const val GITHUB_REPO = "https://github.com/stylesheet48-max/Jarvis"
    const val INSTAGRAM_HANDLE = "@_mahesh_356"

    private const val EXPECTED_PACKAGE = "com.jarvis.assistant"

    fun verify(context: Context) {
        checkPackageName(context)
        if (!AppIdentityVerifier.isTrustedRelease(context)) {
            showTamperAlert(
                context,
                "Publisher Verification Failed",
                "This JARVIS build does not match the configured release signing certificate.\n\n" +
                    "Download the official APK from:\n$GITHUB_REPO"
            )
        }
    }

    private fun checkPackageName(context: Context) {
        if (context.packageName != EXPECTED_PACKAGE) {
            showTamperAlert(
                context,
                "Clone Detected",
                "This is an unauthorised clone of the JARVIS app by $DEVELOPER_NAME.\n\n" +
                "Original: $EXPECTED_PACKAGE\n" +
                "Found   : ${context.packageName}\n\n" +
                "The app will now close. Please download the official version from:\n$GITHUB_REPO"
            )
        }
    }

    private fun showTamperAlert(context: Context, title: String, message: String) {
        try {
            AlertDialog.Builder(context)
                .setTitle("⚠️ $title")
                .setMessage(message)
                .setCancelable(false)
                .setPositiveButton("OK") { _, _ -> exitProcess(1) }
                .show()
        } catch (_: Exception) {
            exitProcess(1)
        }
    }
}

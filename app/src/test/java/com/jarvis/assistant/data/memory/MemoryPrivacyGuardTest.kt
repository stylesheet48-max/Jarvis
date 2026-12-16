package com.jarvis.assistant.data.memory

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class MemoryPrivacyGuardTest {
    @Test
    fun blocksCredentialLabelsAndTokenShapes() {
        listOf(
            "remember my password is abc123",
            "my UPI PIN is 123456",
            "the OTP is 482913",
            "save this API key: AIza123456789012345678901234567890123",
            "Bearer abcdefghijklmnopqrstuvwxyz123456"
        ).forEach { assertTrue(MemoryPrivacyGuard.containsSensitiveCredential(it)) }
    }

    @Test
    fun allowsOrdinaryPreferencesAndReminders() {
        listOf(
            "my favorite song is Midnight City",
            "remember I prefer Kannada responses",
            "remind me to call my brother tomorrow"
        ).forEach { assertFalse(MemoryPrivacyGuard.containsSensitiveCredential(it)) }
    }
}

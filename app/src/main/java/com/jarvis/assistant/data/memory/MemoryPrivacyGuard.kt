package com.jarvis.assistant.data.memory

/**
 * Prevents credential-like material from entering long-term memory.
 * This is deliberately conservative: users can still store ordinary personal preferences,
 * but secrets such as passwords, authentication codes, API keys, and payment credentials
 * are never persisted by the memory-learning path.
 */
internal object MemoryPrivacyGuard {
    private val credentialLabels = Regex(
        """(?i)\b(password|passcode|pin|otp|one[- ]time[- ](?:password|code)|verification code|api[-_ ]?key|access[-_ ]token|refresh[-_ ]token|secret[-_ ]key|cvv|cvc|upi pin|card number|credit card|debit card|recovery code)\b"""
    )
    private val tokenShapes = listOf(
        Regex("""\bAIza[0-9A-Za-z_-]{30,}\b"""),
        Regex("""\bsk-[A-Za-z0-9_-]{20,}\b"""),
        Regex("""(?i)\bbearer\s+[A-Za-z0-9._~+/-]{20,}""")
    )

    fun containsSensitiveCredential(text: String): Boolean =
        credentialLabels.containsMatchIn(text) || tokenShapes.any { it.containsMatchIn(text) }
}

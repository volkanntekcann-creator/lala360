package com.lala360.app

/**
 * Memory synchronization is a separate permission from using saved notes in AI context.
 * This policy is deliberately fail-closed and does not perform network or storage work.
 */
internal enum class MemorySyncDecision {
    ALLOW,
    SIGN_IN_REQUIRED,
    CONSENT_REQUIRED,
    ACCOUNT_BINDING_REQUIRED,
    ACCOUNT_MISMATCH
}

internal fun evaluateMemorySyncDecision(
    sessionUserId: String?,
    boundAccountUserId: String?,
    syncConsentEnabled: Boolean
): MemorySyncDecision {
    val activeUserId = sessionUserId?.trim().orEmpty()
    if (activeUserId.isBlank()) return MemorySyncDecision.SIGN_IN_REQUIRED
    if (!syncConsentEnabled) return MemorySyncDecision.CONSENT_REQUIRED

    val boundUserId = boundAccountUserId?.trim().orEmpty()
    if (boundUserId.isBlank()) return MemorySyncDecision.ACCOUNT_BINDING_REQUIRED
    if (boundUserId != activeUserId) return MemorySyncDecision.ACCOUNT_MISMATCH

    return MemorySyncDecision.ALLOW
}

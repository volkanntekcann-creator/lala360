package com.lala360.app

import org.junit.Assert.assertEquals
import org.junit.Test

class MemorySyncPolicyTest {
    @Test fun signedOutNeverSyncs() {
        assertEquals(MemorySyncDecision.SIGN_IN_REQUIRED, evaluateMemorySyncDecision(null, "google:user-a", true))
    }

    @Test fun missingConsentNeverSyncs() {
        assertEquals(MemorySyncDecision.CONSENT_REQUIRED, evaluateMemorySyncDecision("google:user-a", "google:user-a", false))
    }

    @Test fun unboundLocalMemoriesRequireExplicitAccountBinding() {
        assertEquals(MemorySyncDecision.ACCOUNT_BINDING_REQUIRED, evaluateMemorySyncDecision("google:user-a", null, true))
    }

    @Test fun anotherGoogleAccountCannotSyncBoundMemories() {
        assertEquals(MemorySyncDecision.ACCOUNT_MISMATCH, evaluateMemorySyncDecision("google:user-b", "google:user-a", true))
    }

    @Test fun syncRequiresConsentAndExactAccountMatch() {
        assertEquals(MemorySyncDecision.ALLOW, evaluateMemorySyncDecision(" google:user-a ", "google:user-a", true))
    }

    @Test fun blankAccountIdentifiersFailClosed() {
        assertEquals(MemorySyncDecision.SIGN_IN_REQUIRED, evaluateMemorySyncDecision("  ", "google:user-a", true))
        assertEquals(MemorySyncDecision.ACCOUNT_BINDING_REQUIRED, evaluateMemorySyncDecision("google:user-a", "  ", true))
    }

    @Test fun caseDifferencesDoNotSilentlyMergeAccounts() {
        assertEquals(MemorySyncDecision.ACCOUNT_MISMATCH, evaluateMemorySyncDecision("Google:User-A", "google:user-a", true))
    }
}

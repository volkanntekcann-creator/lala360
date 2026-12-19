package com.lala360.app

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class AuthSessionTest {
    @Test
    fun accessTokenIsFreshOutsideRefreshSafetyWindow() {
        val session = AuthSession("access", "refresh", 1_060L, "user")
        assertTrue(session.hasFreshAccessToken(nowEpochSeconds = 1_000L))
    }

    @Test
    fun accessTokenRefreshesInsideSixtySecondSafetyWindow() {
        val session = AuthSession("access", "refresh", 1_060L, "user")
        assertFalse(session.hasFreshAccessToken(nowEpochSeconds = 1_000L, safetyWindowSeconds = 60L))
    }

    @Test
    fun accessTokenIsExpiredAfterItsExpiry() {
        val session = AuthSession("access", "refresh", 1_000L, "user")
        assertFalse(session.hasFreshAccessToken(nowEpochSeconds = 1_001L))
    }
}

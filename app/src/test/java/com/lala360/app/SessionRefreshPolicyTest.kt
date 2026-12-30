package com.lala360.app

import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class SessionRefreshPolicyTest {
    private val now = 1_900_000_000L

    private fun session(
        accessToken: String = "access-old",
        refreshToken: String = "refresh-old",
        expiresAt: Long = now + 600
    ) = LalaSession(
        accessToken = accessToken,
        refreshToken = refreshToken,
        userId = "user-1",
        accessExpiresAtEpochSeconds = expiresAt,
        refreshExpiresAtEpochSeconds = now + 86_400
    )

    private fun refreshed() = session(
        accessToken = "access-new",
        refreshToken = "refresh-new",
        expiresAt = now + 600
    )

    @Test
    fun proactivelyRefreshesInsideFortyFiveSecondWindowAndPersistsBeforeRequest() = runBlocking {
        var refreshCalls = 0
        var persisted = false
        var requestToken = ""

        val policy = SessionRefreshPolicy(
            nowEpochSeconds = { now },
            refreshSession = {
                refreshCalls++
                assertEquals("refresh-old", it.refreshToken)
                refreshed()
            },
            persistSession = {
                persisted = true
                it == refreshed()
            }
        )

        val (reply, resultSession) = policy.execute(session(expiresAt = now + 45)) { token ->
            assertTrue(persisted)
            requestToken = token
            LalaReply("ok", MEMORY_SOURCE_NONE)
        }

        assertEquals(1, refreshCalls)
        assertEquals("access-new", requestToken)
        assertEquals("ok", reply.text)
        assertEquals(refreshed(), resultSession)
    }

    @Test
    fun doesNotRefreshWhenAccessTokenHasMoreThanFortyFiveSeconds() = runBlocking {
        var refreshCalls = 0
        var requestToken = ""

        val policy = SessionRefreshPolicy(
            nowEpochSeconds = { now },
            refreshSession = { refreshCalls++; refreshed() },
            persistSession = { true }
        )

        val (_, resultSession) = policy.execute(session(expiresAt = now + 46)) { token ->
            requestToken = token
            LalaReply("ok", MEMORY_SOURCE_NONE)
        }

        assertEquals(0, refreshCalls)
        assertEquals("access-old", requestToken)
        assertEquals(session(expiresAt = now + 46), resultSession)
    }

    @Test
    fun retriesOnceAfterUnauthorizedAndPersistsRotatedSession() = runBlocking {
        var refreshCalls = 0
        var persisted = false
        val requestTokens = mutableListOf<String>()

        val policy = SessionRefreshPolicy(
            nowEpochSeconds = { now },
            refreshSession = { refreshCalls++; refreshed() },
            persistSession = { persisted = true; it == refreshed() }
        )

        val (reply, resultSession) = policy.execute(session()) { token ->
            requestTokens += token
            if (requestTokens.size == 1) throw GatewayHttpException(401, "AUTH_INVALID")
            assertTrue(persisted)
            LalaReply("retried", MEMORY_SOURCE_NONE)
        }

        assertEquals(listOf("access-old", "access-new"), requestTokens)
        assertEquals(1, refreshCalls)
        assertEquals("retried", reply.text)
        assertEquals(refreshed(), resultSession)
    }

    @Test
    fun doesNotRetryOrRefreshForNonUnauthorizedHttpErrors() = runBlocking {
        var refreshCalls = 0
        var requestCalls = 0
        val policy = SessionRefreshPolicy(
            nowEpochSeconds = { now },
            refreshSession = { refreshCalls++; refreshed() },
            persistSession = { true }
        )

        try {
            policy.execute(session()) {
                requestCalls++
                throw GatewayHttpException(503, "SERVICE_UNAVAILABLE")
            }
            throw AssertionError("Expected HTTP 503 to propagate")
        } catch (error: GatewayHttpException) {
            assertEquals(503, error.statusCode)
        }

        assertEquals(1, requestCalls)
        assertEquals(0, refreshCalls)
    }

    @Test
    fun doesNotRetryMoreThanOnceWhenRefreshedTokenIsAlsoUnauthorized() = runBlocking {
        var refreshCalls = 0
        var requestCalls = 0
        val policy = SessionRefreshPolicy(
            nowEpochSeconds = { now },
            refreshSession = { refreshCalls++; refreshed() },
            persistSession = { true }
        )

        try {
            policy.execute(session()) {
                requestCalls++
                throw GatewayHttpException(401, "AUTH_INVALID")
            }
            throw AssertionError("Expected second HTTP 401 to propagate")
        } catch (error: GatewayHttpException) {
            assertEquals(401, error.statusCode)
        }

        assertEquals(2, requestCalls)
        assertEquals(1, refreshCalls)
    }

    @Test
    fun failsClosedWhenRotatedSessionCannotBePersisted() = runBlocking {
        var requestCalls = 0
        val policy = SessionRefreshPolicy(
            nowEpochSeconds = { now },
            refreshSession = { refreshed() },
            persistSession = { false }
        )

        try {
            policy.execute(session(expiresAt = now + 10)) {
                requestCalls++
                LalaReply("should not be sent", MEMORY_SOURCE_NONE)
            }
            throw AssertionError("Expected persistence failure")
        } catch (error: IllegalStateException) {
            assertTrue(error.message.orEmpty().contains("güvenli alana"))
        }

        assertEquals(0, requestCalls)
    }

    @Test
    fun propagatesRefreshFailureWithoutSendingChatRequest() = runBlocking {
        var requestCalls = 0
        val policy = SessionRefreshPolicy(
            nowEpochSeconds = { now },
            refreshSession = { throw IllegalStateException("refresh rejected") },
            persistSession = { true }
        )

        try {
            policy.execute(session(expiresAt = now + 10)) {
                requestCalls++
                LalaReply("should not be sent", MEMORY_SOURCE_NONE)
            }
            throw AssertionError("Expected refresh failure")
        } catch (error: IllegalStateException) {
            assertEquals("refresh rejected", error.message)
        }

        assertEquals(0, requestCalls)
    }
}

package com.lala360.app

/**
 * Keeps access-token refresh decisions deterministic and independently testable.
 * A refresh is attempted before expiry (45-second safety window), or once after
 * an authenticated request receives HTTP 401. A rotated session is persisted
 * before any request is sent with its new access token.
 */
internal class SessionRefreshPolicy(
    private val nowEpochSeconds: () -> Long,
    private val refreshSession: suspend (LalaSession) -> LalaSession,
    private val persistSession: (LalaSession) -> Boolean
) {
    suspend fun execute(
        initialSession: LalaSession,
        request: suspend (accessToken: String) -> LalaReply
    ): Pair<LalaReply, LalaSession> {
        var activeSession = initialSession
        if (activeSession.accessExpiresAtEpochSeconds <= nowEpochSeconds() + REFRESH_WINDOW_SECONDS) {
            activeSession = rotate(activeSession)
        }

        return try {
            request(activeSession.accessToken) to activeSession
        } catch (error: GatewayHttpException) {
            if (error.statusCode != 401) throw error
            activeSession = rotate(activeSession)
            request(activeSession.accessToken) to activeSession
        }
    }

    private suspend fun rotate(session: LalaSession): LalaSession {
        val refreshed = refreshSession(session)
        check(persistSession(refreshed)) {
            "Yenilenen oturum güvenli alana kaydedilemedi; güvenlik için sohbet durduruldu."
        }
        return refreshed
    }

    private companion object {
        const val REFRESH_WINDOW_SECONDS = 45L
    }
}

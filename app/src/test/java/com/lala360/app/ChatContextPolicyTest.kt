package com.lala360.app

import org.junit.Assert.assertEquals
import org.junit.Test

class ChatContextPolicyTest {
    @Test
    fun excludesAllTurnsThatPredateMemoryDeletion() {
        val history = listOf("old user fact", "old assistant reply", "new user message")
        assertEquals(
            listOf("new user message"),
            historyAfterMemoryForget(history, 2)
        )
    }

    @Test
    fun preservesAllTurnsWhenNoMemoryHasBeenDeleted() {
        val history = listOf("hello", "hi")
        assertEquals(history, historyAfterMemoryForget(history, 0))
    }

    @Test
    fun clampsBoundaryBeyondHistorySize() {
        val history = listOf("forgotten")
        assertEquals(emptyList<String>(), historyAfterMemoryForget(history, 99))
    }

    @Test
    fun clampsNegativeBoundaryToStart() {
        val history = listOf("hello")
        assertEquals(history, historyAfterMemoryForget(history, -1))
    }
}

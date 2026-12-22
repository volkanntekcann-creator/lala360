package com.lala360.app

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class MemoryItemTest {
    @Test
    fun legacyRecordsReceiveStableUniqueIdsAndRoundTrip() {
        val legacy = """[
            {"title":"Renk","detail":"Mavi"},
            {"title":"Yemek","detail":"Mantı"}
        ]"""

        val decoded = decodeMemories(legacy)

        assertTrue(decoded.requiresRewrite)
        assertTrue(decoded.isValid)
        assertEquals(2, decoded.items.size)
        assertNotEquals(decoded.items[0].id, decoded.items[1].id)

        val reloaded = decodeMemories(encodeMemories(decoded.items))
        assertFalse(reloaded.requiresRewrite)
        assertEquals(decoded.items, reloaded.items)
    }

    @Test
    fun existingIdsArePreserved() {
        val stored = """[{"id":"memory-123","title":"Renk","detail":"Mavi"}]"""

        val decoded = decodeMemories(stored)

        assertFalse(decoded.requiresRewrite)
        assertTrue(decoded.isValid)
        assertEquals("memory-123", decoded.items.single().id)
    }

    @Test
    fun malformedStorageIsNotMarkedForDestructiveRewrite() {
        val decoded = decodeMemories("{not-json")

        assertTrue(decoded.items.isEmpty())
        assertFalse(decoded.requiresRewrite)
        assertFalse(decoded.isValid)
    }
}

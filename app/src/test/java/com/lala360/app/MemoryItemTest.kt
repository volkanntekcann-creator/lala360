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
    @Test
    fun ownerIdentityRoundTripsAndLegacyRecordsStayUnowned() {
        val oldFormat = decodeMemories("""[{"id":"old","title":"Eski","detail":"Yerel"}]""")
        assertTrue(oldFormat.isValid)
        assertEquals("", oldFormat.items.single().ownerUserId)

        val owned = MemoryItem("Yeni", "Bulut notu", "memory-owned", "account-123")
        val decoded = decodeMemories(encodeMemories(listOf(owned)))
        assertTrue(decoded.isValid)
        assertEquals("account-123", decoded.items.single().ownerUserId)
        assertEquals(owned, decoded.items.single())
    }

    @Test
    fun nullOwnerFieldDoesNotBreakLegacyMemoryDecode() {
        val decoded = decodeMemories("""[{"id":"m1","title":"Başlık","detail":"Detay","ownerUserId":null}]""")
        assertTrue(decoded.isValid)
        assertEquals("", decoded.items.single().ownerUserId)
    }

}

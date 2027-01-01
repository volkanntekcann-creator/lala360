package com.lala360.app

import android.content.SharedPreferences
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SharedPreferencesMemorySyncStoreTest {
    private class InMemorySharedPreferences(
        initialValues: Map<String, Any?> = emptyMap(),
        var commitSucceeds: Boolean = true
    ) : SharedPreferences {
        private val values = initialValues.toMutableMap()

        override fun getAll(): MutableMap<String, *> = values.toMutableMap()
        override fun getString(key: String, defValue: String?): String? =
            values[key] as? String ?: defValue

        @Suppress("UNCHECKED_CAST")
        override fun getStringSet(key: String, defValues: MutableSet<String>?): MutableSet<String>? =
            (values[key] as? Set<String>)?.toMutableSet() ?: defValues

        override fun getInt(key: String, defValue: Int): Int = values[key] as? Int ?: defValue
        override fun getLong(key: String, defValue: Long): Long = values[key] as? Long ?: defValue
        override fun getFloat(key: String, defValue: Float): Float = values[key] as? Float ?: defValue
        override fun getBoolean(key: String, defValue: Boolean): Boolean = values[key] as? Boolean ?: defValue
        override fun contains(key: String): Boolean = values.containsKey(key)
        override fun edit(): SharedPreferences.Editor = MemoryEditor()
        override fun registerOnSharedPreferenceChangeListener(listener: SharedPreferences.OnSharedPreferenceChangeListener) = Unit
        override fun unregisterOnSharedPreferenceChangeListener(listener: SharedPreferences.OnSharedPreferenceChangeListener) = Unit

        private inner class MemoryEditor : SharedPreferences.Editor {
            private val updates = mutableMapOf<String, Any?>()
            private val removals = mutableSetOf<String>()
            private var clearAll = false

            override fun putString(key: String, value: String?): SharedPreferences.Editor = update(key, value)
            override fun putStringSet(key: String, values: MutableSet<String>?): SharedPreferences.Editor =
                update(key, values?.toMutableSet())
            override fun putInt(key: String, value: Int): SharedPreferences.Editor = update(key, value)
            override fun putLong(key: String, value: Long): SharedPreferences.Editor = update(key, value)
            override fun putFloat(key: String, value: Float): SharedPreferences.Editor = update(key, value)
            override fun putBoolean(key: String, value: Boolean): SharedPreferences.Editor = update(key, value)

            override fun remove(key: String): SharedPreferences.Editor {
                updates.remove(key)
                removals.add(key)
                return this
            }

            override fun clear(): SharedPreferences.Editor {
                clearAll = true
                return this
            }

            override fun commit(): Boolean {
                if (!commitSucceeds) return false
                if (clearAll) values.clear()
                removals.forEach(values::remove)
                updates.forEach { (key, value) ->
                    if (value == null) values.remove(key) else values[key] = value
                }
                return true
            }

            override fun apply() {
                commit()
            }

            private fun update(key: String, value: Any?): SharedPreferences.Editor {
                removals.remove(key)
                updates[key] = value
                return this
            }
        }
    }

    private fun entry(
        memoryId: String,
        operationId: String,
        operation: MemoryMutationType = MemoryMutationType.UPSERT
    ) = MemoryOutboxEntry(
        operationId = operationId,
        memoryId = memoryId,
        operation = operation,
        title = if (operation == MemoryMutationType.DELETE) "" else "Synthetic title",
        detail = if (operation == MemoryMutationType.DELETE) "" else "Synthetic detail",
        createdAtMillis = 1L
    )

    private fun store(preferences: SharedPreferences) = SharedPreferencesMemorySyncStore(
        preferences = preferences,
        loadLocalMemories = {
            decodeMemories(preferences.getString("saved_memories", "[]")).items
        },
        encodeLocalMemories = ::encodeMemories
    )

    @Test fun acknowledgementRemovesOnlyExactOperationIdsFromPersistedQueue() {
        val acknowledged = entry("memory-a", "ack-op")
        val pending = entry("memory-b", "keep-op", MemoryMutationType.DELETE)
        val preferences = InMemorySharedPreferences(
            mapOf("memory_outbox" to encodeMemoryOutbox(listOf(acknowledged, pending)))
        )

        assertTrue(store(preferences).acknowledgeOutbox(listOf("ack-op")))

        val remaining = decodeMemoryOutbox(preferences.getString("memory_outbox", null)).entries
        assertEquals(listOf("keep-op"), remaining.map { it.operationId })
        assertEquals(MemoryMutationType.DELETE, remaining.single().operation)
    }

    @Test fun invalidOutboxIsRejectedWithoutChangingPersistedValue() {
        val malformed = "{not-json"
        val preferences = InMemorySharedPreferences(mapOf("memory_outbox" to malformed))

        assertFalse(store(preferences).acknowledgeOutbox(listOf("ack-op")))
        assertEquals(malformed, preferences.getString("memory_outbox", null))
    }

    @Test fun remoteMergeUsesLatestPersistedLocalMemoriesAndKeepsLocalDuplicate() {
        val local = MemoryItem("Latest local", "Updated locally", "shared-id")
        val remoteDuplicate = MemoryItem("Stale remote", "Older copy", "shared-id")
        val remoteOnly = MemoryItem("Remote only", "Server record", "remote-id")
        val preferences = InMemorySharedPreferences(
            mapOf("saved_memories" to encodeMemories(listOf(local)))
        )

        val merged = store(preferences).mergeRemoteMemories(listOf(remoteDuplicate, remoteOnly))

        assertEquals(listOf(local, remoteOnly), merged)
        assertEquals(listOf(local, remoteOnly), decodeMemories(
            preferences.getString("saved_memories", null)
        ).items)
    }

    @Test fun failedAcknowledgementCommitReturnsFalseAndPreservesQueue() {
        val queue = encodeMemoryOutbox(listOf(entry("memory-a", "ack-op")))
        val preferences = InMemorySharedPreferences(
            mapOf("memory_outbox" to queue),
            commitSucceeds = false
        )

        assertFalse(store(preferences).acknowledgeOutbox(listOf("ack-op")))
        assertEquals(queue, preferences.getString("memory_outbox", null))
    }

    @Test fun failedRemoteMergeCommitReturnsNullAndPreservesLocalMemories() {
        val local = MemoryItem("Local", "Must remain", "local-id")
        val remote = MemoryItem("Remote", "Not persisted", "remote-id")
        val original = encodeMemories(listOf(local))
        val preferences = InMemorySharedPreferences(
            mapOf("saved_memories" to original),
            commitSucceeds = false
        )

        assertNull(store(preferences).mergeRemoteMemories(listOf(remote)))
        assertEquals(original, preferences.getString("saved_memories", null))
    }
}

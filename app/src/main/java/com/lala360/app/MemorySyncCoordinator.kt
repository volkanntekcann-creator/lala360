package com.lala360.app

import android.content.SharedPreferences
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

/**
 * Narrow persistence boundary for the memory-sync orchestration.
 * Implementations must make writes durable before returning true.
 */
internal interface MemorySyncStore {
    fun boundUserId(): String?
    fun readOutbox(): String?
    /** Atomically removes only acknowledged operation IDs from the latest durable queue. */
    fun acknowledgeOutbox(operationIds: List<String>): Boolean
    fun readLocalMemories(): List<MemoryItem>
    fun writeLocalMemories(memories: List<MemoryItem>): Boolean
}

internal class SharedPreferencesMemorySyncStore(
    private val preferences: SharedPreferences,
    private val loadLocalMemories: () -> List<MemoryItem>,
    private val encodeLocalMemories: (List<MemoryItem>) -> String
) : MemorySyncStore {
    override fun boundUserId(): String? = preferences.getString("auth_bound_user_id", null)

    override fun readOutbox(): String? = preferences.getString("memory_outbox", "[]")

    override fun acknowledgeOutbox(operationIds: List<String>): Boolean = synchronized(preferences) {
        val current = decodeMemoryOutbox(preferences.getString("memory_outbox", "[]"))
        if (!current.isValid) return@synchronized false
        val remaining = operationIds.fold(current.entries) { entries, operationId ->
            acknowledgeMemoryMutation(entries, operationId)
        }
        preferences.edit().putString("memory_outbox", encodeMemoryOutbox(remaining)).commit()
    }

    override fun readLocalMemories(): List<MemoryItem> = loadLocalMemories()

    override fun writeLocalMemories(memories: List<MemoryItem>): Boolean =
        preferences.edit().putString("saved_memories", encodeLocalMemories(memories)).commit()
}

internal class MemorySyncCoordinator(
    private val store: MemorySyncStore,
    private val apiBaseUrl: String,
    private val apiFactory: (String) -> AuthApi,
    private val mutex: Mutex = Mutex()
) {
    suspend fun sync(
        session: AuthSession,
        includeUploads: Boolean,
        fetchRemote: Boolean
    ): List<MemoryItem>? = mutex.withLock {
        check(store.boundUserId() == session.userId) {
            "Bu telefondaki yerel veriler farklı bir Google hesabına bağlı."
        }
        val decoded = decodeMemoryOutbox(store.readOutbox())
        check(decoded.isValid) { "Hafıza işlem kuyruğu okunamadı; kayıtlar korunuyor." }
        val pending = pendingMemoryMutations(decoded.entries, includeUploads)
        if (pending.isNotEmpty()) {
            val acknowledged = withContext(Dispatchers.IO) {
                apiFactory(apiBaseUrl).syncOutbox(session.accessToken, pending)
            }
            // The store serializes this read-modify-write with local enqueue operations.
            // This closes the race between reading the latest queue and committing its ack.
            check(store.acknowledgeOutbox(acknowledged)) {
                "Hafıza işlem kuyruğu güncellenemedi."
            }
        }
        if (!fetchRemote) return@withLock null

        val remote = withContext(Dispatchers.IO) {
            apiFactory(apiBaseUrl).listMemories(session.accessToken)
        }
        val local = store.readLocalMemories()
        val merged = (local + remote).distinctBy { it.id }
        check(store.writeLocalMemories(merged)) {
            "Eşitlenen hafıza kayıtları telefona kaydedilemedi."
        }
        merged
    }
}

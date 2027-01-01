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
    /** Atomically merges remote records with the latest local snapshot. */
    fun mergeRemoteMemories(remote: List<MemoryItem>): List<MemoryItem>?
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

    override fun mergeRemoteMemories(remote: List<MemoryItem>): List<MemoryItem>? =
        synchronized(preferences) {
            val local = loadLocalMemories()
            val merged = (local + remote).distinctBy { it.id }
            if (!preferences.edit()
                    .putString("saved_memories", encodeLocalMemories(merged))
                    .commit()
            ) return@synchronized null
            merged
        }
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
            check(store.acknowledgeOutbox(acknowledged)) {
                "Hafıza işlem kuyruğu güncellenemedi."
            }
        }
        if (!fetchRemote) return@withLock null

        val remote = withContext(Dispatchers.IO) {
            apiFactory(apiBaseUrl).listMemories(session.accessToken)
        }
        val merged = store.mergeRemoteMemories(remote)
        check(merged != null) {
            "Eşitlenen hafıza kayıtları telefona kaydedilemedi."
        }
        merged
    }
}

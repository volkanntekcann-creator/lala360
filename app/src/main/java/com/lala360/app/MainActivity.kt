package com.lala360.app

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.speech.tts.TextToSpeech
import android.speech.tts.UtteranceProgressListener
import android.widget.Toast
import android.os.Bundle
import android.os.Looper
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.net.HttpURLConnection
import java.net.URL
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.compose.setContent
import androidx.lifecycle.lifecycleScope
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.background
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Bookmark
import androidx.compose.material.icons.filled.ChatBubble
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.VolumeUp
import androidx.compose.material.icons.filled.VolumeOff
import androidx.compose.material.icons.filled.Send
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import org.json.JSONArray
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.util.UUID

private const val PREFS = "lala360_local_data"
private const val CHAT = "chat_messages"
private const val MEMORY = "saved_memories"
private const val MEMORY_OUTBOX = "memory_outbox"
private const val GATEWAY_URL = "gateway_url"
private const val MEMORY_TRANSFER_ENABLED = "memory_transfer_enabled"
private const val MEMORY_CONSENT_REVOKE_PENDING_USER = "memory_consent_revoke_pending_user"
private val memoryOutboxSyncMutex = Mutex()

class MainActivity : ComponentActivity() {
    private var speechOutput: TextToSpeech? = null
    private var speechPlaying by mutableStateOf(false)
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        speechOutput = TextToSpeech(this) { status ->
            if (status == TextToSpeech.SUCCESS) {
                speechOutput?.setLanguage(Locale("tr", "TR"))
                speechOutput?.setSpeechRate(1.0f)
                speechOutput?.setOnUtteranceProgressListener(object : UtteranceProgressListener() {
                    override fun onStart(utteranceId: String?) { runOnUiThread { speechPlaying = true } }
                    override fun onDone(utteranceId: String?) { runOnUiThread { speechPlaying = false } }
                    @Deprecated("Deprecated in Java")
                    override fun onError(utteranceId: String?) { runOnUiThread { speechPlaying = false } }
                    override fun onError(utteranceId: String?, errorCode: Int) { runOnUiThread { speechPlaying = false } }
                })
            }
        }
        val store = getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val tokenVault = TokenVault(SharedPreferencesTokenVaultStore(store), AndroidKeystoreTokenCipher())
        val sessionVault = SessionTokenVault.create(store)
        val initialSession = try {
            sessionVault.load()
        } catch (_: Exception) {
            Toast.makeText(this, "Google oturumu güvenli alandan okunamadı. Yeniden giriş yapman gerekecek.", Toast.LENGTH_LONG).show()
            null
        }
        val initialClientToken = try {
            tokenVault.load().orEmpty()
        } catch (error: Exception) {
            Toast.makeText(this, "Bağlantı anahtarı güvenli alana taşınamadı; eski kayıt korundu. Ayarlardan tekrar deneyebilirsin.", Toast.LENGTH_LONG).show()
            ""
        }
        setContent {
            var messages by remember {
                mutableStateOf<List<ChatMessage>>(
                    loadMessages(store).ifEmpty {
                        listOf(ChatMessage(
                            "Merhaba! Ben Lala. Bu ücretsiz geliştirme sürümünde sohbet geçmişini ve senin eklediğin hafıza notlarını bu telefonda saklayabilirim.",
                            false,
                            MEMORY_SOURCE_NONE
                        ))
                    }
                )
            }
            var memories by remember {
                mutableStateOf<List<MemoryItem>>(loadMemories(store))
            }
            var gatewayUrl by remember { mutableStateOf(store.getString(GATEWAY_URL, "") ?: "") }
            var clientToken by remember { mutableStateOf(initialClientToken) }
            var session by remember { mutableStateOf(initialSession) }
            var isSigningIn by remember { mutableStateOf(false) }
            var signInError by remember { mutableStateOf<String?>(null) }
            var memoryTransferEnabled by remember { mutableStateOf(false) }
            var consentLoading by remember { mutableStateOf(false) }
            var pendingTransferPreview by remember { mutableStateOf<MemoryTransferPreview?>(null) }
            var isSending by remember { mutableStateOf(false) }

            LaunchedEffect(session?.userId, gatewayUrl) {
                pendingTransferPreview = null
                val active = session
                if (active == null || !gatewayUrl.startsWith("https://", ignoreCase = true)) {
                    memoryTransferEnabled = false
                } else {
                    consentLoading = true
                    val pendingRevokeUser = store.getString(MEMORY_CONSENT_REVOKE_PENDING_USER, null)
                    try {
                        val api = AuthenticatedGatewayClient(this@MainActivity, gatewayUrl, BuildConfig.GOOGLE_WEB_CLIENT_ID, sessionVault)
                        if (pendingRevokeUser == active.userId) {
                            api.updateMemoryConsent(false)
                            store.edit().remove(MEMORY_CONSENT_REVOKE_PENDING_USER).apply()
                            memoryTransferEnabled = false
                        } else {
                            val enabled = api.loadMemoryConsent()
                            memoryTransferEnabled = enabled
                            syncPendingMemories(store, api, active.userId, allowUpserts = false)
                        }
                    } catch (error: Exception) {
                        memoryTransferEnabled = false
                        if (error is SessionExpiredException) {
                            sessionVault.clear()
                            session = null
                            signInError = "Google oturumunun süresi doldu. Yeniden giriş yap."
                        }
                    } finally {
                        consentLoading = false
                    }
                }
            }

            LalaApp(
                messages, memories, gatewayUrl, clientToken, memoryTransferEnabled, isSending,
                session?.userId, isSigningIn, signInError, consentLoading, pendingTransferPreview,
                onGoogleSignIn = {
                    when {
                        gatewayUrl.isBlank() -> Toast.makeText(this@MainActivity, "Önce HTTPS Worker adresini kaydet.", Toast.LENGTH_LONG).show()
                        !gatewayUrl.startsWith("https://", ignoreCase = true) -> Toast.makeText(this@MainActivity, "Google girişi için HTTPS adresi gerekli.", Toast.LENGTH_LONG).show()
                        BuildConfig.GOOGLE_WEB_CLIENT_ID.isBlank() -> Toast.makeText(this@MainActivity, "Google girişi bu derlemede yapılandırılmamış.", Toast.LENGTH_LONG).show()
                        !isSigningIn -> {
                            isSigningIn = true
                            lifecycleScope.launch {
                                try {
                                    val newSession = GoogleSessionClient(this@MainActivity, gatewayUrl, BuildConfig.GOOGLE_WEB_CLIENT_ID).signIn()
                                    check(sessionVault.save(newSession)) { "Google oturumu Android Keystore ile güvenli biçimde kaydedilemedi." }
                                    session = newSession
                                    signInError = null
                                    Toast.makeText(this@MainActivity, "Google oturumu açıldı.", Toast.LENGTH_SHORT).show()
                                } catch (_: Exception) {
                                    signInError = "Google girişi tamamlanamadı. Sunucu adresini, Google yapılandırmasını ve ağ bağlantısını kontrol et."
                                } finally {
                                    isSigningIn = false
                                }
                            }
                        }
                    }
                },
                onGoogleSignOut = {
                    val activeSession = session
                    if (activeSession != null && !isSigningIn) {
                        isSigningIn = true
                        lifecycleScope.launch {
                            var remoteRevoked = false
                            try {
                                GoogleSessionClient(this@MainActivity, gatewayUrl, BuildConfig.GOOGLE_WEB_CLIENT_ID).logout(activeSession.refreshToken)
                                remoteRevoked = true
                            } catch (_: Exception) {
                                // Local credentials are still cleared even when the network is unavailable.
                            }
                            val localCleared = sessionVault.clear()
                            if (localCleared) {
                                session = null
                                memoryTransferEnabled = false
                            }
                            Toast.makeText(
                                this@MainActivity,
                                when {
                                    !localCleared -> "Oturum cihazdan temizlenemedi. Tekrar dene."
                                    remoteRevoked -> "Google oturumu kapatıldı."
                                    else -> "Bu cihazdan çıkış yapıldı; sunucu oturumu iptal edilemedi."
                                },
                                Toast.LENGTH_LONG
                            ).show()
                            isSigningIn = false
                        }
                    }
                },
                onSend = { text, fromVoice ->
                    val withUserMessage = messages + ChatMessage(text, true, MEMORY_SOURCE_NONE)
                    messages = withUserMessage
                    store.edit().putString(CHAT, encodeChatMessages(withUserMessage)).apply()
                    speechOutput?.stop()
                    speechPlaying = false
                    isSending = true
                    lifecycleScope.launch {
                        val reply = try {
                            val activeSession = session
                            when {
                                activeSession != null -> AuthenticatedGatewayClient(
                                    this@MainActivity, gatewayUrl, BuildConfig.GOOGLE_WEB_CLIENT_ID, sessionVault
                                ).chat(text, withUserMessage.dropLast(1), memoryTransferEnabled)
                                gatewayUrl.isNotBlank() && clientToken.isNotBlank() -> withContext(Dispatchers.IO) {
                                    requestLalaGateway(
                                        gatewayUrl, clientToken, text, withUserMessage.dropLast(1)
                                    )
                                }
                                else -> localReply(text, memories)
                            }
                        } catch (e: Exception) {
                            if (e is SessionExpiredException) {
                                sessionVault.clear()
                                session = null
                                memoryTransferEnabled = false
                                signInError = "Google oturumunun süresi doldu. Yeniden giriş yap."
                            }
                            LalaReply(
                                if (e is SessionExpiredException) e.message.orEmpty()
                                else "Bağlantı hatası: " + (e.message ?: "Sunucuya ulaşılamadı") + ". Güvenli bağlantı kurulamadı.",
                                MEMORY_SOURCE_NONE
                            )
                        }
                        val updatedMessages = messages + ChatMessage(reply.text, false, reply.memorySource)
                        messages = updatedMessages
                        store.edit().putString(CHAT, encodeChatMessages(updatedMessages)).apply()
                        isSending = false
                    }
                },
                onSpeak = { text ->
                    speechOutput?.speak(text, TextToSpeech.QUEUE_FLUSH, null, "lala-reply")
                },
                isSpeechPlaying = speechPlaying,
                onStopSpeak = {
                    speechOutput?.stop()
                    speechPlaying = false
                },
                onSaveSettings = { url, token ->
                    val normalizedToken = token.trim()
                    val saved = if (normalizedToken.isBlank()) true else try { tokenVault.save(normalizedToken) } catch (_: Exception) { false }
                    if (saved) {
                        gatewayUrl = url.trim().trimEnd('/')
                        if (normalizedToken.isNotBlank()) clientToken = normalizedToken
                        store.edit().putString(GATEWAY_URL, gatewayUrl).apply()
                    } else {
                        Toast.makeText(this@MainActivity, "Bağlantı anahtarı güvenli biçimde kaydedilemedi; mevcut kayıt korundu.", Toast.LENGTH_LONG).show()
                    }
                    saved
                },
                onMemoryTransferChanged = { enabled ->
                    val activeSession = session
                    if (activeSession == null || consentLoading || isSigningIn) {
                        memoryTransferEnabled = false
                        Toast.makeText(this@MainActivity, "Sunucu hafıza izni için önce Google oturumu açılmalı.", Toast.LENGTH_LONG).show()
                    } else if (!enabled) {
                        memoryTransferEnabled = false
                        store.edit().putString(MEMORY_CONSENT_REVOKE_PENDING_USER, activeSession.userId).apply()
                        lifecycleScope.launch {
                            try {
                                AuthenticatedGatewayClient(this@MainActivity, gatewayUrl, BuildConfig.GOOGLE_WEB_CLIENT_ID, sessionVault)
                                    .updateMemoryConsent(false)
                                store.edit().remove(MEMORY_CONSENT_REVOKE_PENDING_USER).apply()
                                Toast.makeText(this@MainActivity, "Sunucu hafıza izni kapatıldı.", Toast.LENGTH_SHORT).show()
                            } catch (error: Exception) {
                                if (error is SessionExpiredException) {
                                    sessionVault.clear()
                                    session = null
                                }
                                Toast.makeText(this@MainActivity, "Bu cihazda hafıza kullanımı hemen durduruldu. Sunucu izni bir sonraki oturum açma denemesinde tekrar kapatılacak.", Toast.LENGTH_LONG).show()
                            }
                        }
                    } else {
                        lifecycleScope.launch {
                            consentLoading = true
                            try {
                                val api = AuthenticatedGatewayClient(this@MainActivity, gatewayUrl, BuildConfig.GOOGLE_WEB_CLIENT_ID, sessionVault)
                                val enabledOnServer = api.updateMemoryConsent(true)
                                memoryTransferEnabled = enabledOnServer
                                syncPendingMemories(store, api, activeSession.userId, allowUpserts = false)
                                store.edit().remove(MEMORY_CONSENT_REVOKE_PENDING_USER).apply()
                                Toast.makeText(this@MainActivity, "Sunucu hafıza izni açıldı.", Toast.LENGTH_SHORT).show()
                            } catch (error: Exception) {
                                memoryTransferEnabled = false
                                if (error is SessionExpiredException) {
                                    sessionVault.clear()
                                    session = null
                                }
                                Toast.makeText(this@MainActivity, "İzin sunucuya kaydedilemedi; hafıza kullanımı kapalı tutuluyor.", Toast.LENGTH_LONG).show()
                            } finally {
                                consentLoading = false
                            }
                        }
                    }
                },
                onReviewPendingTransfers = {
                    val current = decodeMemoryOutbox(store.getString(MEMORY_OUTBOX, "[]"))
                    pendingTransferPreview = if (current.isValid) createMemoryTransferPreview(current.entries, session?.userId.orEmpty()) else null
                    if (pendingTransferPreview == null) Toast.makeText(this@MainActivity, "Bu hesap için aktarılmayı bekleyen not yok.", Toast.LENGTH_SHORT).show()
                },
                onDismissPendingTransferPreview = { pendingTransferPreview = null },
                onCancelPendingTransfer = { operationId ->
                    val ownerUserId = session?.userId.orEmpty()
                    lifecycleScope.launch {
                        memoryOutboxSyncMutex.withLock {
                            requireMainThreadForOutboxMutation()
                            if (ownerUserId.isBlank() || session?.userId != ownerUserId) return@withLock
                            val current = decodeMemoryOutbox(store.getString(MEMORY_OUTBOX, "[]"))
                            if (current.isValid) {
                                val updated = cancelPendingMemoryTransfer(current.entries, operationId, ownerUserId)
                                if (updated != current.entries) {
                                    if (store.edit().putString(MEMORY_OUTBOX, encodeMemoryOutbox(updated)).commit()) {
                                        pendingTransferPreview = createMemoryTransferPreview(updated, ownerUserId)
                                    }
                                } else {
                                    // A transfer may have completed while this preview was visible.
                                    pendingTransferPreview = createMemoryTransferPreview(current.entries, ownerUserId)
                                }
                            }
                        }
                    }
                },
                onConfirmPendingTransfers = { preview ->
                    val activeUserId = session?.userId.orEmpty()
                    val current = decodeMemoryOutbox(store.getString(MEMORY_OUTBOX, "[]"))
                    val approved = if (current.isValid) validateMemoryTransferApproval(current.entries, preview, activeUserId) else null
                    if (approved == null) {
                        pendingTransferPreview = createMemoryTransferPreview(current.entries, activeUserId)
                        Toast.makeText(this@MainActivity, "Aktarım listesi değişti veya hesap değişti. Notları yeniden incele.", Toast.LENGTH_LONG).show()
                    } else {
                        pendingTransferPreview = null
                        lifecycleScope.launch {
                            memoryOutboxSyncMutex.withLock {
                                requireMainThreadForOutboxMutation()
                                val api = AuthenticatedGatewayClient(this@MainActivity, gatewayUrl, BuildConfig.GOOGLE_WEB_CLIENT_ID, sessionVault)
                                transferApprovedMemoryMutations(
                                    approved = approved,
                                    ownerUserId = preview.ownerUserId,
                                    activeUserId = { session?.userId },
                                    revalidate = { approvedEntry ->
                                        val latest = decodeMemoryOutbox(store.getString(MEMORY_OUTBOX, "[]"))
                                        if (!latest.isValid) null else validateMemoryTransferApproval(
                                            latest.entries,
                                            preview.copy(operationIds = listOf(approvedEntry.operationId), entries = listOf(approvedEntry)),
                                            session?.userId.orEmpty()
                                        )?.singleOrNull()
                                    },
                                    send = { selected -> api.syncMemoryMutation(selected) },
                                    acknowledge = { selected ->
                                        val afterSuccess = decodeMemoryOutbox(store.getString(MEMORY_OUTBOX, "[]"))
                                        if (!afterSuccess.isValid) false else {
                                            val remaining = acknowledgeMemoryMutation(afterSuccess.entries, selected)
                                            remaining != afterSuccess.entries &&
                                                store.edit().putString(MEMORY_OUTBOX, encodeMemoryOutbox(remaining)).commit()
                                        }
                                    }
                                )
                            }
                            val latest = decodeMemoryOutbox(store.getString(MEMORY_OUTBOX, "[]"))
                            pendingTransferPreview = if (latest.isValid) createMemoryTransferPreview(latest.entries, session?.userId.orEmpty()) else null
                        }
                    }
                },
                onAdd = { item ->
                    val ownedItem = item.copy(ownerUserId = session?.userId.orEmpty())
                    val updatedMemories = listOf(ownedItem) + memories
                    val operationId = saveMemoryMutation(
                        store, updatedMemories, ownedItem, MemoryMutationType.UPSERT,
                        ownerUserId = ownedItem.ownerUserId
                    )
                    if (operationId != null) {
                        memories = updatedMemories
                        val activeSession = session
                        if (activeSession != null) {
                            val maySendNewNote = memoryTransferEnabled && !consentLoading
                            lifecycleScope.launch {
                                val api = AuthenticatedGatewayClient(this@MainActivity, gatewayUrl, BuildConfig.GOOGLE_WEB_CLIENT_ID, sessionVault)
                                // Existing backlog UPSERTs remain approval-gated. A newly created note
                                // may send only its own exact operation after server consent is enabled.
                                syncPendingMemories(store, api, activeSession.userId, allowUpserts = false)
                                if (maySendNewNote) {
                                    memoryOutboxSyncMutex.withLock {
                                        requireMainThreadForOutboxMutation()
                                        val latest = decodeMemoryOutbox(store.getString(MEMORY_OUTBOX, "[]"))
                                        if (latest.isValid && session?.userId == activeSession.userId) {
                                            val selected = findPendingMemoryMutation(
                                                latest.entries, operationId, activeSession.userId, MemoryMutationType.UPSERT
                                            )
                                            if (selected != null) {
                                                try {
                                                    api.syncMemoryMutation(selected)
                                                    val afterSuccess = decodeMemoryOutbox(store.getString(MEMORY_OUTBOX, "[]"))
                                                    if (afterSuccess.isValid) {
                                                        val remaining = acknowledgeMemoryMutation(afterSuccess.entries, selected)
                                                        if (remaining != afterSuccess.entries) {
                                                            store.edit().putString(MEMORY_OUTBOX, encodeMemoryOutbox(remaining)).commit()
                                                        }
                                                    }
                                                } catch (_: Exception) {
                                                    // Failed new-note delivery remains queued for explicit review.
                                                }
                                            }
                                        }
                                    }
                                }
                            }
                        }
                        true
                    } else {
                        false
                    }
                },
                onDelete = { item ->
                    val updatedMemories = memories - item
                    val scrubbedMessages = scrubChatHistoryForDeletedMemory(messages, item)
                    val removedMessageCount = messages.size - scrubbedMessages.size
                    if (saveMemoryMutation(
                            store, updatedMemories, item, MemoryMutationType.DELETE, scrubbedMessages,
                            ownerUserId = item.ownerUserId.takeIf { it.isNotBlank() }
                        ) != null) {
                        memories = updatedMemories
                        messages = scrubbedMessages
                        val activeSession = session
                        if (activeSession != null) {
                            lifecycleScope.launch {
                                val api = AuthenticatedGatewayClient(this@MainActivity, gatewayUrl, BuildConfig.GOOGLE_WEB_CLIENT_ID, sessionVault)
                                // DELETE is a data-subject deletion request, not AI memory consent.
                                // The outbox filters by exact owner and sends DELETE only when UPSERT is disabled.
                                syncPendingMemories(
                                    store, api, activeSession.userId,
                                    allowUpserts = false
                                )
                            }
                        }
                        if (removedMessageCount > 0) {
                            Toast.makeText(
                                this@MainActivity,
                                "$removedMessageCount ilgili sohbet mesajı gizlilik için temizlendi.",
                                Toast.LENGTH_LONG
                            ).show()
                        }
                    } else {
                        Toast.makeText(this@MainActivity, "Not silinemedi; yerel kayıt korunuyor.", Toast.LENGTH_LONG).show()
                    }
                },
                onClear = {
                    val clearedMessages = listOf(ChatMessage(
                        "Sohbet geçmişini temizledik. Buradayım; nasıl yardımcı olayım?",
                        false,
                        MEMORY_SOURCE_NONE
                    ))
                    messages = clearedMessages
                    store.edit().putString(CHAT, encodeChatMessages(clearedMessages)).apply()
                }
            )
        }
    }

    override fun onDestroy() {
        speechOutput?.stop()
        speechOutput?.shutdown()
        speechOutput = null
        super.onDestroy()
    }
}

private enum class Tab { Chat, Memory, Settings }

private fun requestLalaGateway(
    baseUrl: String,
    token: String,
    message: String,
    history: List<ChatMessage>
): LalaReply {
    val connection = (URL(baseUrl.trimEnd('/') + "/chat").openConnection() as HttpURLConnection).apply {
        requestMethod = "POST"
        connectTimeout = 15000
        readTimeout = 45000
        doOutput = true
        setRequestProperty("Content-Type", "application/json; charset=utf-8")
        setRequestProperty("Authorization", "Bearer " + token)
    }
    try {
        val body = buildChatRequestBody(message, history, emptyList(), false)
        connection.outputStream.use { it.write(body.toString().toByteArray(Charsets.UTF_8)) }
        val status = connection.responseCode
        val stream = if (status in 200..299) connection.inputStream else connection.errorStream
        val response = stream?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }.orEmpty()
        val json = JSONObject(response.ifBlank { "{}" })
        if (status !in 200..299) throw IllegalStateException(json.optString("error").ifBlank { "Sunucu HTTP " + status + " hatası verdi" })
        val reply = json.optString("reply").takeIf { it.isNotBlank() }
            ?: throw IllegalStateException("Sunucu boş yanıt döndürdü")
        return LalaReply(reply, MEMORY_SOURCE_NONE)
    } finally { connection.disconnect() }
}

private fun loadMessages(store: android.content.SharedPreferences): List<ChatMessage> = try {
    val a = JSONArray(store.getString(CHAT, "[]") ?: "[]")
    (0 until a.length()).map { i -> decodeChatMessage(a.getJSONObject(i)) }
} catch (_: Exception) { emptyList() }

private fun loadMemories(store: android.content.SharedPreferences): List<MemoryItem> {
    val decoded = decodeMemories(store.getString(MEMORY, "[]"))
    if (decoded.requiresRewrite) {
        store.edit().putString(MEMORY, encodeMemories(decoded.items)).commit()
    }
    return decoded.items
}


/** Outbox read-modify-write sections are main-thread confined. */
private fun requireMainThreadForOutboxMutation() {
    check(Looper.myLooper() == Looper.getMainLooper()) {
        "Memory outbox mutations must stay on the main thread"
    }
}

private fun saveMemoryMutation(
    store: android.content.SharedPreferences,
    memories: List<MemoryItem>,
    item: MemoryItem,
    operation: MemoryMutationType,
    chatMessages: List<ChatMessage>? = null,
    ownerUserId: String? = null
): String? {
    requireMainThreadForOutboxMutation()
    if (!decodeMemories(store.getString(MEMORY, "[]")).isValid) return null
    val decodedOutbox = decodeMemoryOutbox(store.getString(MEMORY_OUTBOX, "[]"))
    if (!decodedOutbox.isValid) return null
    if (operation == MemoryMutationType.DELETE && chatMessages == null) return null
    val operationId = UUID.randomUUID().toString()
    val updatedOutbox = enqueueMemoryMutation(
        decodedOutbox.entries, item, operation, System.currentTimeMillis(),
        operationId = operationId,
        ownerUserId = ownerUserId
    )
    // The deleted memory, account-bound outbox mutation, and scrubbed local chat are persisted atomically.
    // Unbound legacy/offline mutations remain local and are never assigned to a later account implicitly.
    val editor = store.edit()
        .putString(MEMORY, encodeMemories(memories))
        .putString(MEMORY_OUTBOX, encodeMemoryOutbox(updatedOutbox))
    if (operation == MemoryMutationType.DELETE) {
        editor.putString(CHAT, encodeChatMessages(chatMessages.orEmpty()))
    }
    return operationId.takeIf { editor.commit() }
}


private suspend fun syncPendingMemories(
    store: android.content.SharedPreferences,
    api: AuthenticatedGatewayClient,
    activeUserId: String,
    allowUpserts: Boolean
) = memoryOutboxSyncMutex.withLock {
    requireMainThreadForOutboxMutation()
    if (activeUserId.isBlank()) return@withLock
    val initial = decodeMemoryOutbox(store.getString(MEMORY_OUTBOX, "[]"))
    if (!initial.isValid) return@withLock

    // Snapshot only exact-account entries. Blank/legacy entries are deliberately excluded.
    val eligible = pendingMemoryMutationsForUser(initial.entries, activeUserId, allowUpserts)
    for (entry in eligible) {
        try {
            api.syncMemoryMutation(entry)
            // Re-read after the network call: a newer local mutation may have replaced this one.
            val latest = decodeMemoryOutbox(store.getString(MEMORY_OUTBOX, "[]"))
            if (!latest.isValid) return@withLock
            val remaining = acknowledgeMemoryMutation(latest.entries, entry)
            if (remaining != latest.entries &&
                !store.edit().putString(MEMORY_OUTBOX, encodeMemoryOutbox(remaining)).commit()) {
                return@withLock
            }
        } catch (_: Exception) {
            // Keep this operation queued, but continue so an unrelated DELETE is not blocked.
            continue
        }
    }
}

private fun localReply(input: String, memories: List<MemoryItem>): LalaReply {
    val q = input.lowercase(Locale("tr", "TR"))
    val matches = memories.filter { item ->
        (item.title + " " + item.detail).lowercase(Locale("tr", "TR"))
            .split(Regex("[^\\p{L}\\p{N}]+"))
            .filter { it.length >= 4 }
            .any { q.contains(it) }
    }
    val result = when {
        listOf("merhaba", "selam").any { q.contains(it) } || q == "sa" ->
            "Merhaba! Bugün neyi birlikte çözelim?"
        q.contains("kimsin") || q.contains("nesin") ->
            "Ben Lala360'ın ilk çalışan sohbet prototipiyim. Şu anda çevrimdışı ve kural tabanlı yanıt veriyorum; henüz gerçek bir üretken yapay zekâya bağlı değilim."
        q.contains("saat kaç") || q.contains("bugün tarih") ->
            "Telefonunun yerel tarih ve saat bilgisi: " +
                SimpleDateFormat("d MMMM yyyy, HH:mm", Locale("tr", "TR")).format(Date())
        q.contains("hatırl") || q.contains("hafız") || q.contains("neleri bili") ->
            if (memories.isEmpty()) "Henüz kayıtlı notun yok. Hafızam sekmesinden kişi, tarih veya önemli bilgileri kendin ekleyebilirsin."
            else "Şu anda " + memories.size + " hafıza notun kayıtlı. Hafızam sekmesinden hepsini görebilir veya silebilirsin."
        matches.isNotEmpty() ->
            "Hafızandaki ilgili notları buldum:\n" +
                matches.take(3).joinToString("\n") { "• " + it.title + ": " + it.detail } +
                "\n\nBunları kayıtlı notlarından eşleştirdim."
        q.contains("teşekkür") -> "Rica ederim. Başka bir konuda birlikte çalışabiliriz."
        q.contains("yardım") || q.contains("ne yapabilirsin") ->
            "Bu sürümde sohbet geçmişini saklayabilir, Hafızam bölümüne not ekleyip silebilir ve kayıtlı notlarında basit arama yapabilirim. Serbest ve kapsamlı cevaplar için Cloudflare Workers AI bağlantısını etkinleştir."
        else ->
            "Mesajını aldım. Şu anda gerçek yapay zekâ bağlantısı etkin değil; bu nedenle serbest bir cevap üretemiyorum. İstersen Hafızam bölümüne önemli bilgilerini kaydedebilir veya 'Neleri hatırlıyorsun?' diye sorabilirsin."
    }
    val usedLocalMemory = memories.isNotEmpty() &&
        (matches.isNotEmpty() || q.contains("hatırl") || q.contains("hafız") || q.contains("neleri bili"))
    return LalaReply(result, if (usedLocalMemory) MEMORY_SOURCE_LOCAL else MEMORY_SOURCE_NONE)
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun LalaApp(
    messages: List<ChatMessage>,
    memories: List<MemoryItem>,
    gatewayUrl: String,
    clientToken: String,
    memoryTransferEnabled: Boolean,
    isSending: Boolean,
    sessionUserId: String?,
    isSigningIn: Boolean,
    signInError: String?,
    consentLoading: Boolean,
    pendingTransferPreview: MemoryTransferPreview?,
    onGoogleSignIn: () -> Unit,
    onGoogleSignOut: () -> Unit,
    onSend: (String, Boolean) -> Unit,
    onSpeak: (String) -> Unit,
    isSpeechPlaying: Boolean,
    onStopSpeak: () -> Unit,
    onSaveSettings: (String, String) -> Boolean,
    onMemoryTransferChanged: (Boolean) -> Unit,
    onReviewPendingTransfers: () -> Unit,
    onConfirmPendingTransfers: (MemoryTransferPreview) -> Unit,
    onCancelPendingTransfer: (String) -> Unit,
    onDismissPendingTransferPreview: () -> Unit,
    onAdd: (MemoryItem) -> Boolean,
    onDelete: (MemoryItem) -> Unit,
    onClear: () -> Unit
) {
    var tab by remember { mutableStateOf(Tab.Chat) }
    val reduceMotion = resolveSystemReduceMotion(android.animation.ValueAnimator.areAnimatorsEnabled())
    val darkTheme = isSystemInDarkTheme()
    val lalaDarkColors = darkColorScheme(
        primary = Color(0xFF65E5EF),
        onPrimary = Color(0xFF00363D),
        secondary = Color(0xFFB9A4FF),
        onSecondary = Color(0xFF24134F),
        tertiary = Color(0xFF8DECF3),
        background = Color(0xFF0B0916),
        surface = Color(0xFF141126),
        surfaceVariant = Color(0xFF211C38),
        secondaryContainer = Color(0xFF30264F),
        onSurface = Color(0xFFF4F0FF),
        onSurfaceVariant = Color(0xFFC4BCD9),
        outline = Color(0xFF655B80)
    )
    val lalaLightColors = lightColorScheme(
        primary = Color(0xFF006874),
        onPrimary = Color.White,
        secondary = Color(0xFF6250A4),
        onSecondary = Color.White,
        tertiary = Color(0xFF006A73),
        background = Color(0xFFF8F6FC),
        surface = Color(0xFFFFFBFF),
        surfaceVariant = Color(0xFFECE7F3),
        secondaryContainer = Color(0xFFE9DFFF),
        onSurface = Color(0xFF1C1B22),
        onSurfaceVariant = Color(0xFF494653),
        outline = Color(0xFF797583)
    )
    val appColors = if (darkTheme) lalaDarkColors else lalaLightColors
    MaterialTheme(colorScheme = appColors) {
        Scaffold(
            containerColor = MaterialTheme.colorScheme.background,
            topBar = {
                TopAppBar(
                    colors = TopAppBarDefaults.topAppBarColors(
                        containerColor = MaterialTheme.colorScheme.background,
                        titleContentColor = MaterialTheme.colorScheme.onSurface
                    ),
                    title = {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(11.dp)) {
                            Box(
                                Modifier.size(38.dp).background(
                                    Brush.linearGradient(listOf(Color(0xFF20D9E8), Color(0xFF8B5CF6))),
                                    CircleShape
                                ),
                                contentAlignment = Alignment.Center
                            ) {
                                Text("L", color = Color(0xFF090817), fontWeight = FontWeight.Black)
                            }
                            Column {
                                Text("Lala360", fontWeight = FontWeight.Bold)
                                Text("Yanında. Aklında. Hayatında.", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                    }
                )
            },
            bottomBar = {
                NavigationBar(
                    containerColor = MaterialTheme.colorScheme.surface,
                    contentColor = MaterialTheme.colorScheme.onSurfaceVariant,
                    tonalElevation = 0.dp
                ) {
                    NavigationBarItem(
                        colors = NavigationBarItemDefaults.colors(
                            selectedIconColor = MaterialTheme.colorScheme.primary,
                            selectedTextColor = MaterialTheme.colorScheme.primary,
                            indicatorColor = MaterialTheme.colorScheme.secondaryContainer,
                            unselectedIconColor = MaterialTheme.colorScheme.onSurfaceVariant,
                            unselectedTextColor = MaterialTheme.colorScheme.onSurfaceVariant
                        ),
                        selected = tab == Tab.Chat, onClick = { tab = Tab.Chat },
                        icon = { Icon(Icons.Default.ChatBubble, null) }, label = { Text("Sohbet") })
                    NavigationBarItem(
                        colors = NavigationBarItemDefaults.colors(
                            selectedIconColor = MaterialTheme.colorScheme.primary,
                            selectedTextColor = MaterialTheme.colorScheme.primary,
                            indicatorColor = MaterialTheme.colorScheme.secondaryContainer,
                            unselectedIconColor = MaterialTheme.colorScheme.onSurfaceVariant,
                            unselectedTextColor = MaterialTheme.colorScheme.onSurfaceVariant
                        ),
                        selected = tab == Tab.Memory, onClick = { tab = Tab.Memory },
                        icon = { Icon(Icons.Default.Bookmark, null) }, label = { Text("Hafızam") })
                    NavigationBarItem(
                        colors = NavigationBarItemDefaults.colors(
                            selectedIconColor = MaterialTheme.colorScheme.primary,
                            selectedTextColor = MaterialTheme.colorScheme.primary,
                            indicatorColor = MaterialTheme.colorScheme.secondaryContainer,
                            unselectedIconColor = MaterialTheme.colorScheme.onSurfaceVariant,
                            unselectedTextColor = MaterialTheme.colorScheme.onSurfaceVariant
                        ),
                        selected = tab == Tab.Settings, onClick = { tab = Tab.Settings },
                        icon = { Icon(Icons.Default.Settings, null) }, label = { Text("Ayarlar") })
                }
            }
        ) { padding ->
            Surface(Modifier.fillMaxSize().padding(padding)) {
                when (tab) {
                    Tab.Chat -> ChatScreen(
                        messages, onSend, onClear, sessionUserId != null || (gatewayUrl.isNotBlank() && clientToken.isNotBlank()),
                        memoryTransferEnabled, isSending, onSpeak, isSpeechPlaying, onStopSpeak, reduceMotion
                    )
                    Tab.Memory -> MemoryScreen(memories, onAdd, onDelete)
                    Tab.Settings -> GatewaySettingsScreen(
                        gatewayUrl, clientToken, memoryTransferEnabled, onSaveSettings, onMemoryTransferChanged,
                        sessionUserId, isSigningIn, signInError, onGoogleSignIn, onGoogleSignOut, consentLoading,
                        pendingTransferPreview, onReviewPendingTransfers, onConfirmPendingTransfers,
                        onCancelPendingTransfer, onDismissPendingTransferPreview
                    )
                }
            }
        }
    }
}

@Composable
private fun LalaOrb(modifier: Modifier = Modifier) {
    Box(
        modifier = modifier.size(58.dp),
        contentAlignment = Alignment.Center
    ) {
        Box(
            Modifier.fillMaxSize().background(
                Brush.radialGradient(
                    colors = listOf(Color(0x8065E5EF), Color(0x408B5CF6), Color.Transparent)
                ),
                CircleShape
            )
        )
        Box(
            Modifier.size(43.dp).background(
                Brush.linearGradient(listOf(Color(0xFF20D9E8), Color(0xFF8B5CF6), Color(0xFF4C3C91))),
                CircleShape
            ),
            contentAlignment = Alignment.Center
        ) {
            Box(
                Modifier.size(31.dp).background(
                    Brush.linearGradient(listOf(Color(0xFF211A40), Color(0xFF102B39))),
                    CircleShape
                ),
                contentAlignment = Alignment.Center
            ) {
                Box(
                    Modifier.size(10.dp).background(Color(0xFFE9FCFF), CircleShape)
                )
            }
        }
    }
}

@Composable
private fun ChatScreen(
    messages: List<ChatMessage>,
    onSend: (String, Boolean) -> Unit,
    onClear: () -> Unit,
    isConnected: Boolean,
    memoryTransferEnabled: Boolean,
    isSending: Boolean,
    onSpeak: (String) -> Unit,
    isSpeechPlaying: Boolean,
    onStopSpeak: () -> Unit,
    reduceMotion: Boolean
) {
    val context = androidx.compose.ui.platform.LocalContext.current
    var draft by remember { mutableStateOf("") }
    var voiceReplies by remember { mutableStateOf(true) }
    var pendingVoiceReply by remember { mutableStateOf(false) }
    var isListening by remember { mutableStateOf(false) }
    var cancellingSpeech by remember { mutableStateOf(false) }
    val currentOnSend by rememberUpdatedState(onSend)
    val speechRecognizer = remember(context) {
        if (SpeechRecognizer.isRecognitionAvailable(context)) {
            SpeechRecognizer.createSpeechRecognizer(context)
        } else {
            null
        }
    }
    val speechIntent = remember {
        Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
            putExtra(RecognizerIntent.EXTRA_LANGUAGE, "tr-TR")
            putExtra(RecognizerIntent.EXTRA_LANGUAGE_PREFERENCE, "tr-TR")
            putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 1)
            putExtra(RecognizerIntent.EXTRA_PARTIAL_RESULTS, true)
        }
    }
    DisposableEffect(speechRecognizer) {
        speechRecognizer?.setRecognitionListener(object : RecognitionListener {
            override fun onReadyForSpeech(params: Bundle?) {
                isListening = true
            }

            override fun onBeginningOfSpeech() {
                isListening = true
            }

            override fun onRmsChanged(rmsdB: Float) = Unit
            override fun onBufferReceived(buffer: ByteArray?) = Unit

            override fun onEndOfSpeech() {
                isListening = false
            }

            override fun onError(error: Int) {
                isListening = false
                pendingVoiceReply = false
                if (cancellingSpeech) {
                    cancellingSpeech = false
                } else {
                    Toast.makeText(context, "Dinleme tamamlanamadı. Tekrar deneyebilirsin.", Toast.LENGTH_SHORT).show()
                }
            }

            override fun onResults(results: Bundle?) {
                isListening = false
                val recognized = results
                    ?.getStringArrayList(SpeechRecognizer.RESULTS_RECOGNITION)
                    ?.firstOrNull()
                    ?.trim()
                if (!recognized.isNullOrBlank()) {
                    pendingVoiceReply = true
                    currentOnSend(recognized, true)
                } else {
                    pendingVoiceReply = false
                    Toast.makeText(context, "Konuşma algılanamadı. Tekrar deneyebilirsin.", Toast.LENGTH_SHORT).show()
                }
            }

            override fun onPartialResults(partialResults: Bundle?) = Unit
            override fun onEvent(eventType: Int, params: Bundle?) = Unit
        })
        onDispose {
            speechRecognizer?.setRecognitionListener(null)
            speechRecognizer?.cancel()
            speechRecognizer?.destroy()
        }
    }
    val startListening = {
        if (speechRecognizer == null) {
            Toast.makeText(context, "Bu telefonda konuşma tanıma hizmeti bulunamadı.", Toast.LENGTH_LONG).show()
        } else {
            isListening = false
            try {
                speechRecognizer.startListening(speechIntent)
            } catch (_: Exception) {
                isListening = false
                Toast.makeText(context, "Dinleme başlatılamadı. Tekrar deneyebilirsin.", Toast.LENGTH_SHORT).show()
            }
        }
    }
    val permissionLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { granted ->
        if (granted) {
            startListening()
        } else {
            isListening = false
            Toast.makeText(context, "Sesli mesaj için mikrofon izni gerekiyor.", Toast.LENGTH_LONG).show()
        }
    }
    val listState = rememberLazyListState()
    var lastHandledMessageCount by remember { mutableIntStateOf(messages.size) }
    LaunchedEffect(messages.size) {
        if (messages.isNotEmpty()) listState.animateScrollToItem(messages.lastIndex)
        if (messages.size > lastHandledMessageCount) {
            lastHandledMessageCount = messages.size
            val latest = messages.lastOrNull()
            if (voiceReplies && pendingVoiceReply && latest != null && !latest.fromUser) {
                onSpeak(latest.text)
                pendingVoiceReply = false
            }
        } else if (messages.size < lastHandledMessageCount) {
            lastHandledMessageCount = messages.size
        }
    }
    Column(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background).padding(horizontal = 12.dp, vertical = 6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Row(
            modifier = Modifier.fillMaxWidth().heightIn(min = 42.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(9.dp)
        ) {
            LivingUniverseOrb(
                state = resolveLivingUniverseOrbState(isListening = isListening, isSending = isSending),
                diameter = 58.dp,
                reduceMotion = reduceMotion
            )
            Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(1.dp)) {
                Text("Lala360", style = MaterialTheme.typography.titleSmall, fontWeight = FontWeight.Bold)
                Text("Kişisel yol arkadaşın", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            }
            Surface(
                shape = RoundedCornerShape(50),
                color = MaterialTheme.colorScheme.surfaceVariant
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 9.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(5.dp)
                ) {
                    Box(Modifier.size(6.dp).background(MaterialTheme.colorScheme.primary, CircleShape))
                    Text(
                        if (isConnected) "Bağlantı ayarlı" else "Yerel mod",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
        }
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = {
                voiceReplies = !voiceReplies
                if (!voiceReplies) {
                    pendingVoiceReply = false
                    onStopSpeak()
                }
            }) {
                Icon(if (voiceReplies) Icons.Default.VolumeUp else Icons.Default.VolumeOff,
                    contentDescription = if (voiceReplies) "Sesli yanıtı kapat" else "Sesli yanıtı aç")
            }
            Text(if (voiceReplies) "Sesli yanıt açık" else "Sesli yanıt kapalı", style = MaterialTheme.typography.labelMedium)
            if (isSpeechPlaying) {
                TextButton(onClick = onStopSpeak) {
                    Icon(Icons.Default.VolumeOff, contentDescription = null)
                    Spacer(Modifier.width(4.dp))
                    Text("Sesi durdur")
                }
            }
            Spacer(Modifier.weight(1f))
            TextButton(onClick = onClear) { Text("Sohbeti temizle") }
        }
        LazyColumn(
            Modifier.weight(1f).fillMaxWidth(),
            state = listState,
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            items(messages) { message ->
                Row(Modifier.fillMaxWidth(),
                    horizontalArrangement = if (message.fromUser) Arrangement.End else Arrangement.Start) {
                    Card(
                        Modifier.fillMaxWidth(0.88f),
                        shape = RoundedCornerShape(18.dp),
                        colors = CardDefaults.cardColors(
                            containerColor = if (message.fromUser) MaterialTheme.colorScheme.primaryContainer
                            else MaterialTheme.colorScheme.surfaceVariant
                        )
                    ) {
                        Column(Modifier.padding(13.dp), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                            Text(message.text)
                            if (!message.fromUser &&
                                (message.memorySource == MEMORY_SOURCE_LOCAL || message.memorySource == MEMORY_SOURCE_MODEL)
                            ) {
                                Text(
                                    "Hafıza notlarıyla yanıtlandı",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = MaterialTheme.colorScheme.primary,
                                    fontWeight = FontWeight.SemiBold
                                )
                            }
                        }
                    }
                }
            }
        }
        if (isSending) {
            Text("Lala yanıt hazırlıyor…", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
        }
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
            OutlinedTextField(
                value = draft, onValueChange = { draft = it },
                modifier = Modifier.weight(1f),
                placeholder = { Text("Lala'ya bir şey yaz...") }, maxLines = 4
            )
            IconButton(
                onClick = {
                    if (isListening) {
                        cancellingSpeech = true
                        speechRecognizer?.cancel()
                        isListening = false
                        pendingVoiceReply = false
                    } else if (context.checkSelfPermission(Manifest.permission.RECORD_AUDIO) == PackageManager.PERMISSION_GRANTED) {
                        startListening()
                    } else {
                        permissionLauncher.launch(Manifest.permission.RECORD_AUDIO)
                    }
                },
                enabled = !isSending,
                modifier = Modifier.size(48.dp)
            ) {
                Icon(
                    Icons.Default.Mic,
                    contentDescription = if (isListening) "Dinlemeyi durdur" else "Lala içinde konuşarak mesaj gönder"
                )
            }
            Button(
                onClick = {
                    val value = draft.trim()
                    if (value.isNotEmpty()) { pendingVoiceReply = false; onSend(value, false); draft = "" }
                },
                enabled = draft.isNotBlank() && !isSending, modifier = Modifier.size(52.dp)
            ) {
                if (isSending) CircularProgressIndicator(Modifier.size(20.dp), strokeWidth = 2.dp)
                else Icon(Icons.Default.Send, contentDescription = "Gönder")
            }
        }
    }
}

@Composable
private fun MemoryScreen(
    memories: List<MemoryItem>,
    onAdd: (MemoryItem) -> Boolean,
    onDelete: (MemoryItem) -> Unit
) {
    var dialog by remember { mutableStateOf(false) }
    var title by remember { mutableStateOf("") }
    var detail by remember { mutableStateOf("") }
    var saveError by remember { mutableStateOf<String?>(null) }

    if (dialog) {
        AlertDialog(
            onDismissRequest = { dialog = false },
            title = { Text("Hafızaya not ekle") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(9.dp)) {
                    OutlinedTextField(title, { title = it; saveError = null }, label = { Text("Başlık") }, singleLine = true)
                    OutlinedTextField(detail, { detail = it; saveError = null }, label = { Text("Ayrıntı") }, minLines = 3)
                    saveError?.let { Text(it, color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall) }
                }
            },
            confirmButton = {
                Button(
                    enabled = title.isNotBlank() && detail.isNotBlank(),
                    onClick = {
                        val saved = onAdd(MemoryItem(title.trim(), detail.trim()))
                        if (saved) {
                            title = ""; detail = ""; saveError = null; dialog = false
                        } else {
                            saveError = "Kayıt telefona yazılamadı. Notun kaybolmaması için form açık bırakıldı; tekrar deneyebilirsin."
                        }
                    }
                ) { Text("Kaydet") }
            },
            dismissButton = { TextButton(onClick = { dialog = false }) { Text("Vazgeç") } }
        )
    }

    Column(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background).padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Card(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(24.dp),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer)
        ) {
            Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("KİŞİSEL HAFIZA", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.Bold)
                Text("Önemli olan sende kalsın.", style = MaterialTheme.typography.titleLarge, color = MaterialTheme.colorScheme.onSurface, fontWeight = FontWeight.Bold)
                Text("Kişiler, fikirler ve hayatındaki küçük ama değerli ayrıntılar.", color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium)
            }
        }
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("Hafızam", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
                Text("${memories.size} kayıtlı not", color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.labelMedium)
            }
            Button(onClick = { dialog = true }) {
                Icon(Icons.Default.Add, contentDescription = null)
                Spacer(Modifier.width(5.dp))
                Text("Ekle")
            }
        }
        if (memories.isEmpty()) {
            Card(
                modifier = Modifier.weight(1f).fillMaxWidth(),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)
            ) {
                Column(
                    Modifier.fillMaxWidth().padding(22.dp),
                    verticalArrangement = Arrangement.spacedBy(7.dp)
                ) {
                    Text("Hafızan burada şekillenecek", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
                    Text("Önemli kişi, tarih veya bilgileri eklediğinde Lala bunları sonraki konuşmalarda hatırlamana yardımcı olmak için kullanabilir.",
                        style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    Text("İlk notunu eklemek için yukarıdaki Ekle düğmesine dokun.", style = MaterialTheme.typography.labelMedium, color = MaterialTheme.colorScheme.primary)
                }
            }
        } else {
            LazyColumn(
                modifier = Modifier.weight(1f).fillMaxWidth(),
                verticalArrangement = Arrangement.spacedBy(9.dp)
            ) {
                items(memories, key = { it.id }) { item ->
                    Card(
                        Modifier.fillMaxWidth(),
                        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)
                    ) {
                        Row(Modifier.fillMaxWidth().padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text(item.title, fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.onSurface)
                                Spacer(Modifier.height(4.dp))
                                Text(item.detail, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                            IconButton(onClick = { onDelete(item) }) {
                                Icon(Icons.Default.Delete, contentDescription = "Notu sil", tint = MaterialTheme.colorScheme.onSurfaceVariant)
                            }
                        }
                    }
                }
            }
        }
        Text(
            "Gizlilik: Notlar telefonda saklanır. Lala'nın notları yanıtlarda kullanması için Ayarlar bölümünden açıkça izin vermen gerekir. İzin kapalıyken notlar sunucuya gönderilmez.",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

@Composable
private fun GatewaySettingsScreen(
    currentUrl: String,
    currentToken: String,
    memoryTransferEnabled: Boolean,
    onSave: (String, String) -> Boolean,
    onMemoryTransferChanged: (Boolean) -> Unit,
    sessionUserId: String?,
    isSigningIn: Boolean,
    signInError: String?,
    onGoogleSignIn: () -> Unit,
    onGoogleSignOut: () -> Unit,
    consentLoading: Boolean,
    pendingTransferPreview: MemoryTransferPreview?,
    onReviewPendingTransfers: () -> Unit,
    onConfirmPendingTransfers: (MemoryTransferPreview) -> Unit,
    onCancelPendingTransfer: (String) -> Unit,
    onDismissPendingTransferPreview: () -> Unit
) {
    var url by remember(currentUrl) { mutableStateOf(currentUrl) }
    var token by remember(currentToken) { mutableStateOf(currentToken) }
    var saved by remember { mutableStateOf(false) }
    Column(Modifier.fillMaxSize().background(MaterialTheme.colorScheme.background).verticalScroll(rememberScrollState()).padding(18.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Card(
            modifier = Modifier.fillMaxWidth(),
            shape = RoundedCornerShape(24.dp),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer)
        ) {
            Column(Modifier.padding(18.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("LALA360", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.Bold)
                Text("Her şey senin kontrolünde.", style = MaterialTheme.typography.titleLarge, color = MaterialTheme.colorScheme.onSurface, fontWeight = FontWeight.Bold)
                Text("Bağlantı ve gizlilik ayarlarını buradan yönetebilirsin.", color = MaterialTheme.colorScheme.onSurfaceVariant, style = MaterialTheme.typography.bodyMedium)
            }
        }
        Text("Google hesabı", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
        Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)) {
            Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (sessionUserId != null) {
                    Text("Google oturumu cihazda kayıtlı", fontWeight = FontWeight.SemiBold)
                    Text(
                        "Google oturumu korumalı sohbet ve sunucu hafıza izni için kullanılır. Yerel hafıza notları bu sürümde otomatik olarak buluta yüklenmez.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    OutlinedButton(onClick = onGoogleSignOut, enabled = !isSigningIn, modifier = Modifier.fillMaxWidth()) {
                        if (isSigningIn) CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
                        else Text("Google hesabından çıkış yap")
                    }
                } else {
                    Text(
                        if (BuildConfig.GOOGLE_WEB_CLIENT_ID.isBlank())
                            "Google girişi henüz bu uygulama derlemesinde yapılandırılmadı."
                        else "Google hesabınla güvenli oturum açabilirsin.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                    Button(
                        onClick = onGoogleSignIn,
                        enabled = !isSigningIn && BuildConfig.GOOGLE_WEB_CLIENT_ID.isNotBlank() &&
                            currentUrl.trim().startsWith("https://") &&
                            url.trim().trimEnd('/') == currentUrl.trim().trimEnd('/'),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        if (isSigningIn) CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
                        else Text("Google ile giriş yap")
                    }
                }
            }
        }
        signInError?.let { error ->
            Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.errorContainer)) {
                Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("Google giriş hata ayrıntısı", fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onErrorContainer)
                    Text(error, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onErrorContainer)
                }
            }
        }
        Text("Hafıza gizliliği", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
        Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)) {
            Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("Sunucu hafıza izni", fontWeight = FontWeight.SemiBold)
                        Text(
                            when {
                                consentLoading -> "Sunucu izni kontrol ediliyor…"
                                sessionUserId == null -> "Hafıza izni için önce Google hesabınla giriş yap."
                                memoryTransferEnabled -> "Açık: Sunucu, hesabına ait bulut hafızasını yanıtlarında kullanabilir."
                                else -> "Kapalı: Sunucu hafıza bağlamını kullanamaz."
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Switch(checked = memoryTransferEnabled, onCheckedChange = onMemoryTransferChanged, enabled = sessionUserId != null && !consentLoading && !isSigningIn)
                }
                Text(
                    "Bu izin sunucuda hesabına bağlı olarak saklanır ve yalnız bulut hafızasının AI yanıtlarında kullanılmasını yönetir. Telefonda saklanan notlar cihazda kalır; yerel arama için kullanılabilir.",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
        Text("Bekleyen hafıza aktarımları", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
        Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)) {
            Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Yerel notlar izin yeniden açıldığında kendiliğinden gönderilmez. Aktarmak istediğin notları burada inceleyip ayrıca onaylayabilirsin.",
                    style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                OutlinedButton(onClick = onReviewPendingTransfers, enabled = sessionUserId != null && !consentLoading && !isSigningIn,
                    modifier = Modifier.fillMaxWidth()) { Text("Bekleyen notları incele") }
            }
        }
        pendingTransferPreview?.let { preview ->
            val dateFormat = remember { SimpleDateFormat("dd.MM.yyyy", Locale("tr", "TR")) }
            AlertDialog(
                onDismissRequest = onDismissPendingTransferPreview,
                title = { Text("Hafıza aktarımını incele") },
                text = {
                    Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        Text("${preview.entries.size} farklı not için bekleyen aktarım kaydı seçili.")
                        Text("Kuyruğa alınma aralığı: ${dateFormat.format(Date(preview.oldestCreatedAtMillis))} – ${dateFormat.format(Date(preview.newestCreatedAtMillis))}",
                            style = MaterialTheme.typography.bodySmall)
                        Text("İptal, notu telefonda bırakır; varsa sunucudaki eski sürümü silmez. Bu ekrandan yeniden kuyruğa alamazsın.",
                            style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        Column(Modifier.heightIn(max = 300.dp).verticalScroll(rememberScrollState()),
                            verticalArrangement = Arrangement.spacedBy(8.dp)) {
                            preview.entries.forEach { entry ->
                                Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)) {
                                    Column(Modifier.fillMaxWidth().padding(10.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
                                        Text(entry.title, fontWeight = FontWeight.SemiBold)
                                        Text(entry.detail, style = MaterialTheme.typography.bodySmall)
                                        Text("Kuyruğa alınma: ${dateFormat.format(Date(entry.createdAtMillis))}", style = MaterialTheme.typography.labelSmall)
                                        TextButton(onClick = { onCancelPendingTransfer(entry.operationId) }) { Text("Bekleyen aktarımı iptal et") }
                                    }
                                }
                            }
                        }
                    }
                },
                confirmButton = {
                    Button(onClick = { onConfirmPendingTransfers(preview) }, enabled = memoryTransferEnabled && !consentLoading && !isSigningIn) {
                        Text("Aktarımı onayla")
                    }
                },
                dismissButton = {
                    TextButton(onClick = onDismissPendingTransferPreview) { Text("Şimdi değil") }
                }
            )
        }
        Text("Bağlantı ayarları", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
        Text("Cloudflare Worker HTTPS adresini kaydet. Google hesabıyla kimlik doğrulama için özel test anahtarı gerekmez; oturum açılmadığında eski özel test bağlantısı isteğe bağlıdır.")
        OutlinedTextField(url, { url = it; saved = false }, modifier = Modifier.fillMaxWidth(), label = { Text("Sunucu adresi") }, placeholder = { Text("https://lala360....workers.dev") }, singleLine = true)
        OutlinedTextField(token, { token = it; saved = false }, modifier = Modifier.fillMaxWidth(), label = { Text("Özel bağlantı anahtarı") }, singleLine = true)
        Button(onClick = { saved = onSave(url, token) }, enabled = url.trim().startsWith("https://"), modifier = Modifier.fillMaxWidth()) { Text("Bağlantı ayarlarını kaydet") }
        if (saved) Text("✓ Bağlantı ayarları kaydedildi.", color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.SemiBold)
        else Text("Sunucu adresini ve özel bağlantı anahtarını girip kaydet.", style = MaterialTheme.typography.bodySmall)
        if (token.isNotBlank()) Text("Güvenlik notu: Eski özel test anahtarı APK içinde tamamen gizli değildir. Google oturumu bu anahtarı kullanmaz.", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.error)
    }
}

package com.lala360.app

import android.Manifest
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.speech.RecognitionListener
import android.speech.RecognizerIntent
import android.speech.SpeechRecognizer
import android.speech.tts.TextToSpeech
import android.widget.Toast
import android.os.Bundle
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import java.net.HttpURLConnection
import java.net.URL
import androidx.activity.ComponentActivity
import androidx.credentials.CredentialManager
import androidx.credentials.CustomCredential
import androidx.credentials.GetCredentialRequest
import com.google.android.libraries.identity.googleid.GetGoogleIdOption
import com.google.android.libraries.identity.googleid.GoogleIdTokenCredential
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

private const val PREFS = "lala360_local_data"
private const val CHAT = "chat_messages"
private const val MEMORY = "saved_memories"
private const val MEMORY_OUTBOX = "memory_outbox"
private const val GATEWAY_URL = "gateway_url"
private const val MEMORY_TRANSFER_ENABLED = "memory_transfer_enabled"
private const val AUTH_BOUND_USER_ID = "auth_bound_user_id"
private const val STAGING_API_URL = "https://lala360-staging.volkann-tekcann.workers.dev"
private const val GOOGLE_WEB_CLIENT_ID = "148096020239-o7b4atfb4oeeiadqehdeslcgra5nbv43.apps.googleusercontent.com"

class MainActivity : ComponentActivity() {
    private var speechOutput: TextToSpeech? = null
    private val memorySyncMutex = Mutex()
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        speechOutput = TextToSpeech(this) { status ->
            if (status == TextToSpeech.SUCCESS) {
                speechOutput?.setLanguage(Locale("tr", "TR"))
                speechOutput?.setSpeechRate(1.0f)
            }
        }
        val store = getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val tokenVault = TokenVault(SharedPreferencesTokenVaultStore(store), AndroidKeystoreTokenCipher())
        val initialClientToken = try { tokenVault.load().orEmpty() } catch (_: Exception) { "" }
        val sessionVault = AuthSessionVault(
            SharedPreferencesAuthSessionStore(store),
            AndroidKeystoreTokenCipher("lala360_google_session_v1")
        )
        val initialSession = runCatching { sessionVault.load() }.getOrNull()
        val credentialManager = CredentialManager.create(this)

        setContent {
            var authSession by remember { mutableStateOf(initialSession) }
            var offlineMode by remember { mutableStateOf(false) }
            var authBusy by remember { mutableStateOf(false) }
            var authError by remember { mutableStateOf<String?>(null) }

            if (authSession == null && !offlineMode) {
                GoogleSignInScreen(
                    isLoading = authBusy,
                    errorMessage = authError,
                    onGoogleSignIn = {
                        if (!authBusy) {
                            authBusy = true
                            authError = null
                            lifecycleScope.launch {
                                try {
                                    val api = AuthApi(STAGING_API_URL)
                                    val challenge = withContext(Dispatchers.IO) { api.createChallenge() }
                                    val googleOption = GetGoogleIdOption.Builder()
                                        .setFilterByAuthorizedAccounts(false)
                                        .setServerClientId(GOOGLE_WEB_CLIENT_ID)
                                        .setNonce(challenge.nonce)
                                        .setAutoSelectEnabled(false)
                                        .build()
                                    val request = GetCredentialRequest.Builder()
                                        .addCredentialOption(googleOption)
                                        .build()
                                    val result = credentialManager.getCredential(
                                        context = this@MainActivity,
                                        request = request
                                    )
                                    val credential = result.credential
                                    if (credential !is CustomCredential ||
                                        credential.type != GoogleIdTokenCredential.TYPE_GOOGLE_ID_TOKEN_CREDENTIAL
                                    ) {
                                        throw IllegalStateException("Google hesabından geçerli kimlik bilgisi alınamadı.")
                                    }
                                    val idToken = GoogleIdTokenCredential.createFrom(credential.data).idToken
                                    val session = withContext(Dispatchers.IO) {
                                        api.exchangeGoogleToken(challenge.challengeId, idToken)
                                    }
                                    val boundUserId = store.getString(AUTH_BOUND_USER_ID, null)
                                    if (!isAccountBoundToSession(boundUserId, session.userId)) {
                                        withContext(Dispatchers.IO) {
                                            runCatching { api.logout(session.refreshToken) }
                                        }
                                        throw IllegalStateException(
                                            "Bu telefondaki sohbet ve hafıza başka bir Google hesabına bağlı. Verileri korumak için hesap değişimi engellendi; önceki hesabınla giriş yap."
                                        )
                                    }
                                    if (boundUserId.isNullOrBlank()) {
                                        check(store.edit().putString(AUTH_BOUND_USER_ID, session.userId).commit()) {
                                            "Hesap güvenli biçimde bu cihaza bağlanamadı."
                                        }
                                    }
                                    check(sessionVault.save(session)) {
                                        "Oturum bilgileri bu telefonda güvenli biçimde saklanamadı."
                                    }
                                    authSession = session
                                    offlineMode = false
                                    if (store.getBoolean(MEMORY_TRANSFER_ENABLED, false)) {
                                        runCatching {
                                            syncCloudMemories(store, session, includeUploads = true, fetchRemote = true)
                                        }.onFailure {
                                            Toast.makeText(
                                                this@MainActivity,
                                                "Giriş yapıldı; hafıza eşitlemesi bağlantı kurulunca yeniden denenecek.",
                                                Toast.LENGTH_LONG
                                            ).show()
                                        }
                                    }
                                } catch (failure: Exception) {
                                    authError = when (failure) {
                                        is AuthApiException -> when (failure.code) {
                                            "GOOGLE_TOKEN_INVALID" -> "Google kimlik doğrulaması reddedildi. OAuth ayarları kontrol edilmeli."
                                            "AUTH_RATE_LIMITED" -> "Çok fazla giriş denemesi yapıldı. Bir dakika sonra tekrar dene."
                                            else -> "Giriş tamamlanamadı (" + failure.code + "). Tekrar deneyebilirsin."
                                        }
                                        else -> failure.message?.takeIf { it.isNotBlank() }
                                            ?: "Google ile giriş tamamlanamadı. Tekrar deneyebilirsin."
                                    }
                                } finally {
                                    authBusy = false
                                }
                            }
                        }
                    },
                    onContinueOffline = {
                        offlineMode = true
                        authError = null
                    }
                )
            } else {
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
                var memories by remember { mutableStateOf<List<MemoryItem>>(loadMemories(store)) }
                var gatewayUrl by remember { mutableStateOf(store.getString(GATEWAY_URL, "") ?: "") }
                var clientToken by remember { mutableStateOf(initialClientToken) }
                var memoryTransferEnabled by remember {
                    mutableStateOf(store.getBoolean(MEMORY_TRANSFER_ENABLED, false))
                }
                var isSending by remember { mutableStateOf(false) }

                LalaApp(
                    messages, memories, gatewayUrl, clientToken, memoryTransferEnabled, isSending,
                    isGoogleSignedIn = authSession != null,
                    onSignOut = {
                        val current = authSession
                        lifecycleScope.launch {
                            if (current != null) {
                                withContext(Dispatchers.IO) {
                                    runCatching { AuthApi(STAGING_API_URL).logout(current.refreshToken) }
                                }
                            }
                            sessionVault.clear()
                            authSession = null
                            offlineMode = false
                            authError = null
                        }
                    },
                    onSend = { text, _ ->
                        val withUserMessage = messages + ChatMessage(text, true, MEMORY_SOURCE_NONE)
                        messages = withUserMessage
                        store.edit().putString(CHAT, encodeChatMessages(withUserMessage)).apply()
                        isSending = true
                        lifecycleScope.launch {
                            val reply = try {
                                val current = authSession
                                if (current != null) {
                                    val validSession = if (
                                        current.accessExpiresAtMillis <= System.currentTimeMillis() + 60_000L
                                    ) {
                                        try {
                                            withContext(Dispatchers.IO) {
                                                AuthApi(STAGING_API_URL).refresh(current.refreshToken)
                                            }.also { refreshed ->
                                                check(sessionVault.save(refreshed)) {
                                                    "Oturum güvenli alana kaydedilemedi."
                                                }
                                                authSession = refreshed
                                            }
                                        } catch (failure: Exception) {
                                            if (failure is AuthApiException && failure.httpStatus == 401) {
                                                sessionVault.clear()
                                                authSession = null
                                                offlineMode = false
                                            }
                                            throw failure
                                        }
                                    } else current
                                    val syncedMemories = if (memoryTransferEnabled) {
                                        syncCloudMemories(
                                            store, validSession, includeUploads = true, fetchRemote = true
                                        ) ?: memories
                                    } else emptyList()
                                    withContext(Dispatchers.IO) {
                                        AuthApi(STAGING_API_URL).chat(
                                            validSession.accessToken,
                                            text,
                                            withUserMessage.dropLast(1),
                                            memoryTransferEnabled,
                                            syncedMemories.map { it.id }
                                        )
                                    }
                                } else if (gatewayUrl.isNotBlank() && clientToken.isNotBlank()) {
                                    withContext(Dispatchers.IO) {
                                        requestLalaGateway(
                                            gatewayUrl, clientToken, text, withUserMessage.dropLast(1),
                                            memories, memoryTransferEnabled
                                        )
                                    }
                                } else {
                                    val localMemories = if (memoryTransferEnabled) memories else emptyList()
                                    localReply(text, localMemories)
                                }
                            } catch (failure: Exception) {
                                LalaReply(
                                    "Bağlantı hatası: " + (failure.message ?: "Sunucuya ulaşılamadı") +
                                        ". Yeniden giriş yapmayı veya bağlantı ayarlarını kontrol etmeyi dene.",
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
                    onSaveSettings = { url, token ->
                        val normalizedToken = token.trim()
                        val saved = try { tokenVault.save(normalizedToken) } catch (_: Exception) { false }
                        if (saved) {
                            gatewayUrl = url.trim().trimEnd('/')
                            clientToken = normalizedToken
                            store.edit().putString(GATEWAY_URL, gatewayUrl).apply()
                        } else {
                            Toast.makeText(
                                this@MainActivity,
                                "Bağlantı anahtarı güvenli biçimde kaydedilemedi; mevcut kayıt korundu.",
                                Toast.LENGTH_LONG
                            ).show()
                        }
                        saved
                    },
                    onMemoryTransferChanged = { enabled ->
                        memoryTransferEnabled = enabled
                        store.edit().putBoolean(MEMORY_TRANSFER_ENABLED, enabled).apply()
                        val current = authSession
                        if (enabled && current != null) {
                            lifecycleScope.launch {
                                runCatching {
                                    syncCloudMemories(store, current, includeUploads = true, fetchRemote = true)
                                }.onSuccess { synced ->
                                    if (synced != null) memories = synced
                                }.onFailure {
                                    Toast.makeText(
                                        this@MainActivity,
                                        "Hafıza izni açıldı; eşitleme bağlantı kurulunca yeniden denenecek.",
                                        Toast.LENGTH_LONG
                                    ).show()
                                }
                            }
                        }
                    },
                    onAdd = { item ->
                        val updatedMemories = listOf(item) + memories
                        if (saveMemoryMutation(store, updatedMemories, item, MemoryMutationType.UPSERT)) {
                            memories = updatedMemories
                            val current = authSession
                            if (memoryTransferEnabled && current != null) {
                                lifecycleScope.launch {
                                    runCatching {
                                        syncCloudMemories(store, current, includeUploads = true, fetchRemote = true)
                                    }.onSuccess { synced ->
                                        if (synced != null) memories = synced
                                    }
                                }
                            }
                            true
                        } else false
                    },
                    onDelete = { item ->
                        val updatedMemories = memories - item
                        val scrubbedMessages = scrubChatHistoryForDeletedMemory(messages, item)
                        val removedMessageCount = messages.size - scrubbedMessages.size
                        if (saveMemoryMutation(
                                store, updatedMemories, item, MemoryMutationType.DELETE, scrubbedMessages
                            )) {
                            memories = updatedMemories
                            messages = scrubbedMessages
                            val current = authSession
                            if (current != null) {
                                lifecycleScope.launch {
                                    runCatching {
                                        syncCloudMemories(
                                            store, current,
                                            includeUploads = memoryTransferEnabled,
                                            fetchRemote = memoryTransferEnabled
                                        )
                                    }.onSuccess { synced ->
                                        if (synced != null) memories = synced
                                    }.onFailure {
                                        Toast.makeText(
                                            this@MainActivity,
                                            "Silme işlemi yerelde tamamlandı; sunucuya iletim yeniden denenecek.",
                                            Toast.LENGTH_LONG
                                        ).show()
                                    }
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
                            Toast.makeText(
                                this@MainActivity,
                                "Not silinemedi; yerel kayıt korunuyor.",
                                Toast.LENGTH_LONG
                            ).show()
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
    }

    private suspend fun syncCloudMemories(
        store: android.content.SharedPreferences,
        session: AuthSession,
        includeUploads: Boolean,
        fetchRemote: Boolean
    ): List<MemoryItem>? = memorySyncMutex.withLock {
        check(store.getString(AUTH_BOUND_USER_ID, null) == session.userId) {
            "Bu telefondaki yerel veriler farklı bir Google hesabına bağlı."
        }
        val decoded = decodeMemoryOutbox(store.getString(MEMORY_OUTBOX, "[]"))
        check(decoded.isValid) { "Hafıza işlem kuyruğu okunamadı; kayıtlar korunuyor." }
        val pending = decoded.entries.filter {
            includeUploads || it.operation == MemoryMutationType.DELETE
        }
        if (pending.isNotEmpty()) {
            val acknowledged = withContext(Dispatchers.IO) {
                AuthApi(STAGING_API_URL).syncOutbox(session.accessToken, pending)
            }
            val current = decodeMemoryOutbox(store.getString(MEMORY_OUTBOX, "[]"))
            val remaining = acknowledged.fold(current.entries) { entries, operationId ->
                acknowledgeMemoryMutation(entries, operationId)
            }
            check(store.edit().putString(MEMORY_OUTBOX, encodeMemoryOutbox(remaining)).commit()) {
                "Hafıza işlem kuyruğu güncellenemedi."
            }
        }
        if (!fetchRemote) return@withLock null

        val remote = withContext(Dispatchers.IO) {
            AuthApi(STAGING_API_URL).listMemories(session.accessToken)
        }
        val local = loadMemories(store)
        val merged = (local + remote).distinctBy { it.id }
        check(store.edit().putString(MEMORY, encodeMemories(merged)).commit()) {
            "Eşitlenen hafıza kayıtları telefona kaydedilemedi."
        }
        merged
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
    history: List<ChatMessage>,
    memories: List<MemoryItem>,
    memoryTransferEnabled: Boolean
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
        val body = buildChatRequestBody(message, history, memories, memoryTransferEnabled)
        connection.outputStream.use { it.write(body.toString().toByteArray(Charsets.UTF_8)) }
        val status = connection.responseCode
        val stream = if (status in 200..299) connection.inputStream else connection.errorStream
        val response = stream?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }.orEmpty()
        val json = JSONObject(response.ifBlank { "{}" })
        if (status !in 200..299) throw IllegalStateException(json.optString("error").ifBlank { "Sunucu HTTP " + status + " hatası verdi" })
        val reply = json.optString("reply").takeIf { it.isNotBlank() }
            ?: throw IllegalStateException("Sunucu boş yanıt döndürdü")
        val source = if (!memoryTransferEnabled) MEMORY_SOURCE_NONE
            else normalizeMemorySource(json.optString("memory_source").takeIf { it.isNotBlank() })
        return LalaReply(reply, source)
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

private fun saveMemoryMutation(
    store: android.content.SharedPreferences,
    memories: List<MemoryItem>,
    item: MemoryItem,
    operation: MemoryMutationType,
    chatMessages: List<ChatMessage>? = null
): Boolean {
    if (!decodeMemories(store.getString(MEMORY, "[]")).isValid) return false
    val decodedOutbox = decodeMemoryOutbox(store.getString(MEMORY_OUTBOX, "[]"))
    if (!decodedOutbox.isValid) return false
    if (operation == MemoryMutationType.DELETE && chatMessages == null) return false
    val updatedOutbox = enqueueMemoryMutation(
        decodedOutbox.entries, item, operation, System.currentTimeMillis()
    )
    // The deleted memory, outbox tombstone, and scrubbed local chat are persisted atomically.
    // Network delivery waits for authenticated /v1 sync integration.
    val editor = store.edit()
        .putString(MEMORY, encodeMemories(memories))
        .putString(MEMORY_OUTBOX, encodeMemoryOutbox(updatedOutbox))
    if (operation == MemoryMutationType.DELETE) {
        editor.putString(CHAT, encodeChatMessages(chatMessages.orEmpty()))
    }
    return editor.commit()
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
    onSend: (String, Boolean) -> Unit,
    onSpeak: (String) -> Unit,
    onSaveSettings: (String, String) -> Boolean,
    onMemoryTransferChanged: (Boolean) -> Unit,
    onAdd: (MemoryItem) -> Boolean,
    onDelete: (MemoryItem) -> Unit,
    onClear: () -> Unit,
    isGoogleSignedIn: Boolean,
    onSignOut: () -> Unit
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
                        messages, onSend, onClear, gatewayUrl.isNotBlank() && clientToken.isNotBlank(),
                        memoryTransferEnabled, isSending, onSpeak, reduceMotion
                    )
                    Tab.Memory -> MemoryScreen(memories, onAdd, onDelete)
                    Tab.Settings -> GatewaySettingsScreen(
                        gatewayUrl, clientToken, memoryTransferEnabled, onSaveSettings,
                        onMemoryTransferChanged, isGoogleSignedIn, onSignOut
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
                if (!voiceReplies) pendingVoiceReply = false
            }) {
                Icon(if (voiceReplies) Icons.Default.VolumeUp else Icons.Default.VolumeOff,
                    contentDescription = if (voiceReplies) "Sesli yanıtı kapat" else "Sesli yanıtı aç")
            }
            Text(if (voiceReplies) "Sesli yanıt açık" else "Sesli yanıt kapalı", style = MaterialTheme.typography.labelMedium)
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
    isGoogleSignedIn: Boolean,
    onSignOut: () -> Unit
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
        Text("Hafıza gizliliği", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
        Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)) {
            Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("Hafıza notlarının AI yanıtlarında kullanılması", fontWeight = FontWeight.SemiBold)
                        Text(
                            if (memoryTransferEnabled) "Açık: Notlar, yanıt üretimi için sunucuya gönderilebilir."
                            else "Kapalı: Lala kayıtlı notlarını AI yanıtları için otomatik kullanmaz.",
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                    Switch(checked = memoryTransferEnabled, onCheckedChange = onMemoryTransferChanged)
                }
                Text(
                    "Bu izin yalnızca açıkça etkinleştirdiğinde verilir. Kapatmak, daha önce sunucuya gönderilmiş verileri geri çekmez.",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
        if (isGoogleSignedIn) {
            Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant)) {
                Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Google hesabı bağlı", fontWeight = FontWeight.SemiBold)
                    Text("Sohbet isteklerin güvenli oturum belirteciyle kullanıcı hesabına gönderilir.",
                        style = MaterialTheme.typography.bodySmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant)
                    OutlinedButton(onClick = onSignOut, modifier = Modifier.fillMaxWidth()) {
                        Text("Google hesabından çıkış yap")
                    }
                }
            }
        } else {
        Text("Bağlantı ayarları", style = MaterialTheme.typography.headlineSmall, fontWeight = FontWeight.Bold)
        Text("Gerçek yapay zekâ bağlantısı için Cloudflare Worker adresini ve özel test erişim anahtarını gir. OpenAI API anahtarı buraya girilmez; yalnızca sunucuda saklanır.")
        OutlinedTextField(url, { url = it; saved = false }, modifier = Modifier.fillMaxWidth(), label = { Text("Sunucu adresi") }, placeholder = { Text("https://lala360....workers.dev") }, singleLine = true)
        OutlinedTextField(token, { token = it; saved = false }, modifier = Modifier.fillMaxWidth(), label = { Text("Özel bağlantı anahtarı") }, singleLine = true)
        Button(onClick = { saved = onSave(url, token) }, enabled = url.trim().startsWith("https://") && token.isNotBlank(), modifier = Modifier.fillMaxWidth()) { Text("Ayarları kaydet") }
        if (saved) Text("✓ Bağlantı ayarları kaydedildi.", color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.SemiBold)
        else Text("Sunucu adresini ve özel bağlantı anahtarını girip kaydet.", style = MaterialTheme.typography.bodySmall)
        Text("Güvenlik notu: Bu özel test anahtarı APK içinde tamamen gizli değildir. Uygulamayı başkalarıyla paylaşmadan önce kullanıcı bazlı kimlik doğrulama ve kota sistemi kurulmalıdır.", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.error)
        }
    }
}

package com.lala360.app

import android.content.Context
import android.content.Intent
import android.speech.RecognizerIntent
import android.speech.tts.TextToSpeech
import android.widget.Toast
import android.content.ActivityNotFoundException
import android.os.Bundle
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.net.HttpURLConnection
import java.net.URL
import androidx.activity.ComponentActivity
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.activity.compose.setContent
import androidx.lifecycle.lifecycleScope
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Send
import androidx.compose.material.icons.filled.Settings
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import org.json.JSONArray
import org.json.JSONObject
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale
import java.security.MessageDigest

private const val PREFS = "lala360_local_data"
private const val CHAT = "chat_messages"
private const val MEMORY = "saved_memories"
private const val GATEWAY_URL = "gateway_url"
private const val CLIENT_TOKEN = "client_token"
private const val MEMORY_API_URL = "memory_api_url"
private const val MEMORY_API_TOKEN = "memory_api_token"
private const val CHAT_CONTEXT_START_INDEX = "chat_context_start_index"
private const val MEMORY_TOMBSTONE_PREFIX = "memory_tombstones_"

class MainActivity : ComponentActivity() {
    private var speechOutput: TextToSpeech? = null
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        speechOutput = TextToSpeech(this) { status ->
            if (status == TextToSpeech.SUCCESS) {
                speechOutput?.setLanguage(Locale("tr", "TR"))
                speechOutput?.setSpeechRate(1.0f)
            }
        }
        val store = getSharedPreferences(PREFS, Context.MODE_PRIVATE)
        val authStore = AuthSessionStore(this)
        setContent {
            var authSession by remember { mutableStateOf(authStore.load()) }
            var authStatus by remember { mutableStateOf(if (authSession != null) "Google oturumu güvenli kasadan yüklendi." else "Google hesabıyla giriş yapılmadı.") }
            var messages by remember {
                mutableStateOf<List<ChatMessage>>(
                    loadMessages(store).ifEmpty {
                        listOf(ChatMessage(
                            "Merhaba! Ben Lala. Bu ücretsiz geliştirme sürümünde sohbet geçmişini ve senin eklediğin hafıza notlarını bu telefonda saklayabilirim.",
                            false
                        ))
                    }
                )
            }
            var chatContextStartIndex by remember {
                mutableIntStateOf(store.getInt(CHAT_CONTEXT_START_INDEX, 0).coerceAtLeast(0))
            }
            var memories by remember {
                mutableStateOf<List<MemoryItem>>(run {
                    val initialServer = (store.getString(MEMORY_API_URL, "") ?: "")
                        .trimEnd('/').ifBlank { (store.getString(GATEWAY_URL, "") ?: "").trimEnd('/') }
                    val initialToken = authSession?.takeIf { it.serverUrl == initialServer }?.accessToken
                        ?: (store.getString(MEMORY_API_TOKEN, "") ?: store.getString(CLIENT_TOKEN, "") ?: "")
                    val initialUserId = authSession?.takeIf { it.serverUrl == initialServer }?.userId.orEmpty()
                    val initialTombstoneKey = memoryTombstoneKey(initialServer, initialToken, initialUserId)
                    val deletedIds = loadMemoryTombstones(store, initialTombstoneKey)
                    loadMemories(store).filterNot { it.id in deletedIds }
                })
            }
            var gatewayUrl by remember { mutableStateOf(store.getString(GATEWAY_URL, "") ?: "") }
            var memoryApiUrl by remember { mutableStateOf(store.getString(MEMORY_API_URL, "") ?: "") }
            var clientToken by remember {
                mutableStateOf(authSession?.takeIf { it.serverUrl == gatewayUrl.trimEnd('/') }?.accessToken ?: (store.getString(CLIENT_TOKEN, "") ?: ""))
            }
            var memoryApiToken by remember {
                mutableStateOf(authSession?.takeIf { it.serverUrl == memoryApiUrl.trimEnd('/').ifBlank { gatewayUrl.trimEnd('/') } }?.accessToken ?: (store.getString(MEMORY_API_TOKEN, "") ?: ""))
            }
            var memoryStatus by remember { mutableStateOf("Hafıza sunucusu yapılandırılmadı.") }
            var isSending by remember { mutableStateOf(false) }
            LaunchedEffect(memoryApiUrl, memoryApiToken, authSession?.userId) {
                if (memoryApiUrl.isNotBlank() && memoryApiToken.isNotBlank()) {
                    memoryStatus = "Bulut hafızası yükleniyor…"
                    try {
                        val effectiveToken = withContext(Dispatchers.IO) { authStore.validAccessToken(memoryApiUrl) } ?: memoryApiToken
                        val tombstoneKey = memoryTombstoneKey(memoryApiUrl, effectiveToken, authSession?.takeIf { it.serverUrl == memoryApiUrl.trimEnd('/') }?.userId.orEmpty())
                        val pendingTombstones = loadMemoryTombstones(store, tombstoneKey).toMutableSet()
                        pendingTombstones.toList().forEach { deletedId ->
                            try {
                                withContext(Dispatchers.IO) { deleteRemoteMemory(memoryApiUrl, effectiveToken, deletedId) }
                                pendingTombstones.remove(deletedId)
                                check(saveMemoryTombstones(store, tombstoneKey, pendingTombstones)) {
                                    "Silme işareti güncellenemedi."
                                }
                            } catch (_: Exception) {
                                // Keep the local tombstone: the deleted ID remains excluded from AI context.
                            }
                        }
                        val remote = withContext(Dispatchers.IO) { listRemoteMemories(memoryApiUrl, effectiveToken) }
                        memories = remote.filterNot { it.id in pendingTombstones }
                        val legacyCount = loadMemories(store).size
                        memoryStatus = when {
                            pendingTombstones.isNotEmpty() -> "Silme işlemleri bağlantı bekliyor. Silinen notlar AI bağlamına alınmıyor."
                            legacyCount > 0 -> "Bulut hafızası bağlı. Eski yerel notlar otomatik aktarılmadı; veri kaybını önlemek için yerel kayıtta bırakıldı."
                            else -> "Bulut hafızası bağlı."
                        }
                    } catch (e: Exception) {
                        memoryStatus = "Hafıza bağlantı hatası: " + (e.message ?: "Sunucuya ulaşılamadı")
                    }
                } else {
                    memoryStatus = "Hafıza API adresi ve ayrı erişim anahtarı gerekli."
                }
            }
            LalaApp(
                messages, memories, gatewayUrl, clientToken, memoryApiUrl, memoryApiToken, memoryStatus, isSending,
                onSend = { text, fromVoice ->
                    val withUserMessage = messages + ChatMessage(text, true)
                    messages = withUserMessage
                    store.edit().putString(CHAT, encodeMessages(withUserMessage)).apply()
                    isSending = true
                    lifecycleScope.launch {
                        val reply = try {
                            if (gatewayUrl.isNotBlank() && clientToken.isNotBlank()) {
                                withContext(Dispatchers.IO) {
                                    val effectiveToken = authStore.validAccessToken(gatewayUrl) ?: clientToken
                                    val activeMemories = if (memoryApiUrl.isNotBlank() && memoryApiToken.isNotBlank()) {
                                        val memoryToken = authStore.validAccessToken(memoryApiUrl) ?: memoryApiToken
                                        val tombstoneKey = memoryTombstoneKey(
                                            memoryApiUrl, memoryToken,
                                            authSession?.takeIf { it.serverUrl == memoryApiUrl.trimEnd('/') }?.userId.orEmpty()
                                        )
                                        val pending = loadMemoryTombstones(store, tombstoneKey).toMutableSet()
                                        pending.toList().forEach { deletedId ->
                                            try {
                                                deleteRemoteMemory(memoryApiUrl, memoryToken, deletedId)
                                                pending.remove(deletedId)
                                            } catch (_: Exception) {
                                                // Keep the ID excluded from this and subsequent AI requests.
                                            }
                                        }
                                        saveMemoryTombstones(store, tombstoneKey, pending)
                                        memories.filterNot { it.id in pending }
                                    } else memories
                                    requestLalaGateway(
                                        gatewayUrl, effectiveToken, text,
                                        historyAfterMemoryForget(withUserMessage.dropLast(1), chatContextStartIndex),
                                        activeMemories
                                    )
                                }
                            } else {
                                val localContext = if (memoryApiUrl.isBlank()) memories else emptyList()
                                localReply(text, localContext)
                            }
                        } catch (e: Exception) {
                            "Bağlantı hatası: " + (e.message ?: "Sunucuya ulaşılamadı") + ". Ayarları kontrol et."
                        }
                        val updatedMessages = messages + ChatMessage(reply, false)
                        messages = updatedMessages
                        store.edit().putString(CHAT, encodeMessages(updatedMessages)).apply()
                        isSending = false
                    }
                },
                onSpeak = { text ->
                    speechOutput?.speak(text, TextToSpeech.QUEUE_FLUSH, null, "lala-reply")
                },
                authStatus = authStatus,
                onGoogleSignIn = {
                    if (BuildConfig.GOOGLE_WEB_CLIENT_ID.isBlank()) {
                        authStatus = "Google OAuth Web Client ID henüz uygulama derlemesine tanımlanmamış."
                    } else if (gatewayUrl.isBlank()) {
                        authStatus = "Önce HTTPS Worker adresini kaydet."
                    } else {
                        lifecycleScope.launch {
                            authStatus = "Google güvenli oturum açma başlatılıyor…"
                            try {
                                val session = performGoogleSignIn(this@MainActivity, gatewayUrl)
                                withContext(Dispatchers.IO) { authStore.save(session) }
                                authSession = session
                                clientToken = session.accessToken
                                memoryApiToken = session.accessToken
                                if (memoryApiUrl.isBlank()) memoryApiUrl = gatewayUrl
                                authStatus = "Google girişi başarılı. Oturum Android Keystore ile şifrelenerek saklandı."
                            } catch (error: Exception) {
                                authStatus = "Google giriş başarısız: " + (error.message ?: "Bilinmeyen hata")
                            }
                        }
                    }
                },
                onLogout = {
                    lifecycleScope.launch {
                        val previous = authStore.load()
                        try {
                            if (previous != null && previous.serverUrl == gatewayUrl.trimEnd('/') && gatewayUrl.isNotBlank()) {
                                withContext(Dispatchers.IO) { AuthApi.logout(previous.serverUrl, previous.refreshToken) }
                            }
                        } catch (_: Exception) {
                            authStatus = "Sunucu çıkışı doğrulanamadı; yerel oturum kapatılacak."
                        } finally {
                            withContext(Dispatchers.IO) { authStore.clear() }
                            authSession = null
                            clientToken = store.getString(CLIENT_TOKEN, "") ?: ""
                            memoryApiToken = store.getString(MEMORY_API_TOKEN, "") ?: ""
                            authStatus = "Google oturumu bu cihazdan kapatıldı."
                        }
                    }
                },
                onSaveSettings = { url, token, memoryUrl, memoryToken ->
                    gatewayUrl = url.trim().trimEnd('/')
                    val manualClientToken = token.trim().ifBlank { store.getString(CLIENT_TOKEN, "") ?: "" }
                    val manualMemoryToken = memoryToken.trim().ifBlank { store.getString(MEMORY_API_TOKEN, "") ?: manualClientToken }
                    memoryApiUrl = memoryUrl.trim().trimEnd('/').ifBlank { gatewayUrl }
                    clientToken = authSession?.takeIf { it.serverUrl == gatewayUrl }?.accessToken ?: manualClientToken
                    memoryApiToken = authSession?.takeIf { it.serverUrl == memoryApiUrl }?.accessToken ?: manualMemoryToken
                    store.edit().putString(GATEWAY_URL, gatewayUrl)
                        .putString(CLIENT_TOKEN, manualClientToken)
                        .putString(MEMORY_API_URL, memoryApiUrl)
                        .putString(MEMORY_API_TOKEN, manualMemoryToken).apply()
                },
                onAdd = { item ->
                    if (memoryApiUrl.isBlank() || memoryApiToken.isBlank()) {
                        memoryStatus = "Önce Ayarlar bölümünde hafıza API adresini ve anahtarı kaydet."
                    } else {
                        lifecycleScope.launch {
                            memoryStatus = "Hafızaya kaydediliyor…"
                            try {
                                withContext(Dispatchers.IO) { createRemoteMemory(memoryApiUrl, authStore.validAccessToken(memoryApiUrl) ?: memoryApiToken, item) }
                                memories = withContext(Dispatchers.IO) { listRemoteMemories(memoryApiUrl, authStore.validAccessToken(memoryApiUrl) ?: memoryApiToken) }
                                memoryStatus = "Hafıza sunucuya kaydedildi."
                            } catch (e: Exception) {
                                memoryStatus = "Kayıt başarısız: " + (e.message ?: "Sunucu hatası")
                            }
                        }
                    }
                },
                onDelete = { item ->
                    if (isSending) {
                        memoryStatus = "Önce Lala'nın mevcut yanıtı tamamlansın; ardından notu güvenle silebilirsin."
                    } else {
                        lifecycleScope.launch {
                            memoryStatus = "Hafızadan siliniyor…"
                            val effectiveToken = try {
                                withContext(Dispatchers.IO) { authStore.validAccessToken(memoryApiUrl) } ?: memoryApiToken
                            } catch (_: Exception) {
                                memoryApiToken.ifBlank { clientToken }
                            }
                            val tombstoneServerUrl = memoryApiUrl.trimEnd('/').ifBlank { gatewayUrl.trimEnd('/') }
                            val tombstoneKey = memoryTombstoneKey(
                                tombstoneServerUrl, effectiveToken,
                                authSession?.takeIf { it.serverUrl == tombstoneServerUrl }?.userId.orEmpty()
                            )
                            val tombstones = loadMemoryTombstones(store, tombstoneKey).toMutableSet().apply { add(item.id) }
                            chatContextStartIndex = messages.size
                            if (!store.edit()
                                    .putString(tombstoneKey, encodeMemoryTombstones(tombstones))
                                    .putInt(CHAT_CONTEXT_START_INDEX, chatContextStartIndex)
                                    .commit()) {
                                memoryStatus = "Silme işareti güvenli biçimde kaydedilemedi; silme işlemi başlatılmadı."
                                return@launch
                            }
                            memories = memories.filterNot { it.id == item.id }
                            try {
                                withContext(Dispatchers.IO) { deleteRemoteMemory(memoryApiUrl, effectiveToken, item.id) }
                                tombstones.remove(item.id)
                                check(saveMemoryTombstones(store, tombstoneKey, tombstones)) {
                                    "Yerel silme işareti temizlenemedi."
                                }
                                memoryStatus = "Not silindi. Önceki sohbet mesajları yeni AI isteklerine aktarılmayacak."
                            } catch (e: Exception) {
                                memoryStatus = "Silme sunucuda doğrulanamadı. Not AI bağlamından çıkarıldı; yerel silme işareti saklandı ve sonraki bağlantıda yeniden denenecek."
                            }
                        }
                    }
                },
                onClear = {
                    val clearedMessages = listOf(ChatMessage("Sohbet geçmişini temizledik. Buradayım; nasıl yardımcı olayım?", false))
                    messages = clearedMessages
                    chatContextStartIndex = 0
                    store.edit().putString(CHAT, encodeMessages(clearedMessages))
                        .putInt(CHAT_CONTEXT_START_INDEX, chatContextStartIndex).apply()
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

private data class ChatMessage(val text: String, val fromUser: Boolean)
private data class MemoryItem(val id: String, val title: String, val detail: String)
private enum class Tab { Chat, Memory, Settings }

private fun requestLalaGateway(baseUrl: String, token: String, message: String, history: List<ChatMessage>, memories: List<MemoryItem>): String {
    val connection = (URL(baseUrl.trimEnd('/') + "/v1/chat").openConnection() as HttpURLConnection).apply {
        requestMethod = "POST"
        connectTimeout = 15000
        readTimeout = 45000
        doOutput = true
        setRequestProperty("Content-Type", "application/json; charset=utf-8")
        setRequestProperty("Authorization", "Bearer " + token)
    }
    try {
        val historyJson = JSONArray()
        history.takeLast(12).forEach { item ->
            historyJson.put(JSONObject().put("role", if (item.fromUser) "user" else "assistant").put("content", item.text))
        }
        val memoryIdsJson = JSONArray()
        memories.take(20).forEach { item -> memoryIdsJson.put(item.id) }
        val body = JSONObject()
            .put("message", message)
            .put("history", historyJson)
            .put("memory_ids", memoryIdsJson)
        connection.outputStream.use { it.write(body.toString().toByteArray(Charsets.UTF_8)) }
        val status = connection.responseCode
        val stream = if (status in 200..299) connection.inputStream else connection.errorStream
        val response = stream?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }.orEmpty()
        val json = JSONObject(response.ifBlank { "{}" })
        if (status !in 200..299) throw IllegalStateException(json.optJSONObject("error")?.optString("message").orEmpty().ifBlank { "Sunucu HTTP " + status + " hatası verdi" })
        return json.optJSONObject("data")?.optString("reply")?.takeIf { it.isNotBlank() } ?: throw IllegalStateException("Sunucu boş yanıt döndürdü")
    } finally { connection.disconnect() }
}

private fun loadMessages(store: android.content.SharedPreferences): List<ChatMessage> = try {
    val a = JSONArray(store.getString(CHAT, "[]") ?: "[]")
    (0 until a.length()).map { i ->
        val o = a.getJSONObject(i)
        ChatMessage(o.optString("text"), o.optBoolean("fromUser"))
    }
} catch (_: Exception) { emptyList() }

private fun loadMemories(store: android.content.SharedPreferences): List<MemoryItem> = try {
    val a = JSONArray(store.getString(MEMORY, "[]") ?: "[]")
    (0 until a.length()).map { i ->
        val o = a.getJSONObject(i)
        MemoryItem(o.optString("id").ifBlank { java.util.UUID.randomUUID().toString() }, o.optString("title"), o.optString("detail"))
    }
} catch (_: Exception) { emptyList() }

private fun memoryTombstoneKey(serverUrl: String, token: String, userId: String): String {
    val accountKey = userId.ifBlank { sha256Hex(token) }
    return MEMORY_TOMBSTONE_PREFIX + sha256Hex(serverUrl.trimEnd('/') + "|" + accountKey)
}

private fun sha256Hex(value: String): String =
    MessageDigest.getInstance("SHA-256")
        .digest(value.toByteArray(Charsets.UTF_8))
        .joinToString("") { "%02x".format(it) }

private fun loadMemoryTombstones(store: android.content.SharedPreferences, key: String): Set<String> = try {
    val array = JSONArray(store.getString(key, "[]") ?: "[]")
    (0 until array.length()).mapNotNull { index ->
        array.optString(index).takeIf { it.isNotBlank() }
    }.toSet()
} catch (_: Exception) { emptySet() }

private fun encodeMemoryTombstones(ids: Set<String>): String {
    val array = JSONArray()
    ids.sorted().forEach { array.put(it) }
    return array.toString()
}

private fun saveMemoryTombstones(
    store: android.content.SharedPreferences,
    key: String,
    ids: Set<String>
): Boolean {
    val editor = store.edit()
    if (ids.isEmpty()) editor.remove(key) else editor.putString(key, encodeMemoryTombstones(ids))
    return editor.commit()
}

private fun encodeMessages(items: List<ChatMessage>): String {
    val a = JSONArray()
    items.forEach { a.put(JSONObject().put("text", it.text).put("fromUser", it.fromUser)) }
    return a.toString()
}

private fun encodeMemories(items: List<MemoryItem>): String {
    val a = JSONArray()
    items.forEach { a.put(JSONObject().put("id", it.id).put("title", it.title).put("detail", it.detail)) }
    return a.toString()
}

private fun memoryContent(item: MemoryItem): String =
    JSONObject().put("title", item.title).put("detail", item.detail).toString()

private fun parseRemoteMemory(o: JSONObject): MemoryItem {
    val content = JSONObject(o.optString("content", "{}"))
    return MemoryItem(o.optString("id"), content.optString("title"), content.optString("detail"))
}

private fun memoryApiRequest(baseUrl: String, token: String, method: String, path: String, payload: JSONObject? = null): String {
    val connection = (URL(baseUrl.trimEnd('/') + path).openConnection() as HttpURLConnection).apply {
        requestMethod = method
        connectTimeout = 15000
        readTimeout = 20000
        setRequestProperty("Authorization", "Bearer " + token)
        setRequestProperty("Accept", "application/json")
        if (payload != null) {
            doOutput = true
            setRequestProperty("Content-Type", "application/json; charset=utf-8")
        }
    }
    try {
        if (payload != null) connection.outputStream.use { it.write(payload.toString().toByteArray(Charsets.UTF_8)) }
        val status = connection.responseCode
        val stream = if (status in 200..299) connection.inputStream else connection.errorStream
        val response = stream?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }.orEmpty()
        if (status !in 200..299) {
            val detail = try { JSONObject(response).optJSONObject("error")?.optString("message").orEmpty() } catch (_: Exception) { "" }
            throw IllegalStateException(detail.ifBlank { "Hafıza API HTTP " + status })
        }
        return response
    } finally { connection.disconnect() }
}

private fun listRemoteMemories(baseUrl: String, token: String): List<MemoryItem> {
    val envelope = JSONObject(memoryApiRequest(baseUrl, token, "GET", "/v1/memories"))
    val response = envelope.optJSONArray("data") ?: throw IllegalStateException("Hafıza API geçersiz veri döndürdü")
    return (0 until response.length()).map { parseRemoteMemory(response.getJSONObject(it)) }
}

private fun createRemoteMemory(baseUrl: String, token: String, item: MemoryItem) {
    memoryApiRequest(baseUrl, token, "POST", "/v1/memories",
        JSONObject().put("content", memoryContent(item)).put("type", "manual"))
}

private fun deleteRemoteMemory(baseUrl: String, token: String, id: String) {
    memoryApiRequest(baseUrl, token, "DELETE", "/v1/memories/" + id)
}

private fun localReply(input: String, memories: List<MemoryItem>): String {
    val q = input.lowercase(Locale("tr", "TR"))
    val matches = memories.filter { item ->
        (item.title + " " + item.detail).lowercase(Locale("tr", "TR"))
            .split(Regex("[^\\p{L}\\p{N}]+"))
            .filter { it.length >= 4 }
            .any { q.contains(it) }
    }
    return when {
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
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun LalaApp(
    messages: List<ChatMessage>,
    memories: List<MemoryItem>,
    gatewayUrl: String,
    clientToken: String,
    memoryApiUrl: String,
    memoryApiToken: String,
    memoryStatus: String,
    isSending: Boolean,
    authStatus: String,
    onGoogleSignIn: () -> Unit,
    onLogout: () -> Unit,
    onSend: (String, Boolean) -> Unit,
    onSpeak: (String) -> Unit,
    onSaveSettings: (String, String, String, String) -> Unit,
    onAdd: (MemoryItem) -> Unit,
    onDelete: (MemoryItem) -> Unit,
    onClear: () -> Unit
) {
    var tab by remember { mutableStateOf(Tab.Chat) }
    MaterialTheme {
        Scaffold(
            topBar = {
                TopAppBar(title = {
                    Column {
                        Text("Lala360", fontWeight = FontWeight.Bold)
                        Text("Unutmayan yol arkadaşın", style = MaterialTheme.typography.labelSmall)
                    }
                })
            },
            bottomBar = {
                NavigationBar {
                    NavigationBarItem(tab == Tab.Chat, { tab = Tab.Chat },
                        icon = { Text("💬") }, label = { Text("Sohbet") })
                    NavigationBarItem(tab == Tab.Memory, { tab = Tab.Memory },
                        icon = { Text("🔖") }, label = { Text("Hafızam") })
                    NavigationBarItem(tab == Tab.Settings, { tab = Tab.Settings },
                        icon = { Icon(Icons.Default.Settings, null) }, label = { Text("Ayarlar") })
                }
            }
        ) { padding ->
            Surface(Modifier.fillMaxSize().padding(padding)) {
                when (tab) {
                    Tab.Chat -> ChatScreen(messages, onSend, onClear, gatewayUrl.isNotBlank() && clientToken.isNotBlank(), isSending, onSpeak)
                    Tab.Memory -> MemoryScreen(memories, memoryStatus, onAdd, onDelete)
                    Tab.Settings -> GatewaySettingsScreen(gatewayUrl, clientToken, memoryApiUrl, memoryApiToken, authStatus, onGoogleSignIn, onLogout, onSaveSettings)
                }
            }
        }
    }
}

@Composable
private fun ChatScreen(messages: List<ChatMessage>, onSend: (String, Boolean) -> Unit, onClear: () -> Unit, isConnected: Boolean, isSending: Boolean, onSpeak: (String) -> Unit) {
    val context = androidx.compose.ui.platform.LocalContext.current
    var draft by remember { mutableStateOf("") }
    var voiceReplies by remember { mutableStateOf(true) }
    var pendingVoiceReply by remember { mutableStateOf(false) }
    val speechLauncher = rememberLauncherForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        val recognized = result.data?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)?.firstOrNull()?.trim()
        if (!recognized.isNullOrBlank()) {
            pendingVoiceReply = true
            onSend(recognized, true)
        } else {
            Toast.makeText(context, "Konuşma algılanamadı. Tekrar deneyebilirsin.", Toast.LENGTH_SHORT).show()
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
    Column(Modifier.fillMaxSize().padding(16.dp), verticalArrangement = Arrangement.spacedBy(9.dp)) {
        Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer)) {
            Column(Modifier.padding(12.dp)) {
                Text(if (isConnected) "Lala360 AI bağlantısı yapılandırıldı" else "Çevrimdışı geliştirme modu", fontWeight = FontWeight.SemiBold)
                Text(if (isConnected) "Mesajların güvenli bağlantı üzerinden sunucuya iletilir." else "Sohbet ve hafıza bu telefonda saklanır. AI sunucu ayarları yapılınca gerçek yapay zekâ etkinleşir.",
                    style = MaterialTheme.typography.bodySmall)
            }
        }
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = {
                voiceReplies = !voiceReplies
                if (!voiceReplies) pendingVoiceReply = false
            }) {
                Text(if (voiceReplies) "🔊" else "🔇")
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
                    ) { Text(message.text, Modifier.padding(13.dp)) }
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
                    val intent = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                        putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL, RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                        putExtra(RecognizerIntent.EXTRA_LANGUAGE, "tr-TR")
                        putExtra(RecognizerIntent.EXTRA_LANGUAGE_PREFERENCE, "tr-TR")
                        putExtra(RecognizerIntent.EXTRA_PROMPT, "Lala’ya söyle...")
                        putExtra(RecognizerIntent.EXTRA_MAX_RESULTS, 1)
                    }
                    try { speechLauncher.launch(intent) }
                    catch (_: ActivityNotFoundException) {
                        Toast.makeText(context, "Bu telefonda konuşma tanıma hizmeti bulunamadı.", Toast.LENGTH_LONG).show()
                    }
                },
                enabled = !isSending,
                modifier = Modifier.size(48.dp)
            ) { Text("🎙") }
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
    memoryStatus: String,
    onAdd: (MemoryItem) -> Unit,
    onDelete: (MemoryItem) -> Unit
) {
    var dialog by remember { mutableStateOf(false) }
    var title by remember { mutableStateOf("") }
    var detail by remember { mutableStateOf("") }

    if (dialog) {
        AlertDialog(
            onDismissRequest = { dialog = false },
            title = { Text("Hafızaya not ekle") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(9.dp)) {
                    OutlinedTextField(title, { title = it }, label = { Text("Başlık") }, singleLine = true)
                    OutlinedTextField(detail, { detail = it }, label = { Text("Ayrıntı") }, minLines = 3)
                }
            },
            confirmButton = {
                Button(
                    enabled = title.isNotBlank() && detail.isNotBlank(),
                    onClick = {
                        onAdd(MemoryItem("", title.trim(), detail.trim()))
                        title = ""; detail = ""; dialog = false
                    }
                ) { Text("Kaydet") }
            },
            dismissButton = { TextButton(onClick = { dialog = false }) { Text("Vazgeç") } }
        )
    }

    Column(Modifier.fillMaxSize().padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("Hafızam", style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold)
                Text("Elle eklediğin notlar Cloudflare D1 veritabanında saklanır ve AI yanıtlarında bağlam olarak kullanılır.")
            }
            Button(onClick = { dialog = true }) {
                Icon(Icons.Default.Add, contentDescription = null)
                Spacer(Modifier.width(5.dp))
                Text("Ekle")
            }
        }
        Text(memoryStatus, style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.primary)
        if (memories.isEmpty()) {
            Card(Modifier.fillMaxWidth()) {
                Column(Modifier.padding(18.dp)) {
                    Text("Henüz kayıt yok", fontWeight = FontWeight.SemiBold)
                    Spacer(Modifier.height(4.dp))
                    Text("Önemli kişi, tarih veya bilgileri eklemek için Ekle düğmesini kullan.")
                }
            }
        } else {
            LazyColumn(verticalArrangement = Arrangement.spacedBy(9.dp)) {
                items(memories) { item ->
                    Card(Modifier.fillMaxWidth()) {
                        Row(Modifier.fillMaxWidth().padding(14.dp), verticalAlignment = Alignment.CenterVertically) {
                            Column(Modifier.weight(1f)) {
                                Text(item.title, fontWeight = FontWeight.SemiBold)
                                Spacer(Modifier.height(4.dp))
                                Text(item.detail, style = MaterialTheme.typography.bodyMedium)
                            }
                            IconButton(onClick = { onDelete(item) }) {
                                Icon(Icons.Default.Delete, contentDescription = "Notu sil")
                            }
                        }
                    }
                }
            }
        }
        Text(
            "Gizlilik: Hafıza notları Cloudflare D1 üzerinde saklanır. Silme işlemi sunucudaki kaydı kalıcı olarak siler.",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

@Composable
private fun GatewaySettingsScreen(currentUrl: String, currentToken: String, currentMemoryApiUrl: String, currentMemoryApiToken: String, authStatus: String, onGoogleSignIn: () -> Unit, onLogout: () -> Unit, onSave: (String, String, String, String) -> Unit) {
    var url by remember(currentUrl) { mutableStateOf(currentUrl) }
    var token by remember(currentToken) { mutableStateOf(currentToken) }
    var memoryUrl by remember(currentMemoryApiUrl) { mutableStateOf(currentMemoryApiUrl) }
    var memoryToken by remember(currentMemoryApiToken) { mutableStateOf(currentMemoryApiToken) }
    var saved by remember { mutableStateOf(false) }
    Column(Modifier.fillMaxSize().padding(18.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text("Bağlantı ayarları", style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold)
        Text("Google hesabı", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
        Text(authStatus, style = MaterialTheme.typography.bodySmall)
        Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(onClick = onGoogleSignIn, enabled = BuildConfig.GOOGLE_WEB_CLIENT_ID.isNotBlank() && url.trim().startsWith("https://")) {
                Text("Google ile giriş")
            }
            OutlinedButton(onClick = onLogout) { Text("Oturumu kapat") }
        }
        if (BuildConfig.GOOGLE_WEB_CLIENT_ID.isBlank()) {
            Text("Google girişi için GOOGLE_WEB_CLIENT_ID Gradle özelliği tanımlanmalıdır.", style = MaterialTheme.typography.labelSmall)
        }
        Divider()
        Text("Bağlantı için API adresini ve sunucunun imzasını doğruladığı JWT oturum belirtecini gir. Belirteçteki kullanıcı kimliği sunucu tarafından doğrulanır; OpenAI anahtarı buraya girilmez.")
        OutlinedTextField(url, { url = it; saved = false }, modifier = Modifier.fillMaxWidth(), label = { Text("Sunucu adresi") }, placeholder = { Text("https://lala360....workers.dev") }, singleLine = true)
        OutlinedTextField(token, { token = it; saved = false }, modifier = Modifier.fillMaxWidth(), label = { Text("JWT oturum belirteci") }, singleLine = true)
        OutlinedTextField(memoryUrl, { memoryUrl = it; saved = false }, modifier = Modifier.fillMaxWidth(), label = { Text("Kalıcı hafıza API adresi (AI Worker ile aynı)") }, placeholder = { Text("Boş bırakırsan AI sunucusu kullanılır") }, singleLine = true)
        OutlinedTextField(memoryToken, { memoryToken = it; saved = false }, modifier = Modifier.fillMaxWidth(), label = { Text("Hafıza JWT belirteci (AI belirteciyle aynı)") }, singleLine = true)
        Button(onClick = { onSave(url, token, memoryUrl, memoryToken); saved = true }, enabled = url.trim().startsWith("https://") && (memoryUrl.isBlank() || memoryUrl.trim().startsWith("https://")) && (memoryUrl.isBlank() || memoryToken.isNotBlank()), modifier = Modifier.fillMaxWidth()) { Text("Ayarları kaydet") }
        if (saved) Text("✓ Bağlantı ayarları kaydedildi.", color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.SemiBold)
        else Text("Google girişi kullanacaksan yalnızca HTTPS sunucu adresini kaydetmen yeterli. Manuel JWT kullanımı için belirteç alanlarını doldur.", style = MaterialTheme.typography.bodySmall)
        Text("Güvenlik: JWT imzası sunucuda doğrulanır; kullanıcı kimliği istemciden alınmaz. Test belirtecini kimseyle paylaşma ve süreli tut.", style = MaterialTheme.typography.labelSmall, color = MaterialTheme.colorScheme.error)
    }
}

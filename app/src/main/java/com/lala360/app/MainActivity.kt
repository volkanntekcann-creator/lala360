package com.lala360.app

import android.content.Context
import android.net.Uri
import java.io.ByteArrayOutputStream
import java.io.InputStream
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
private const val MEMORY_OUTBOX = "pending_memory_outbox"
private const val GATEWAY_URL = "gateway_url"
private const val MEMORY_SYNC_CONSENT = "memory_sync_consent_enabled"
private const val MEMORY_SYNC_BOUND_ACCOUNT = "memory_sync_bound_account_user_id"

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
        val tokenVault = TokenVault(SharedPreferencesTokenVaultStore(store), AndroidKeystoreTokenCipher())
        val initialClientToken = try {
            tokenVault.load().orEmpty()
        } catch (error: Exception) {
            Toast.makeText(this, "Kayıtlı bağlantı anahtarı açılamadı. Ayarlardan yeniden girmen gerekiyor.", Toast.LENGTH_LONG).show()
            ""
        }
        val sessionVault = SessionTokenVault(
            SharedPreferencesSessionTokenStore(store),
            AndroidKeystoreTokenCipher("lala360_session_tokens_v1")
        )
        val initialSession = try {
            sessionVault.load()
        } catch (error: Exception) {
            Toast.makeText(this, "Lala360 oturumu güvenli depodan okunamadı. Yeniden giriş yapman gerekiyor.", Toast.LENGTH_LONG).show()
            null
        }
        setContent {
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
            var memories by remember {
                mutableStateOf<List<MemoryItem>>(loadMemories(store))
            }
            var pendingMemories by remember {
                mutableStateOf<List<PendingMemory>>(loadPendingMemories(store))
            }
            var gatewayUrl by remember { mutableStateOf(store.getString(GATEWAY_URL, "") ?: "") }
            var clientToken by remember { mutableStateOf(initialClientToken) }
            var session by remember { mutableStateOf(initialSession) }
            var isSigningIn by remember { mutableStateOf(false) }
            var isSending by remember { mutableStateOf(false) }
            var isSyncingMemories by remember { mutableStateOf(false) }
            var memorySyncConsentEnabled by remember { mutableStateOf(store.getBoolean(MEMORY_SYNC_CONSENT, false)) }
            var boundMemoryAccountUserId by remember { mutableStateOf(store.getString(MEMORY_SYNC_BOUND_ACCOUNT, null)) }
            fun startMemorySync() {
                val activeSession = session ?: return
                if (evaluateMemorySyncDecision(activeSession.userId, boundMemoryAccountUserId, memorySyncConsentEnabled) != MemorySyncDecision.ALLOW) return
                if (gatewayUrl.isBlank() || isSyncingMemories) return
                val syncMemories = memories
                val syncPending = pendingMemories
                isSyncingMemories = true
                lifecycleScope.launch {
                    try {
                        val authClient = GoogleSessionClient(this@MainActivity, gatewayUrl, BuildConfig.GOOGLE_WEB_CLIENT_ID)
                        val engine = MemorySyncEngine(
                            HttpMemorySyncTransport(),
                            { refreshToken -> authClient.refreshBlocking(refreshToken) },
                            { refreshed -> sessionVault.save(refreshed) }
                        )
                        val result = withContext(Dispatchers.IO) {
                            engine.sync(gatewayUrl, activeSession, syncMemories, syncPending) {
                                store.getBoolean(MEMORY_SYNC_CONSENT, false) &&
                                    store.getString(MEMORY_SYNC_BOUND_ACCOUNT, null) == activeSession.userId
                            }
                        }
                        val acknowledgedOperations = syncPending.filterNot { it in result.pendingOutbox }
                        val mergedMemories = memories + result.memories.filter { remote ->
                            syncMemories.none { it.id.equals(remote.id, ignoreCase = true) } &&
                                memories.none { it.id.equals(remote.id, ignoreCase = true) }
                        }
                        val mergedPending = pendingMemories.filterNot { it in acknowledgedOperations }
                        val committed = withContext(Dispatchers.IO) {
                            store.edit()
                                .putString(MEMORY, encodeMemories(mergedMemories))
                                .putString(MEMORY_OUTBOX, MemoryOutbox.serialize(mergedPending))
                                .commit()
                        }
                        if (!committed) throw IllegalStateException("Senkronize hafıza telefona kaydedilemedi.")
                        memories = mergedMemories
                        pendingMemories = mergedPending
                        session = result.session
                        if (result.uploaded > 0 || result.deleted > 0 || result.downloaded > 0 || result.conflicts > 0) {
                            Toast.makeText(
                                this@MainActivity,
                                "Hafıza eşitlendi: ${result.uploaded} gönderildi, ${result.deleted} silindi, ${result.downloaded} alındı, ${result.conflicts} çakışma.",
                                Toast.LENGTH_LONG
                            ).show()
                        }
                    } catch (error: Exception) {
                        Toast.makeText(
                            this@MainActivity,
                            "Hafıza eşitlenemedi; yerel kayıtların korundu. ${error.message ?: "Bağlantı hatası"}",
                            Toast.LENGTH_LONG
                        ).show()
                    } finally {
                        isSyncingMemories = false
                        if (session != null && pendingMemories.any { it !in syncPending }) {
                            startMemorySync()
                        }
                    }
                }
            }
            LaunchedEffect(session?.accessToken, gatewayUrl, memorySyncConsentEnabled, boundMemoryAccountUserId) {
                if (session != null && gatewayUrl.isNotBlank()) startMemorySync()
            }
            LalaApp(
                messages, memories, pendingMemories, gatewayUrl, clientToken, session?.userId,
                memorySyncConsentEnabled, boundMemoryAccountUserId, isSigningIn, isSending,
                onSend = { text, fromVoice ->
                    val withUserMessage = messages + ChatMessage(text, true)
                    messages = withUserMessage
                    store.edit().putString(CHAT, encodeMessages(withUserMessage)).apply()
                    isSending = true
                    lifecycleScope.launch {
                        val reply = try {
                            if (gatewayUrl.isNotBlank() && clientToken.isNotBlank()) {
                                withContext(Dispatchers.IO) {
                                    requestLalaGateway(gatewayUrl, clientToken, text, withUserMessage.dropLast(1), memories)
                                }
                            } else localReply(text, memories)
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
                onGoogleSignIn = {
                    if (gatewayUrl.isBlank()) {
                        Toast.makeText(this@MainActivity, "Önce sunucu adresini kaydet.", Toast.LENGTH_LONG).show()
                    } else {
                        lifecycleScope.launch {
                            isSigningIn = true
                            try {
                                val newSession = GoogleSessionClient(
                                    this@MainActivity, gatewayUrl, BuildConfig.GOOGLE_WEB_CLIENT_ID
                                ).signIn()
                                val saved = withContext(Dispatchers.IO) { sessionVault.save(newSession) }
                                if (!saved) throw IllegalStateException("Oturum telefona güvenli kaydedilemedi.")
                                session = newSession
                                Toast.makeText(this@MainActivity, "Lala360 hesabınla giriş yaptın.", Toast.LENGTH_LONG).show()
                            } catch (error: Exception) {
                                val reason = error.message ?: "Bilinmeyen hata"
                                Toast.makeText(this@MainActivity, "Google girişi tamamlanamadı: " + reason, Toast.LENGTH_LONG).show()
                            } finally {
                                isSigningIn = false
                            }
                        }
                    }
                },
                onMemorySyncConsentChanged = { enabled ->
                    if (!enabled) {
                        val saved = store.edit().putBoolean(MEMORY_SYNC_CONSENT, false).commit()
                        if (saved) memorySyncConsentEnabled = false
                        else Toast.makeText(this@MainActivity, "Senkronizasyon izni kapatılamadı; mevcut ayar korundu.", Toast.LENGTH_LONG).show()
                    } else {
                        val activeUserId = session?.userId?.trim().orEmpty()
                        val boundUserId = boundMemoryAccountUserId?.trim().orEmpty()
                        when {
                            activeUserId.isBlank() -> Toast.makeText(this@MainActivity, "Önce Lala360 hesabına giriş yapmalısın.", Toast.LENGTH_LONG).show()
                            boundUserId.isNotBlank() && boundUserId != activeUserId -> Toast.makeText(this@MainActivity, "Bu telefondaki hafıza başka bir hesaba bağlı. Hesaplar arasında otomatik aktarım engellendi.", Toast.LENGTH_LONG).show()
                            else -> {
                                val saved = store.edit()
                                    .putBoolean(MEMORY_SYNC_CONSENT, true)
                                    .putString(MEMORY_SYNC_BOUND_ACCOUNT, activeUserId)
                                    .commit()
                                if (saved) {
                                    memorySyncConsentEnabled = true
                                    boundMemoryAccountUserId = activeUserId
                                    startMemorySync()
                                } else Toast.makeText(this@MainActivity, "Senkronizasyon izni kaydedilemedi; aktarım kapalı kaldı.", Toast.LENGTH_LONG).show()
                            }
                        }
                    }
                },
                onSignOut = {
                    val activeSession = session
                    lifecycleScope.launch {
                        if (activeSession != null && gatewayUrl.isNotBlank()) {
                            try {
                                GoogleSessionClient(this@MainActivity, gatewayUrl, BuildConfig.GOOGLE_WEB_CLIENT_ID)
                                    .logout(activeSession.refreshToken)
                            } catch (_: Exception) {
                                Toast.makeText(this@MainActivity, "Sunucu oturumu iptal edilemedi; telefondaki oturum temizleniyor.", Toast.LENGTH_LONG).show()
                            }
                        }
                        val cleared = withContext(Dispatchers.IO) { sessionVault.clear() }
                        if (cleared) session = null
                        else Toast.makeText(this@MainActivity, "Oturum telefondan silinemedi.", Toast.LENGTH_LONG).show()
                    }
                },
                onSaveSettings = { url, token ->
                    val normalizedUrl = url.trim().trimEnd('/')
                    val normalizedToken = token.trim()
                    val saved = try {
                        tokenVault.save(normalizedToken)
                    } catch (error: Exception) {
                        Toast.makeText(this@MainActivity, "Anahtar güvenli kaydedilemedi: ${error.message ?: "Güvenlik deposu hatası"}", Toast.LENGTH_LONG).show()
                        false
                    }
                    if (saved) {
                        gatewayUrl = normalizedUrl
                        clientToken = normalizedToken
                        store.edit().putString(GATEWAY_URL, gatewayUrl).apply()
                    } else if (normalizedToken.isNotBlank()) {
                        Toast.makeText(this@MainActivity, "Ayarlar kaydedilemedi; mevcut kayıt korunuyor.", Toast.LENGTH_LONG).show()
                    }
                    saved
                },
                onAdd = { item ->
                    val alreadyQueued = pendingMemories.any { it.id == item.id }
                    if (alreadyQueued) {
                        true
                    } else if (pendingMemories.size >= MemoryOutbox.MAX_PENDING_RECORDS) {
                        false
                    } else {
                        val updatedMemories = listOf(item) + memories
                        val updatedPending = MemoryOutbox.enqueue(pendingMemories, PendingMemory(item.id, item.title, item.detail, System.currentTimeMillis()))
                        val committed = store.edit()
                            .putString(MEMORY, encodeMemories(updatedMemories))
                            .putString(MEMORY_OUTBOX, MemoryOutbox.serialize(updatedPending))
                            .commit()
                        if (committed) {
                            memories = updatedMemories
                            pendingMemories = updatedPending
                            startMemorySync()
                        }
                        committed
                    }
                },
                onDelete = { item ->
                    val tombstone = PendingMemory(item.id, "", "", System.currentTimeMillis(), MemoryOperation.DELETE)
                    val updatedPending = MemoryOutbox.enqueue(pendingMemories, tombstone)
                    if (updatedPending.none { it == tombstone }) {
                        Toast.makeText(this@MainActivity, "Silme kuyruğu dolu. Mevcut hafıza silinmedi; önce eşitleme tamamlanmalı.", Toast.LENGTH_LONG).show()
                    } else {
                        val updatedMemories = memories.filterNot { it.id == item.id }
                        val committed = store.edit()
                            .putString(MEMORY, encodeMemories(updatedMemories))
                            .putString(MEMORY_OUTBOX, MemoryOutbox.serialize(updatedPending))
                            .commit()
                        if (committed) {
                            memories = updatedMemories
                            pendingMemories = updatedPending
                            startMemorySync()
                        } else {
                            Toast.makeText(this@MainActivity, "Silme kaydedilemedi; hafıza korundu.", Toast.LENGTH_LONG).show()
                        }
                    }
                },
                onClear = {
                    val clearedMessages = listOf(ChatMessage("Sohbet geçmişini temizledik. Buradayım; nasıl yardımcı olayım?", false))
                    messages = clearedMessages
                    store.edit().putString(CHAT, encodeMessages(clearedMessages)).apply()
                },
                onExportBackup = { uri ->
                    lifecycleScope.launch {
                        try {
                            val backup = MemoryBackup.encode(memories, pendingMemories)
                            withContext(Dispatchers.IO) {
                                val output = contentResolver.openOutputStream(uri)
                                    ?: throw IllegalStateException("Yedek dosyası yazmak için açılamadı.")
                                output.bufferedWriter(Charsets.UTF_8).use { it.write(backup) }
                            }
                            Toast.makeText(this@MainActivity, "Lala360 hafıza yedeği oluşturuldu.", Toast.LENGTH_LONG).show()
                        } catch (error: Exception) {
                            Toast.makeText(this@MainActivity, "Yedek oluşturulamadı: ${error.message ?: "Dosya hatası"}", Toast.LENGTH_LONG).show()
                        }
                    }
                },
                onImportBackup = { uri ->
                    lifecycleScope.launch {
                        try {
                            val raw = withContext(Dispatchers.IO) {
                                val input = contentResolver.openInputStream(uri)
                                    ?: throw IllegalStateException("Yedek dosyası okunmak için açılamadı.")
                                input.use { readUtf8Limited(it) }
                            }
                            val incoming = MemoryBackup.decode(raw)
                            val merged = MemoryBackup.merge(memories, pendingMemories, incoming)
                            val committed = withContext(Dispatchers.IO) {
                                store.edit()
                                    .putString(MEMORY, encodeMemories(merged.memories))
                                    .putString(MEMORY_OUTBOX, MemoryOutbox.serialize(merged.pendingOutbox))
                                    .commit()
                            }
                            if (!committed) throw IllegalStateException("Birleştirilmiş hafıza telefona kaydedilemedi.")
                            memories = merged.memories
                            pendingMemories = merged.pendingOutbox
                            startMemorySync()
                            Toast.makeText(
                                this@MainActivity,
                                "Yedek aktarıldı: ${merged.memoriesAdded} yeni not, ${merged.memoriesSkippedAsDuplicates} tekrar, ${merged.conflictingMemoryIds.size} çakışma, ${merged.pendingAdded} bekleyen kayıt eklendi.",
                                Toast.LENGTH_LONG
                            ).show()
                        } catch (error: Exception) {
                            Toast.makeText(this@MainActivity, "Yedek içe aktarılamadı: ${error.message ?: "Dosya hatası"}. Mevcut hafızan değiştirilmedi.", Toast.LENGTH_LONG).show()
                        }
                    }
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
internal data class MemoryItem(val title: String, val detail: String, val id: String = UUID.randomUUID().toString())
private enum class Tab { Chat, Memory, Settings }

private fun requestLalaGateway(baseUrl: String, token: String, message: String, history: List<ChatMessage>, memories: List<MemoryItem>): String {
    val connection = (URL(baseUrl.trimEnd('/') + "/chat").openConnection() as HttpURLConnection).apply {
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
        val memoriesJson = JSONArray()
        memories.take(20).forEach { item ->
            memoriesJson.put(JSONObject()
                .put("title", item.title.take(100))
                .put("detail", item.detail.take(500)))
        }
        val body = JSONObject()
            .put("message", message)
            .put("history", historyJson)
            .put("memories", memoriesJson)
        connection.outputStream.use { it.write(body.toString().toByteArray(Charsets.UTF_8)) }
        val status = connection.responseCode
        val stream = if (status in 200..299) connection.inputStream else connection.errorStream
        val response = stream?.bufferedReader(Charsets.UTF_8)?.use { it.readText() }.orEmpty()
        val json = JSONObject(response.ifBlank { "{}" })
        if (status !in 200..299) throw IllegalStateException(json.optString("error").ifBlank { "Sunucu HTTP " + status + " hatası verdi" })
        return json.optString("reply").takeIf { it.isNotBlank() } ?: throw IllegalStateException("Sunucu boş yanıt döndürdü")
    } finally { connection.disconnect() }
}

private fun readUtf8Limited(input: InputStream): String {
    val output = ByteArrayOutputStream()
    val buffer = ByteArray(8192)
    var total = 0
    while (true) {
        val count = input.read(buffer)
        if (count < 0) break
        total += count
        require(total <= MemoryBackup.MAX_FILE_BYTES) { "Yedek dosyası 5 MB sınırını aşıyor." }
        output.write(buffer, 0, count)
    }
    return String(output.toByteArray(), Charsets.UTF_8)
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
    var assignedLegacyIds = false
    val restored = (0 until a.length()).map { i ->
        val o = a.getJSONObject(i)
        val existingId = o.optString("id")
        if (existingId.isBlank()) assignedLegacyIds = true
        MemoryItem(o.optString("title"), o.optString("detail"), existingId.ifBlank { UUID.randomUUID().toString() })
    }
    // Persist generated IDs once so backup/restore identities remain stable across restarts.
    if (assignedLegacyIds) store.edit().putString(MEMORY, encodeMemories(restored)).commit()
    restored
} catch (_: Exception) { emptyList() }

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

private fun loadPendingMemories(store: android.content.SharedPreferences): List<PendingMemory> =
    MemoryOutbox.deserialize(store.getString(MEMORY_OUTBOX, "") ?: "")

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
    pendingMemories: List<PendingMemory>,
    gatewayUrl: String,
    clientToken: String,
    sessionUserId: String?,
    memorySyncConsentEnabled: Boolean,
    boundMemoryAccountUserId: String?,
    isSigningIn: Boolean,
    isSending: Boolean,
    onSend: (String, Boolean) -> Unit,
    onSpeak: (String) -> Unit,
    onSaveSettings: (String, String) -> Boolean,
    onGoogleSignIn: () -> Unit,
    onSignOut: () -> Unit,
    onMemorySyncConsentChanged: (Boolean) -> Unit,
    onAdd: (MemoryItem) -> Boolean,
    onDelete: (MemoryItem) -> Unit,
    onClear: () -> Unit,
    onExportBackup: (Uri) -> Unit,
    onImportBackup: (Uri) -> Unit
) {
    var tab by remember { mutableStateOf(Tab.Chat) }
    val exportBackupLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.CreateDocument("application/json")
    ) { uri -> if (uri != null) onExportBackup(uri) }
    val importBackupLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri -> if (uri != null) onImportBackup(uri) }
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
                        icon = { Icon(Icons.Default.ChatBubble, null) }, label = { Text("Sohbet") })
                    NavigationBarItem(tab == Tab.Memory, { tab = Tab.Memory },
                        icon = { Icon(Icons.Default.Bookmark, null) }, label = { Text("Hafızam") })
                    NavigationBarItem(tab == Tab.Settings, { tab = Tab.Settings },
                        icon = { Icon(Icons.Default.Settings, null) }, label = { Text("Ayarlar") })
                }
            }
        ) { padding ->
            Surface(Modifier.fillMaxSize().padding(padding)) {
                when (tab) {
                    Tab.Chat -> ChatScreen(messages, onSend, onClear, gatewayUrl.isNotBlank() && clientToken.isNotBlank(), isSending, onSpeak)
                    Tab.Memory -> MemoryScreen(
                        memories,
                        pendingMemories.map { it.id }.toSet(),
                        onAdd,
                        onDelete,
                        onExportBackup = { exportBackupLauncher.launch("lala360-memory-backup.json") },
                        onImportBackup = { importBackupLauncher.launch(arrayOf("application/json", "text/json", "*/*")) }
                    )
                    Tab.Settings -> GatewaySettingsScreen(
                        gatewayUrl, clientToken, sessionUserId, memorySyncConsentEnabled, boundMemoryAccountUserId,
                        isSigningIn, onSaveSettings, onGoogleSignIn, onSignOut, onMemorySyncConsentChanged
                    )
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
            ) { Icon(Icons.Default.Mic, contentDescription = "Konuşarak mesaj gönder") }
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
    pendingMemoryIds: Set<String>,
    onAdd: (MemoryItem) -> Boolean,
    onDelete: (MemoryItem) -> Unit,
    onExportBackup: () -> Unit,
    onImportBackup: () -> Unit
) {
    var dialog by remember { mutableStateOf(false) }
    var title by remember { mutableStateOf("") }
    var detail by remember { mutableStateOf("") }
    var saveError by remember { mutableStateOf(false) }

    if (dialog) {
        AlertDialog(
            onDismissRequest = { dialog = false },
            title = { Text("Hafızaya not ekle") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(9.dp)) {
                    OutlinedTextField(title, { title = it; saveError = false }, label = { Text("Başlık") }, singleLine = true)
                    OutlinedTextField(detail, { detail = it; saveError = false }, label = { Text("Ayrıntı") }, minLines = 3)
                    if (saveError) Text(
                        "Bekleyen hafıza kuyruğu dolu (en fazla 500 kayıt) veya kayıt telefona yazılamadı. Notun silinmedi; alanları temizlemeden yer açıp tekrar dene.",
                        color = MaterialTheme.colorScheme.error,
                        style = MaterialTheme.typography.bodySmall
                    )
                }
            },
            confirmButton = {
                Button(
                    enabled = title.isNotBlank() && detail.isNotBlank(),
                    onClick = {
                        val saved = onAdd(MemoryItem(title.trim(), detail.trim()))
                        val draftResult = applyMemoryDraftSaveResult(title, detail, saved)
                        title = draftResult.title
                        detail = draftResult.detail
                        saveError = draftResult.showError
                        if (saved) dialog = false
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
                Text("Eklediğin notlar telefonda saklanır ve AI yanıtlarında bağlam olarak kullanılır.")
            }
            Button(onClick = { dialog = true }) {
                Icon(Icons.Default.Add, contentDescription = null)
                Spacer(Modifier.width(5.dp))
                Text("Ekle")
            }
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(onClick = onImportBackup, modifier = Modifier.weight(1f)) {
                Text("Yedekten geri yükle")
            }
            Button(onClick = onExportBackup, modifier = Modifier.weight(1f)) {
                Text("Yedek oluştur")
            }
        }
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
                                if (item.id in pendingMemoryIds) {
                                    Spacer(Modifier.height(5.dp))
                                    Text("Sunucuya aktarılmayı bekliyor", color = MaterialTheme.colorScheme.tertiary, style = MaterialTheme.typography.labelSmall)
                                }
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
            "Gizlilik: Notlar telefonda saklanır; AI yanıtı isterken en fazla 20 not güvenli bağlantı üzerinden sunucuya gönderilir. Yedek yalnızca hafıza notları ve bekleyen aktarım kuyruğunu içerir; sohbetler, bağlantı adresi ve erişim anahtarları dışarı aktarılmaz.",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

@Composable
private fun GatewaySettingsScreen(
    currentUrl: String,
    currentToken: String,
    sessionUserId: String?,
    memorySyncConsentEnabled: Boolean,
    boundMemoryAccountUserId: String?,
    isSigningIn: Boolean,
    onSave: (String, String) -> Boolean,
    onGoogleSignIn: () -> Unit,
    onSignOut: () -> Unit,
    onMemorySyncConsentChanged: (Boolean) -> Unit
) {
    var url by remember(currentUrl) { mutableStateOf(currentUrl) }
    var token by remember(currentToken) { mutableStateOf(currentToken) }
    var saved by remember { mutableStateOf(false) }
    Column(Modifier.fillMaxSize().padding(18.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
        Text("Bağlantı ayarları", style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold)
        Text("Gerçek yapay zekâ bağlantısı için Cloudflare Worker adresini ve mevcut geliştirme anahtarını kullan. Google hesabı Lala360 oturumu için ayrıca doğrulanır.")
        OutlinedTextField(url, { url = it; saved = false }, modifier = Modifier.fillMaxWidth(), label = { Text("Sunucu adresi") }, placeholder = { Text("https://lala360....workers.dev") }, singleLine = true)
        OutlinedTextField(token, { token = it; saved = false }, modifier = Modifier.fillMaxWidth(), label = { Text("Mevcut geliştirme bağlantı anahtarı") }, singleLine = true)
        Button(onClick = { saved = onSave(url, token) }, enabled = url.trim().startsWith("https://") && token.isNotBlank(), modifier = Modifier.fillMaxWidth()) { Text("Ayarları kaydet") }
        if (saved) Text("✓ Bağlantı ayarları kaydedildi.", color = MaterialTheme.colorScheme.primary, fontWeight = FontWeight.SemiBold)
        Divider()
        Text("Lala360 hesabı", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
        if (sessionUserId.isNullOrBlank()) {
            Button(
                onClick = onGoogleSignIn,
                enabled = !isSigningIn && url.trim().startsWith("https://") && BuildConfig.GOOGLE_WEB_CLIENT_ID.isNotBlank(),
                modifier = Modifier.fillMaxWidth()
            ) {
                if (isSigningIn) CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp)
                else Text("Google ile giriş yap")
            }
            if (BuildConfig.GOOGLE_WEB_CLIENT_ID.isBlank()) {
                Text("Google OAuth Web Client ID henüz yapılandırılmadı. Bu değer Google Cloud Console kurulumu tamamlandıktan sonra derleme ayarı olarak eklenecek.", style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
            } else {
                Text("Google kimliği sunucuda doğrulanır; Lala360 oturum anahtarları telefonda Android Keystore ile şifrelenir.", style = MaterialTheme.typography.bodySmall)
            }
        } else {
            Text("Lala360 oturumu açık.", style = MaterialTheme.typography.bodySmall)
            OutlinedButton(onClick = onSignOut, modifier = Modifier.fillMaxWidth()) { Text("Lala360 oturumunu kapat") }
        }
        Divider()
        Text("Hafıza senkronizasyon izni", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.SemiBold)
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("Hafızalarımı bu hesapla eşitle")
                Text("Kapalıyken notlar yalnızca telefonda kalır. Açık izin, hafıza notlarının bu Lala360 hesabına aktarılmasına izin verir.", style = MaterialTheme.typography.bodySmall)
            }
            Switch(
                checked = memorySyncConsentEnabled,
                onCheckedChange = onMemorySyncConsentChanged,
                enabled = memorySyncConsentEnabled || (!sessionUserId.isNullOrBlank() &&
                    (boundMemoryAccountUserId.isNullOrBlank() || boundMemoryAccountUserId == sessionUserId))
            )
        }
        if (!boundMemoryAccountUserId.isNullOrBlank() && boundMemoryAccountUserId != sessionUserId) {
            Text("Bu cihazdaki hafıza başka bir Lala360 hesabına bağlı. Hesaplar arası veri karışmasını önlemek için eşitleme engellendi.", color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
        }
        Text("İzni kapatmak gelecekteki aktarımı durdurur; daha önce sunucuya gönderilmiş hafızaları silmez. Bu işlem mevcut hesap bağını korur.", style = MaterialTheme.typography.labelSmall)
    }
}

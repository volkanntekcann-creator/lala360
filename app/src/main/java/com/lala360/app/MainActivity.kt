package com.lala360.app

import android.content.Context
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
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
import androidx.compose.material.icons.filled.Send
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

private const val PREFS = "lala360_local_data"
private const val CHAT = "chat_messages"
private const val MEMORY = "saved_memories"

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val store = getSharedPreferences(PREFS, Context.MODE_PRIVATE)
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
            LalaApp(
                messages, memories,
                onSend = { text ->
                    val reply = try {
                        localReply(text, memories)
                    } catch (_: Exception) {
                        "Mesajını aldım. Yanıtı oluştururken beklenmeyen bir sorun oluştu. Tekrar deneyebilir misin?"
                    }
                    val updatedMessages = messages + ChatMessage(text, true) + ChatMessage(reply, false)
                    messages = updatedMessages
                    store.edit().putString(CHAT, encodeMessages(updatedMessages)).apply()
                },
                onAdd = { item ->
                    val updatedMemories = listOf(item) + memories
                    memories = updatedMemories
                    store.edit().putString(MEMORY, encodeMemories(updatedMemories)).apply()
                },
                onDelete = { item ->
                    val updatedMemories = memories - item
                    memories = updatedMemories
                    store.edit().putString(MEMORY, encodeMemories(updatedMemories)).apply()
                },
                onClear = {
                    val clearedMessages = listOf(ChatMessage("Sohbet geçmişini temizledik. Buradayım; nasıl yardımcı olayım?", false))
                    messages = clearedMessages
                    store.edit().putString(CHAT, encodeMessages(clearedMessages)).apply()
                }
            )
        }
    }
}

private data class ChatMessage(val text: String, val fromUser: Boolean)
private data class MemoryItem(val title: String, val detail: String)
private enum class Tab { Chat, Memory }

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
        MemoryItem(o.optString("title"), o.optString("detail"))
    }
} catch (_: Exception) { emptyList() }

private fun encodeMessages(items: List<ChatMessage>): String {
    val a = JSONArray()
    items.forEach { a.put(JSONObject().put("text", it.text).put("fromUser", it.fromUser)) }
    return a.toString()
}

private fun encodeMemories(items: List<MemoryItem>): String {
    val a = JSONArray()
    items.forEach { a.put(JSONObject().put("title", it.title).put("detail", it.detail)) }
    return a.toString()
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
            "Bu sürümde sohbet geçmişini saklayabilir, Hafızam bölümüne not ekleyip silebilir ve kayıtlı notlarında basit arama yapabilirim. Serbest ve kapsamlı cevaplar için sonraki aşamada OpenAI bağlantısı kurulacak."
        else ->
            "Mesajını aldım. Bu ücretsiz geliştirme sürümünde henüz gerçek yapay zekâ bağlantısı olmadığı için serbest bir cevap üretemiyorum. İstersen Hafızam bölümüne önemli bilgilerini kaydedebilir veya 'Neleri hatırlıyorsun?' diye sorabilirsin."
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun LalaApp(
    messages: List<ChatMessage>,
    memories: List<MemoryItem>,
    onSend: (String) -> Unit,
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
                        icon = { Icon(Icons.Default.ChatBubble, null) }, label = { Text("Sohbet") })
                    NavigationBarItem(tab == Tab.Memory, { tab = Tab.Memory },
                        icon = { Icon(Icons.Default.Bookmark, null) }, label = { Text("Hafızam") })
                }
            }
        ) { padding ->
            Surface(Modifier.fillMaxSize().padding(padding)) {
                if (tab == Tab.Chat) ChatScreen(messages, onSend, onClear)
                else MemoryScreen(memories, onAdd, onDelete)
            }
        }
    }
}

@Composable
private fun ChatScreen(messages: List<ChatMessage>, onSend: (String) -> Unit, onClear: () -> Unit) {
    var draft by remember { mutableStateOf("") }
    val listState = rememberLazyListState()
    LaunchedEffect(messages.size) {
        if (messages.isNotEmpty()) listState.animateScrollToItem(messages.lastIndex)
    }
    Column(Modifier.fillMaxSize().padding(16.dp), verticalArrangement = Arrangement.spacedBy(9.dp)) {
        Card(colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer)) {
            Column(Modifier.padding(12.dp)) {
                Text("Çevrimdışı geliştirme modu", fontWeight = FontWeight.SemiBold)
                Text("Sohbet ve hafıza bu telefonda saklanır. Gerçek yapay zekâ bağlantısı henüz etkin değil.",
                    style = MaterialTheme.typography.bodySmall)
            }
        }
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.End) {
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
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedTextField(
                value = draft, onValueChange = { draft = it },
                modifier = Modifier.weight(1f),
                placeholder = { Text("Lala'ya bir şey yaz...") }, maxLines = 4
            )
            Button(
                onClick = {
                    val value = draft.trim()
                    if (value.isNotEmpty()) { onSend(value); draft = "" }
                },
                enabled = draft.isNotBlank(), modifier = Modifier.size(52.dp)
            ) { Icon(Icons.Default.Send, contentDescription = "Gönder") }
        }
    }
}

@Composable
private fun MemoryScreen(
    memories: List<MemoryItem>,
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
                        onAdd(MemoryItem(title.trim(), detail.trim()))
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
                Text("Eklediğin notlar bu telefonda saklanır.")
            }
            Button(onClick = { dialog = true }) {
                Icon(Icons.Default.Add, contentDescription = null)
                Spacer(Modifier.width(5.dp))
                Text("Ekle")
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
            "Gizlilik: Bu sürüm notları yalnızca uygulamanın yerel alanında tutar. Uygulama verilerini silersen kayıtlar da silinir.",
            style = MaterialTheme.typography.labelSmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
    }
}

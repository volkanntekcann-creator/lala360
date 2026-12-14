package com.lala360.app

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Bookmark
import androidx.compose.material.icons.filled.ChatBubble
import androidx.compose.material.icons.filled.Send
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent { Lala360App() }
    }
}

private enum class AppTab { Chat, Memory }

private data class ChatMessage(val text: String, val fromUser: Boolean)
private data class MemoryItem(val title: String, val detail: String)

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun Lala360App() {
    var selectedTab by remember { mutableStateOf(AppTab.Chat) }
    val messages = remember {
        mutableStateListOf(
            ChatMessage("Merhaba! Ben Lala. Birlikte hatırlamak istediğin şeyleri düzenleyebiliriz.", false)
        )
    }

    MaterialTheme {
        Scaffold(
            topBar = {
                TopAppBar(
                    title = {
                        Column {
                            Text("Lala360", fontWeight = FontWeight.Bold)
                            Text("Unutmayan yol arkadaşın", style = MaterialTheme.typography.labelSmall)
                        }
                    }
                )
            },
            bottomBar = {
                NavigationBar {
                    NavigationBarItem(
                        selected = selectedTab == AppTab.Chat,
                        onClick = { selectedTab = AppTab.Chat },
                        icon = { Icon(Icons.Default.ChatBubble, contentDescription = null) },
                        label = { Text("Sohbet") }
                    )
                    NavigationBarItem(
                        selected = selectedTab == AppTab.Memory,
                        onClick = { selectedTab = AppTab.Memory },
                        icon = { Icon(Icons.Default.Bookmark, contentDescription = null) },
                        label = { Text("Hafızam") }
                    )
                }
            }
        ) { padding ->
            Surface(
                modifier = Modifier.fillMaxSize().padding(padding),
                color = MaterialTheme.colorScheme.background
            ) {
                when (selectedTab) {
                    AppTab.Chat -> ChatScreen(messages = messages)
                    AppTab.Memory -> MemoryScreen()
                }
            }
        }
    }
}

@Composable
private fun ChatScreen(messages: List<ChatMessage>) {
    var draft by remember { mutableStateOf("") }

    Column(
        modifier = Modifier.fillMaxSize().padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Card(
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.secondaryContainer)
        ) {
            Text(
                "Lala şu anda ilk prototipinde. Yazılı sohbet ekranı hazır; yapay zekâ bağlantısı ve kalıcı hafıza henüz eklenmedi.",
                modifier = Modifier.padding(14.dp),
                style = MaterialTheme.typography.bodySmall
            )
        }

        LazyColumn(
            modifier = Modifier.weight(1f).fillMaxWidth(),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            items(messages) { message ->
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = if (message.fromUser) Arrangement.End else Arrangement.Start
                ) {
                    Card(
                        shape = RoundedCornerShape(18.dp),
                        colors = CardDefaults.cardColors(
                            containerColor = if (message.fromUser)
                                MaterialTheme.colorScheme.primaryContainer
                            else MaterialTheme.colorScheme.surfaceVariant
                        )
                    ) {
                        Text(message.text, modifier = Modifier.padding(12.dp))
                    }
                }
            }
        }

        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedTextField(
                value = draft,
                onValueChange = { draft = it },
                modifier = Modifier.weight(1f),
                placeholder = { Text("Lala'ya bir şey yaz...") },
                maxLines = 3
            )
            Button(
                onClick = {
                    val value = draft.trim()
                    if (value.isNotEmpty() && messages is androidx.compose.runtime.snapshots.SnapshotStateList<*>) {
                        @Suppress("UNCHECKED_CAST")
                        (messages as androidx.compose.runtime.snapshots.SnapshotStateList<ChatMessage>)
                            .add(ChatMessage(value, true))
                        draft = ""
                    }
                },
                enabled = draft.isNotBlank(),
                modifier = Modifier.size(52.dp)
            ) {
                Icon(Icons.Default.Send, contentDescription = "Gönder")
            }
        }
    }
}

@Composable
private fun MemoryScreen() {
    val examples = listOf(
        MemoryItem("Kişiler", "Önemli kişileri ve ilişkilerini burada tutacağız."),
        MemoryItem("Olaylar ve tarihler", "Doğum günleri, görüşmeler ve önemli günler."),
        MemoryItem("Görevler ve hatırlatmalar", "Tarihli işleri ve takip edilmesi gerekenleri düzenle.")
    )

    Column(
        modifier = Modifier.fillMaxSize().padding(16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Text("Hafızam", style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold)
        Text("Lala'nın senin onayınla saklayacağı bilgiler.")
        examples.forEach { item ->
            Card(modifier = Modifier.fillMaxWidth()) {
                Column(modifier = Modifier.padding(16.dp)) {
                    Text(item.title, fontWeight = FontWeight.SemiBold)
                    Spacer(modifier = Modifier.size(4.dp))
                    Text(item.detail, style = MaterialTheme.typography.bodyMedium)
                }
            }
        }
        Text(
            "Not: Bu alan şu an arayüz taslağıdır; bilgiler henüz cihaza veya sunucuya kaydedilmez.",
            style = MaterialTheme.typography.labelSmall,
            color = Color.Gray
        )
    }
}

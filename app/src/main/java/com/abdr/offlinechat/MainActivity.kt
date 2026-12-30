package com.abdr.offlinechat

import android.Manifest
import android.app.Activity
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.PowerManager
import android.provider.OpenableColumns
import android.provider.Settings
import android.speech.RecognizerIntent
import android.speech.tts.TextToSpeech
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.Send
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

// أبيض وأسود فقط، شكل واتساب
private val Ink = Color(0xFF0A0A0A)
private val Paper = Color(0xFFFFFFFF)
private val GreyBg = Color(0xFFF0F0F0)
private val GreyLine = Color(0xFFD9D9D9)
private val GreyText = Color(0xFF5A5A5A)
private val MyBubble = Color(0xFF111111)
private val TheirBubble = Color(0xFFFFFFFF)

class MainActivity : ComponentActivity() {
    companion object { var openChatId by mutableStateOf<Long?>(null) }
    override fun onStart() { super.onStart(); AppState.foreground = true }
    override fun onStop() { AppState.foreground = false; super.onStop() }
    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        setIntent(intent)
        openChatId = intent.getLongExtra("open_chat_id", -1L).takeIf { it > 0 }
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        // لا إشعار ثابت: الخدمة تظهر فقط أثناء التحميل أو التوليد
        openChatId = intent?.getLongExtra("open_chat_id", -1L)?.takeIf { it > 0 }
        setContent {
            MaterialTheme(
                colorScheme = lightColorScheme(
                    primary = Ink, onPrimary = Paper, background = Paper,
                    onBackground = Ink, surface = Paper, onSurface = Ink
                )
            ) {
                CompositionLocalProvider(LocalLayoutDirection provides LayoutDirection.Rtl) {
                    App()
                }
            }
        }
    }
}

private enum class Screen { CHATS, CHAT, DOWNLOADS, SETTINGS }

@Composable
private fun App() {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var screen by remember {
        mutableStateOf(if (MainActivity.openChatId != null) Screen.CHAT else Screen.CHATS)
    }
    val chats = remember { mutableStateListOf<Chat>() }
    LaunchedEffect(Unit) {
        val loaded = kotlinx.coroutines.withContext(kotlinx.coroutines.Dispatchers.IO) { Store.load(context) }
        if (chats.isEmpty()) chats.addAll(loaded)
    }
    var currentId by remember { mutableStateOf(MainActivity.openChatId) }
    LaunchedEffect(MainActivity.openChatId) {
        MainActivity.openChatId?.let { currentId = it; screen = Screen.CHAT }
    }
    var showExit by remember { mutableStateOf(false) }
    val brain = remember { Brain(context.applicationContext) }

    // أذونات عند أول تشغيل
    val permLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestMultiplePermissions()
    ) {}
    LaunchedEffect(Unit) {
        val perms = mutableListOf(Manifest.permission.RECORD_AUDIO)
        if (Build.VERSION.SDK_INT >= 33) perms.add(Manifest.permission.POST_NOTIFICATIONS)
        val missing = perms.filter {
            ContextCompat.checkSelfPermission(context, it) != PackageManager.PERMISSION_GRANTED
        }
        if (missing.isNotEmpty()) permLauncher.launch(missing.toTypedArray())
    }

    fun persist() { Store.save(context, chats) }
    fun current(): Chat? = chats.firstOrNull { it.id == currentId }

    BackHandler {
        when (screen) {
            Screen.CHAT, Screen.DOWNLOADS, Screen.SETTINGS -> screen = Screen.CHATS
            Screen.CHATS -> showExit = true
        }
    }
    if (showExit) {
        AlertDialog(
            onDismissRequest = { showExit = false },
            title = { Text("الخروج؟") },
            text = { Text("إذا كان تحميل ولا رد يخدم، يكمل في الخلفية ويوصلك إشعار. تحب تخرج من الواجهة؟") },
            confirmButton = {
                TextButton(onClick = {
                    showExit = false
                    (context as? Activity)?.moveTaskToBack(true)
                }) { Text("خروج", color = Ink) }
            },
            dismissButton = {
                TextButton(onClick = { showExit = false }) { Text("بقاء", color = Ink) }
            }
        )
    }

    Surface(Modifier.fillMaxSize(), color = Paper) {
        when (screen) {
            Screen.CHATS -> ChatListScreen(
                chats = chats,
                onOpen = { currentId = it; screen = Screen.CHAT },
                onNew = {
                    val c = Chat()
                    chats.add(0, c); persist()
                    currentId = c.id; screen = Screen.CHAT
                },
                onDelete = { id -> chats.removeAll { it.id == id }; persist() },
                onDownloads = { screen = Screen.DOWNLOADS },
                onSettings = { screen = Screen.SETTINGS }
            )
            Screen.CHAT -> {
                val chat = current()
                if (chat == null) {
                    screen = Screen.CHATS
                } else {
                    ChatScreen(
                        chat = chat,
                        brain = brain,
                        onBack = { screen = Screen.CHATS },
                        onChanged = {
                            chat.updated = System.currentTimeMillis()
                            chats.sortByDescending { it.updated }
                            persist()
                        },
                        onDownloads = { screen = Screen.DOWNLOADS }
                    )
                }
            }
            Screen.DOWNLOADS -> DownloadsScreen(onBack = { screen = Screen.CHATS })
            Screen.SETTINGS -> SettingsScreen(
                onBack = { screen = Screen.CHATS },
                onDownloads = { screen = Screen.DOWNLOADS },
                onClearChats = { chats.clear(); persist() },
                onExportData = {
                    val text = chats.joinToString("\n\n===\n\n") { c ->
                        c.title + "\n" + c.messages.joinToString("\n") {
                            (if (it.fromMe) "أنا: " else Prefs.assistantName(context) + ": ") + it.text
                        }
                    }
                    val i = Intent(Intent.ACTION_SEND).apply {
                        type = "text/plain"; putExtra(Intent.EXTRA_TEXT, text)
                    }
                    context.startActivity(Intent.createChooser(i, "تصدير المحادثات"))
                }
            )
        }
    }
}

private fun fmtTime(t: Long): String =
    SimpleDateFormat("HH:mm", Locale.getDefault()).format(Date(t))

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun ChatListScreen(
    chats: List<Chat>,
    onOpen: (Long) -> Unit,
    onNew: () -> Unit,
    onDelete: (Long) -> Unit,
    onDownloads: () -> Unit,
    onSettings: () -> Unit
) {
    var query by remember { mutableStateOf("") }
    var deleteId by remember { mutableStateOf<Long?>(null) }
    val shown = chats.filter {
        query.isBlank() || it.title.contains(query, true) ||
            it.messages.any { m -> m.text.contains(query, true) }
    }
    Column(Modifier.fillMaxSize().background(Paper)) {
        Row(
            Modifier.fillMaxWidth().background(Ink).padding(horizontal = 16.dp, vertical = 14.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text("PocketMind", color = Paper, fontSize = 20.sp, fontWeight = FontWeight.Bold,
                modifier = Modifier.weight(1f))
            IconButton(onClick = onDownloads) {
                Icon(Icons.Default.Download, "مدير التحميل", tint = Paper)
            }
            IconButton(onClick = onSettings) {
                Icon(Icons.Default.Settings, "الإعدادات", tint = Paper)
            }
        }
        OutlinedTextField(
            value = query, onValueChange = { query = it },
            placeholder = { Text("ابحث في المحادثات") },
            leadingIcon = { Icon(Icons.Default.Search, null) },
            singleLine = true,
            modifier = Modifier.fillMaxWidth().padding(12.dp),
            shape = RoundedCornerShape(24.dp)
        )
        if (shown.isEmpty()) {
            Box(Modifier.weight(1f).fillMaxWidth(), contentAlignment = Alignment.Center) {
                Text("لا محادثات بعد.\nاضغط + وابدأ أول دردشة بلا إنترنت.",
                    color = GreyText, fontSize = 16.sp)
            }
        } else {
            LazyColumn(Modifier.weight(1f)) {
                items(shown, key = { it.id }) { chat ->
                    val last = chat.messages.lastOrNull()
                    Row(
                        Modifier.fillMaxWidth()
                            .combinedClickable(
                                onClick = { onOpen(chat.id) },
                                onLongClick = { deleteId = chat.id }
                            )
                            .padding(horizontal = 16.dp, vertical = 12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        AssistantAvatar(50.dp, dark = true)
                        Spacer(Modifier.width(12.dp))
                        Column(Modifier.weight(1f)) {
                            Text(chat.title, fontWeight = FontWeight.Bold, fontSize = 16.sp,
                                maxLines = 1, overflow = TextOverflow.Ellipsis)
                            Text(
                                last?.text?.replace("\n", " ") ?: "محادثة فارغة",
                                color = GreyText, fontSize = 14.sp,
                                maxLines = 1, overflow = TextOverflow.Ellipsis
                            )
                        }
                        if (last != null) Text(fmtTime(last.time), color = GreyText, fontSize = 12.sp)
                    }
                    HorizontalDivider(color = GreyLine, modifier = Modifier.padding(start = 78.dp))
                }
            }
        }
        Box(Modifier.fillMaxWidth().padding(16.dp), contentAlignment = Alignment.BottomEnd) {
            FloatingActionButton(onClick = onNew, containerColor = Ink, contentColor = Paper) {
                Icon(Icons.Default.Add, "محادثة جديدة")
            }
        }
    }
    if (deleteId != null) {
        AlertDialog(
            onDismissRequest = { deleteId = null },
            title = { Text("حذف المحادثة؟") },
            text = { Text("تنحذف نهائياً من الهاتف.") },
            confirmButton = {
                TextButton(onClick = { onDelete(deleteId!!); deleteId = null }) {
                    Text("حذف", color = Ink)
                }
            },
            dismissButton = {
                TextButton(onClick = { deleteId = null }) { Text("إلغاء", color = Ink) }
            }
        )
    }
}

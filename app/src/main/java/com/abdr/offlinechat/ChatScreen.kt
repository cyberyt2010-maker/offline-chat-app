package com.abdr.offlinechat

import android.app.Activity
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.net.Uri
import android.provider.OpenableColumns
import android.speech.RecognizerIntent
import android.speech.tts.TextToSpeech
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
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
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

private val Ink2 = Color(0xFF0A0A0A)
private val Paper2 = Color(0xFFFFFFFF)
private val ChatBg = Color(0xFFEDEDED)
private val GreyText2 = Color(0xFF5A5A5A)

private fun time2(t: Long) = SimpleDateFormat("HH:mm", Locale.getDefault()).format(Date(t))

private fun copyText(context: Context, text: String) {
    val cm = context.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
    cm.setPrimaryClip(ClipData.newPlainText("chat", text))
    Toast.makeText(context, "تنسخ", Toast.LENGTH_SHORT).show()
}

private fun shareText(context: Context, text: String) {
    val i = Intent(Intent.ACTION_SEND).apply {
        type = "text/plain"; putExtra(Intent.EXTRA_TEXT, text)
    }
    context.startActivity(Intent.createChooser(i, "مشاركة"))
}

// استخراج نص من ملف: نصي مباشرة، PDF باستخراج السلاسل النصية (تقريبي بلا مكتبات)
private fun readAttachment(context: Context, uri: Uri): Pair<String, String> {
    var name = "ملف"
    context.contentResolver.query(uri, null, null, null, null)?.use { c ->
        val idx = c.getColumnIndex(OpenableColumns.DISPLAY_NAME)
        if (c.moveToFirst() && idx >= 0) name = c.getString(idx) ?: name
    }
    val bytes = context.contentResolver.openInputStream(uri)?.use { it.readBytes() }
        ?: return name to ""
    val text = if (name.endsWith(".pdf", true)) {
        val raw = String(bytes, Charsets.ISO_8859_1)
        Regex("""\(([^)]{2,})\)\s*Tj""").findAll(raw)
            .joinToString(" ") { it.groupValues[1] }
            .ifBlank { "ما قدرتش نستخرج نص من هاد PDF (يقدر يكون صور)." }
    } else {
        String(bytes.take(200_000).toByteArray(), Charsets.UTF_8)
    }
    return name to text.take(6000)
}

@Composable
fun ChatScreen(
    chat: Chat,
    brain: Brain,
    onBack: () -> Unit,
    onChanged: () -> Unit,
    onDownloads: () -> Unit
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    var input by remember { mutableStateOf("") }
    var generating by remember { mutableStateOf(false) }
    var genJob by remember { mutableStateOf<Job?>(null) }
    var streamingText by remember { mutableStateOf<String?>(null) }
    var editMsg by remember { mutableStateOf<Msg?>(null) }
    var editText by remember { mutableStateOf("") }
    val listState = rememberLazyListState()
    val messages = remember { mutableStateListOf<Msg>().apply { addAll(chat.messages) } }

    val tts = remember {
        var t: TextToSpeech? = null
        t = TextToSpeech(context) { status ->
            if (status == TextToSpeech.SUCCESS) t?.language = Locale("ar")
        }
        t
    }
    DisposableEffect(Unit) { onDispose { try { tts?.shutdown() } catch (_: Throwable) {} } }

    fun sync() {
        chat.messages.clear(); chat.messages.addAll(messages)
        if (chat.title == "محادثة جديدة") {
            messages.firstOrNull { it.fromMe }?.let { chat.title = it.text.take(40) }
        }
        onChanged()
    }

    fun generate() {
        generating = true
        streamingText = ""
        KeepAliveService.begin(context, Prefs.assistantName(context), "يكتب الرد...")
        genJob = scope.launch {
            var completedReply: String? = null
            try {
                val reply = brain.reply(
                    history = messages.toList(),
                    persona = Prefs.persona(context),
                    temperature = Prefs.temperature(context),
                    onChunk = { streamingText = it }
                )
                completedReply = reply
                messages.add(Msg(fromMe = false, text = reply))
                if (Prefs.ttsOn(context)) {
                    tts?.setSpeechRate(Prefs.ttsRate(context)); tts?.setPitch(Prefs.ttsPitch(context)); tts?.speak(reply.take(500), TextToSpeech.QUEUE_FLUSH, null, "reply")
                }
            } catch (_: CancellationException) {
                val partial = streamingText.orEmpty()
                if (partial.isNotBlank()) messages.add(Msg(fromMe = false, text = partial + "\n[توقف]"))
            } finally {
                generating = false
                streamingText = null
                sync()
                KeepAliveService.end(context)
                val r = completedReply
                if (!r.isNullOrBlank() && !AppState.foreground &&
                    Prefs.notifications(context)) {
                    KeepAliveService.notifyReply(
                        context, Prefs.assistantName(context), r, chat.id)
                }
            }
        }
    }

    fun send(text: String, attachment: String? = null) {
        if (text.isBlank() || generating) return
        messages.add(Msg(fromMe = true, text = text, attachment = attachment))
        sync()
        generate()
    }

    val sttLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.StartActivityForResult()
    ) { result ->
        if (result.resultCode == Activity.RESULT_OK) {
            val spoken = result.data
                ?.getStringArrayListExtra(RecognizerIntent.EXTRA_RESULTS)
                ?.firstOrNull()
            if (!spoken.isNullOrBlank()) input = spoken
        }
    }
    val fileLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.OpenDocument()
    ) { uri ->
        if (uri != null) {
            val (name, content) = readAttachment(context, uri)
            send("اقرأ هاد الملف وافهمو، وبعدها جاوبني على أسئلتي عليه:\n\n$content", attachment = name)
        }
    }

    LaunchedEffect(messages.size, streamingText) {
        val count = messages.size + if (streamingText != null) 1 else 0
        if (count > 0) listState.animateScrollToItem(count - 1)
    }

    Column(Modifier.fillMaxSize().background(ChatBg)) {
        Row(
            Modifier.fillMaxWidth().background(Ink2).padding(horizontal = 8.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(onClick = onBack) {
                Icon(Icons.AutoMirrored.Filled.ArrowBack, "رجوع", tint = Paper2)
            }
            AssistantAvatar(42.dp, dark = false)
            Spacer(Modifier.width(10.dp))
            Column(Modifier.weight(1f)) {
                Text(Prefs.assistantName(context), color = Paper2, fontWeight = FontWeight.Bold, fontSize = 17.sp)
                Text(
                    if (generating) "يكتب الآن..." else "بلا إنترنت",
                    color = Color(0xFFCCCCCC), fontSize = 13.sp
                )
            }
            IconButton(onClick = {
                shareText(context, messages.joinToString("\n\n") {
                    (if (it.fromMe) "أنا: " else Prefs.assistantName(context) + ": ") + it.text
                })
            }) { Icon(Icons.Default.Share, "تصدير/مشاركة", tint = Paper2) }
            IconButton(onClick = onDownloads) {
                Icon(Icons.Default.Download, "النماذج", tint = Paper2)
            }
        }

        LazyColumn(
            state = listState,
            modifier = Modifier.weight(1f).fillMaxWidth(),
            contentPadding = PaddingValues(12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            items(messages, key = { it.id }) { msg ->
                MessageBubble(
                    msg = msg,
                    onCopy = { copyText(context, msg.text) },
                    onSpeak = { tts?.setSpeechRate(Prefs.ttsRate(context)); tts?.setPitch(Prefs.ttsPitch(context)); tts?.speak(msg.text.take(500), TextToSpeech.QUEUE_FLUSH, null, "m") },
                    onRegenerate = if (!msg.fromMe && !generating) ({
                        val idx = messages.indexOf(msg)
                        while (messages.size > idx) messages.removeAt(messages.lastIndex)
                        sync(); generate()
                    }) else null,
                    onEdit = if (msg.fromMe && !generating) ({
                        editMsg = msg; editText = msg.text
                    }) else null,
                    onSaveFile = { saveReplyAsFile(context, msg.text) }
                )
            }
            if (streamingText != null) {
                item(key = "streaming") {
                    MessageBubble(
                        msg = Msg(fromMe = false, text = streamingText!!.ifBlank { "..." }),
                        onCopy = {}, onSpeak = {}, onRegenerate = null, onEdit = null,
                        onSaveFile = {}
                    )
                }
            }
        }

        Row(
            Modifier.fillMaxWidth().background(ChatBg).padding(8.dp),
            verticalAlignment = Alignment.Bottom
        ) {
            IconButton(onClick = { fileLauncher.launch(arrayOf("*/*")) }) {
                Icon(Icons.Default.AttachFile, "إرسال ملف", tint = Ink2)
            }
            OutlinedTextField(
                value = input, onValueChange = { input = it },
                placeholder = { Text("اكتب رسالة") },
                modifier = Modifier.weight(1f),
                shape = RoundedCornerShape(24.dp),
                colors = OutlinedTextFieldDefaults.colors(
                    focusedContainerColor = Paper2, unfocusedContainerColor = Paper2,
                    focusedBorderColor = Ink2, unfocusedBorderColor = Color.Transparent
                ),
                maxLines = 5
            )
            Spacer(Modifier.width(6.dp))
            if (generating) {
                FloatingActionButton(
                    onClick = { genJob?.cancel() },
                    containerColor = Ink2, contentColor = Paper2,
                    modifier = Modifier.size(52.dp)
                ) { Icon(Icons.Default.Stop, "إيقاف") }
            } else if (input.isBlank() && Prefs.voiceInput(context)) {
                FloatingActionButton(
                    onClick = {
                        val i = Intent(RecognizerIntent.ACTION_RECOGNIZE_SPEECH).apply {
                            putExtra(RecognizerIntent.EXTRA_LANGUAGE_MODEL,
                                RecognizerIntent.LANGUAGE_MODEL_FREE_FORM)
                            putExtra(RecognizerIntent.EXTRA_LANGUAGE, if (Prefs.uiLang(context) == "en") "en-US" else "ar-DZ")
                            putExtra(RecognizerIntent.EXTRA_PROMPT, "تكلم...")
                        }
                        try { sttLauncher.launch(i) } catch (_: Throwable) {
                            Toast.makeText(context, "التعرف الصوتي غير متوفر", Toast.LENGTH_SHORT).show()
                        }
                    },
                    containerColor = Ink2, contentColor = Paper2,
                    modifier = Modifier.size(52.dp)
                ) { Icon(Icons.Default.Mic, "صوت") }
            } else {
                FloatingActionButton(
                    onClick = { val t = input; input = ""; send(t) },
                    containerColor = Ink2, contentColor = Paper2,
                    modifier = Modifier.size(52.dp)
                ) { Icon(Icons.AutoMirrored.Filled.Send, "إرسال") }
            }
        }
    }

    if (editMsg != null) {
        AlertDialog(
            onDismissRequest = { editMsg = null },
            title = { Text("تعديل الرسالة") },
            text = {
                OutlinedTextField(editText, { editText = it }, Modifier.fillMaxWidth())
            },
            confirmButton = {
                TextButton(onClick = {
                    val m = editMsg!!
                    val idx = messages.indexOf(m)
                    while (messages.size > idx) messages.removeAt(messages.lastIndex)
                    editMsg = null
                    send(editText)
                }) { Text("إرسال", color = Ink2) }
            },
            dismissButton = {
                TextButton(onClick = { editMsg = null }) { Text("إلغاء", color = Ink2) }
            }
        )
    }
}

// إذا احتوى الرد كتلة ```file:name يحفظها، وإلا يحفظ الرد كاملاً في ملف نصي
private fun saveReplyAsFile(context: Context, text: String) {
    val match = Regex("```file:([^\\n]+)\\n([\\s\\S]*?)```").find(text)
    val name = match?.groupValues?.get(1)?.trim()?.ifBlank { "reply.txt" } ?: "reply.txt"
    val content = match?.groupValues?.get(2) ?: text
    try {
        val dir = File(context.getExternalFilesDir(null), "files").apply { mkdirs() }
        val f = File(dir, name.replace("/", "_"))
        f.writeText(content)
        Toast.makeText(context, "تحفظ الملف: ${f.absolutePath}", Toast.LENGTH_LONG).show()
        shareText(context, content)
    } catch (e: Throwable) {
        Toast.makeText(context, "ما تحفظش: ${e.message}", Toast.LENGTH_SHORT).show()
    }
}

@Composable
private fun MessageBubble(
    msg: Msg,
    onCopy: () -> Unit,
    onSpeak: () -> Unit,
    onRegenerate: (() -> Unit)?,
    onEdit: (() -> Unit)?,
    onSaveFile: () -> Unit
) {
    val align = if (msg.fromMe) Alignment.CenterEnd else Alignment.CenterStart
    Box(Modifier.fillMaxWidth(), contentAlignment = align) {
        Column(
            Modifier
                .widthIn(max = 300.dp)
                .clip(
                    RoundedCornerShape(
                        topStart = 14.dp, topEnd = 14.dp,
                        bottomStart = if (msg.fromMe) 14.dp else 2.dp,
                        bottomEnd = if (msg.fromMe) 2.dp else 14.dp
                    )
                )
                .background(if (msg.fromMe) Ink2 else Paper2)
                .padding(horizontal = 12.dp, vertical = 8.dp)
        ) {
            if (msg.attachment != null) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Icon(Icons.Default.Description, null,
                        tint = if (msg.fromMe) Paper2 else Ink2, modifier = Modifier.size(18.dp))
                    Spacer(Modifier.width(6.dp))
                    Text(msg.attachment, fontWeight = FontWeight.Bold,
                        color = if (msg.fromMe) Paper2 else Ink2, fontSize = 14.sp)
                }
                Spacer(Modifier.height(4.dp))
            }
            // كتل كود بخط أحادي وخلفية مختلفة
            val parts = msg.text.split("```")
            parts.forEachIndexed { i, part ->
                if (part.isBlank()) return@forEachIndexed
                if (i % 2 == 1) {
                    Box(
                        Modifier.fillMaxWidth()
                            .clip(RoundedCornerShape(8.dp))
                            .background(if (msg.fromMe) Color(0xFF2A2A2A) else Color(0xFFF0F0F0))
                            .padding(8.dp)
                    ) {
                        Text(part.trim(), fontFamily = FontFamily.Monospace, fontSize = 13.sp,
                            color = if (msg.fromMe) Paper2 else Ink2)
                    }
                } else {
                    Text(part.trim(), fontSize = (16 * Prefs.fontScale(LocalContext.current)).sp,
                        color = if (msg.fromMe) Paper2 else Ink2)
                }
            }
            Row(
                Modifier.align(Alignment.End),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Text(time2(msg.time), fontSize = 11.sp,
                    color = if (msg.fromMe) Color(0xFFBBBBBB) else GreyText2)
                if (msg.fromMe) {
                    Spacer(Modifier.width(4.dp))
                    Icon(Icons.Default.DoneAll, "وصلت وقريت",
                        tint = Paper2, modifier = Modifier.size(16.dp))
                }
            }
            if (!msg.fromMe) {
                Row {
                    IconButton(onClick = onCopy, Modifier.size(32.dp)) {
                        Icon(Icons.Default.ContentCopy, "نسخ", tint = GreyText2,
                            modifier = Modifier.size(18.dp))
                    }
                    IconButton(onClick = onSpeak, Modifier.size(32.dp)) {
                        Icon(Icons.Default.VolumeUp, "اسمع", tint = GreyText2,
                            modifier = Modifier.size(18.dp))
                    }
                    IconButton(onClick = onSaveFile, Modifier.size(32.dp)) {
                        Icon(Icons.Default.SaveAlt, "حفظ كملف", tint = GreyText2,
                            modifier = Modifier.size(18.dp))
                    }
                    if (onRegenerate != null) {
                        IconButton(onClick = onRegenerate, Modifier.size(32.dp)) {
                            Icon(Icons.Default.Refresh, "إعادة توليد", tint = GreyText2,
                                modifier = Modifier.size(18.dp))
                        }
                    }
                }
            } else if (onEdit != null) {
                Row(Modifier.align(Alignment.End)) {
                    IconButton(onClick = onEdit, Modifier.size(32.dp)) {
                        Icon(Icons.Default.Edit, "تعديل", tint = Color(0xFFBBBBBB),
                            modifier = Modifier.size(18.dp))
                    }
                }
            }
        }
    }
}

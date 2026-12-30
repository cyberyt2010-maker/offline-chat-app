package com.abdr.offlinechat

import android.content.Intent
import android.net.Uri
import android.os.PowerManager
import android.provider.Settings
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.content.ContextCompat
import kotlinx.coroutines.launch
import java.io.File

private val Ink3 = Color(0xFF0A0A0A)
private val Paper3 = Color(0xFFFFFFFF)
private val Grey3 = Color(0xFF5A5A5A)
private val Line3 = Color(0xFFD9D9D9)

@Composable
private fun TopBar(title: String, onBack: () -> Unit) {
    Row(
        Modifier.fillMaxWidth().background(Ink3).padding(horizontal = 8.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        IconButton(onClick = onBack) {
            Icon(Icons.AutoMirrored.Filled.ArrowBack, "رجوع", tint = Paper3)
        }
        Text(title, color = Paper3, fontSize = 19.sp, fontWeight = FontWeight.Bold)
    }
}

@Composable
fun DownloadsScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val states by DownloadManager.states.collectAsState()
    var refresh by remember { mutableStateOf(0) }

    Column(Modifier.fillMaxSize().background(Paper3)) {
        TopBar("مدير تحميل النماذج", onBack)
        Column(
            Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            Text(
                "نزل نموذجاً واحداً على الأقل، وبعدها الدردشة تخدم بلا إنترنت نهائياً. التحميل يستأنف من وين وقف إذا تقطع.",
                color = Grey3, fontSize = 15.sp
            )
            for (m in ModelCatalog.models) {
                key(m.id, refresh) {
                    val complete = DownloadManager.isComplete(context, m)
                    val active = DownloadManager.activeId(context) == m.id
                    val st = states[m.id]
                    val onDisk = DownloadManager.fileFor(context, m)
                        .let { if (it.exists()) it.length() else 0L }
                    val done = maxOf(onDisk, st?.downloaded ?: 0L)
                    Card(
                        colors = CardDefaults.cardColors(containerColor = Paper3),
                        border = androidx.compose.foundation.BorderStroke(
                            if (active) 2.dp else 1.dp, Ink3
                        ),
                        shape = RoundedCornerShape(16.dp),
                        modifier = Modifier.fillMaxWidth()
                    ) {
                        Column(Modifier.padding(16.dp)) {
                            Row(verticalAlignment = Alignment.CenterVertically) {
                                Text(m.nameAr, fontWeight = FontWeight.Bold, fontSize = 18.sp,
                                    modifier = Modifier.weight(1f))
                                Text(m.sizeLabel, color = Grey3, fontSize = 14.sp)
                            }
                            Spacer(Modifier.height(8.dp))
                            Text(m.featuresAr, fontSize = 15.sp)
                            Spacer(Modifier.height(6.dp))
                            Text(m.phoneAr, color = Grey3, fontSize = 14.sp)
                            Spacer(Modifier.height(12.dp))
                            if (complete) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Icon(Icons.Default.CheckCircle, null, tint = Ink3)
                                    Spacer(Modifier.width(6.dp))
                                    Text(
                                        when {
                                            active -> "مكتمل وهو النشط الآن"
                                            st?.verified == false -> "مكتمل بصح التحقق فشل، احذف وعاود"
                                            else -> "مكتمل"
                                        },
                                        fontWeight = FontWeight.Bold
                                    )
                                }
                                Spacer(Modifier.height(8.dp))
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    if (!active) {
                                        Button(
                                            onClick = {
                                                DownloadManager.setActive(context, m.id)
                                                refresh++
                                            },
                                            colors = ButtonDefaults.buttonColors(
                                                containerColor = Ink3, contentColor = Paper3
                                            )
                                        ) { Text("اختاره") }
                                    }
                                    OutlinedButton(onClick = {
                                        DownloadManager.delete(context, m); refresh++
                                    }) { Text("حذف", color = Ink3) }
                                }
                            } else {
                                if (done > 0 || st?.running == true) {
                                    LinearProgressIndicator(
                                        progress = {
                                            (done.toFloat() / m.expectedBytes).coerceIn(0f, 1f)
                                        },
                                        color = Ink3, trackColor = Line3,
                                        modifier = Modifier.fillMaxWidth().height(8.dp)
                                    )
                                    Spacer(Modifier.height(6.dp))
                                    Text(
                                        "${done / (1024 * 1024)} MB / ${m.expectedBytes / (1024 * 1024)} MB" +
                                            if (st?.error != null) " — خطأ: ${st.error}" else "",
                                        color = Grey3, fontSize = 13.sp
                                    )
                                    Spacer(Modifier.height(8.dp))
                                }
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    if (st?.running == true) {
                                        Button(
                                            onClick = { DownloadManager.pause(m.id) },
                                            colors = ButtonDefaults.buttonColors(
                                                containerColor = Ink3, contentColor = Paper3
                                            )
                                        ) {
                                            Icon(Icons.Default.Pause, null)
                                            Spacer(Modifier.width(6.dp)); Text("إيقاف مؤقت")
                                        }
                                    } else {
                                        Button(
                                            onClick = {
                                                scope.launch {
                                                    DownloadManager.download(context, m)
                                                    refresh++
                                                }
                                            },
                                            colors = ButtonDefaults.buttonColors(
                                                containerColor = Ink3, contentColor = Paper3
                                            )
                                        ) {
                                            Icon(Icons.Default.Download, null)
                                            Spacer(Modifier.width(6.dp))
                                            Text(if (done > 0) "استئناف التحميل" else "تحميل")
                                        }
                                    }
                                    if (done > 0 && st?.running != true) {
                                        OutlinedButton(onClick = {
                                            DownloadManager.delete(context, m); refresh++
                                        }) { Text("حذف", color = Ink3) }
                                    }
                                }
                            }
                        }
                    }
                }
            }
            Text(
                "ملاحظة: النموذج الخفيف يتحقق منه ببصمة SHA-256 بعد التحميل. المتوسط والقوي بلا بصمة معروفة عندنا، التحقق بالحجم فقط.",
                color = Grey3, fontSize = 13.sp
            )
        }
    }
}


@Composable
private fun Section(title: String) {
    Spacer(Modifier.height(6.dp))
    Text(title, fontWeight = FontWeight.Bold, fontSize = 18.sp, color = Ink3)
    HorizontalDivider(color = Line3)
}

@Composable
private fun SwitchRow(title: String, desc: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(title, fontWeight = FontWeight.Bold, fontSize = 16.sp)
            Text(desc, color = Grey3, fontSize = 14.sp)
        }
        Switch(
            checked = checked, onCheckedChange = onChange,
            colors = SwitchDefaults.colors(checkedThumbColor = Paper3, checkedTrackColor = Ink3)
        )
    }
}

@Composable
private fun SliderRow(
    title: String, desc: String, value: Float, range: ClosedFloatingPointRange<Float>,
    label: String, onChange: (Float) -> Unit
) {
    Column {
        Text("$title: $label", fontWeight = FontWeight.Bold, fontSize = 16.sp)
        Text(desc, color = Grey3, fontSize = 14.sp)
        Slider(
            value = value, onValueChange = onChange, valueRange = range,
            colors = SliderDefaults.colors(thumbColor = Ink3, activeTrackColor = Ink3)
        )
    }
}

@Composable
fun SettingsScreen(
    onBack: () -> Unit,
    onDownloads: () -> Unit,
    onClearChats: () -> Unit,
    onExportData: () -> Unit
) {
    val context = LocalContext.current
    var name by remember { mutableStateOf(Prefs.assistantName(context)) }
    var avatarRefresh by remember { mutableStateOf(0) }
    var persona by remember { mutableStateOf(Prefs.persona(context)) }
    var temp by remember { mutableStateOf(Prefs.temperature(context).toFloat()) }
    var maxTokens by remember { mutableStateOf(Prefs.maxReplyTokens(context).toFloat()) }
    var tts by remember { mutableStateOf(Prefs.ttsOn(context)) }
    var ttsRate by remember { mutableStateOf(Prefs.ttsRate(context)) }
    var ttsPitch by remember { mutableStateOf(Prefs.ttsPitch(context)) }
    var voiceIn by remember { mutableStateOf(Prefs.voiceInput(context)) }
    var lang by remember { mutableStateOf(Prefs.uiLang(context)) }
    var fontScale by remember { mutableStateOf(Prefs.fontScale(context)) }
    var notif by remember { mutableStateOf(Prefs.notifications(context)) }
    var confirmClear by remember { mutableStateOf(false) }
    val active = DownloadManager.activeId(context)
    val activeName = ModelCatalog.byId(active ?: "")?.nameAr

    val avatarLauncher = rememberLauncherForActivityResult(
        ActivityResultContracts.GetContent()
    ) { uri ->
        if (uri != null) {
            try {
                val dest = File(context.filesDir, "avatar.jpg")
                context.contentResolver.openInputStream(uri)?.use { input ->
                    dest.outputStream().use { input.copyTo(it) }
                }
                Prefs.setAvatarPath(context, dest.absolutePath)
                avatarRefresh++
                Toast.makeText(context, "تبدلت صورة المساعد", Toast.LENGTH_SHORT).show()
            } catch (e: Throwable) {
                Toast.makeText(context, "ما تحفظتش الصورة: ${e.message}", Toast.LENGTH_SHORT).show()
            }
        }
    }

    Column(Modifier.fillMaxSize().background(Paper3)) {
        TopBar(tr(context, "الإعدادات", "Settings"), onBack)
        Column(
            Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(14.dp)
        ) {
            Section(tr(context, "المساعد", "Assistant"))
            Row(verticalAlignment = Alignment.CenterVertically) {
                AssistantAvatar(64.dp, dark = true, refreshKey = avatarRefresh)
                Spacer(Modifier.width(14.dp))
                Column(Modifier.weight(1f)) {
                    OutlinedTextField(
                        name, { name = it; Prefs.setAssistantName(context, it) },
                        Modifier.fillMaxWidth(), singleLine = true,
                        label = { Text(tr(context, "اسم المساعد", "Assistant name")) }
                    )
                    Spacer(Modifier.height(8.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        Button(
                            onClick = { avatarLauncher.launch("image/*") },
                            colors = ButtonDefaults.buttonColors(containerColor = Ink3, contentColor = Paper3)
                        ) {
                            Icon(Icons.Default.PhotoLibrary, null)
                            Spacer(Modifier.width(6.dp))
                            Text(tr(context, "صورة من المعرض", "Photo from gallery"))
                        }
                        if (Prefs.avatarPath(context).isNotBlank()) {
                            OutlinedButton(onClick = {
                                Prefs.setAvatarPath(context, ""); avatarRefresh++
                            }) { Text(tr(context, "حذف الصورة", "Remove"), color = Ink3) }
                        }
                    }
                }
            }
            Column {
                Text(tr(context, "شخصية المساعد", "Assistant persona"),
                    fontWeight = FontWeight.Bold, fontSize = 16.sp)
                Text(
                    tr(context,
                        "تعليمة إضافية تتوجه للمساعد في كل رد، مثال: جاوب باختصار وبلهجة جيجلية.",
                        "Extra instruction sent with every reply."),
                    color = Grey3, fontSize = 14.sp
                )
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(
                    persona, { persona = it; Prefs.setPersona(context, it) },
                    Modifier.fillMaxWidth(), minLines = 2,
                    placeholder = { Text(tr(context, "اكتب الشخصية...", "Write the persona...")) }
                )
            }

            Section(tr(context, "النموذج", "Model"))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(tr(context, "النموذج النشط", "Active model"),
                        fontWeight = FontWeight.Bold, fontSize = 16.sp)
                    Text(activeName ?: tr(context, "لا نموذج بعد، نزل واحداً", "No model yet"),
                        color = Grey3, fontSize = 14.sp)
                }
                Button(
                    onClick = onDownloads,
                    colors = ButtonDefaults.buttonColors(containerColor = Ink3, contentColor = Paper3)
                ) {
                    Icon(Icons.Default.Download, null)
                    Spacer(Modifier.width(6.dp))
                    Text(tr(context, "مدير التحميل", "Downloads"))
                }
            }
            SliderRow(
                tr(context, "الإبداع (الحرارة)", "Creativity (temperature)"),
                tr(context, "قليل = ردود ثابتة ودقيقة. كثير = ردود متنوعة ومبدعة.",
                    "Low = stable, high = varied."),
                temp, 0f..1.5f, "%.1f".format(temp)
            ) { temp = it; Prefs.setTemperature(context, it.toDouble()) }
            SliderRow(
                tr(context, "طول الرد الأقصى", "Max reply length"),
                tr(context, "عدد الكلمات التقريبي في كل رد. الأطول أبطأ.",
                    "Approximate words per reply. Longer is slower."),
                maxTokens, 80f..640f, "${maxTokens.toInt()}"
            ) { maxTokens = it; Prefs.setMaxReplyTokens(context, it.toInt()) }

            Section(tr(context, "الصوت", "Voice"))
            SwitchRow(
                tr(context, "الرد بالصوت", "Voice replies"),
                tr(context, "يقرأ كل رد بصوت عالٍ تلقائياً.", "Reads every reply aloud."),
                tts
            ) { tts = it; Prefs.setTtsOn(context, it) }
            SliderRow(
                tr(context, "سرعة الصوت", "Voice speed"), "",
                ttsRate, 0.5f..2f, "%.1fx".format(ttsRate)
            ) { ttsRate = it; Prefs.setTtsRate(context, it) }
            SliderRow(
                tr(context, "نبرة الصوت", "Voice pitch"), "",
                ttsPitch, 0.5f..2f, "%.1fx".format(ttsPitch)
            ) { ttsPitch = it; Prefs.setTtsPitch(context, it) }
            SwitchRow(
                tr(context, "الإدخال الصوتي", "Voice input"),
                tr(context, "زر الميكروفون للتكلم بدل الكتابة.", "Microphone button to talk."),
                voiceIn
            ) { voiceIn = it; Prefs.setVoiceInput(context, it) }

            Section(tr(context, "الواجهة", "Interface"))
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(tr(context, "لغة الواجهة", "Interface language"),
                        fontWeight = FontWeight.Bold, fontSize = 16.sp)
                    Text(if (lang == "en") "English" else "العربية",
                        color = Grey3, fontSize = 14.sp)
                }
                OutlinedButton(onClick = {
                    lang = if (lang == "en") "ar" else "en"
                    Prefs.setUiLang(context, lang)
                }) {
                    Text(if (lang == "en") "العربية" else "English", color = Ink3)
                }
            }
            SliderRow(
                tr(context, "حجم خط الرسائل", "Message font size"), "",
                fontScale, 0.8f..1.5f, "%.0f%%".format(fontScale * 100)
            ) { fontScale = it; Prefs.setFontScale(context, it) }
            SwitchRow(
                tr(context, "الإشعارات والخدمة الخلفية", "Notifications & background service"),
                tr(context,
                    "إشعار ثابت يمنع الإغلاق التلقائي ويخلي النموذج جاهزاً.",
                    "Persistent notification prevents auto-close."),
                notif
            ) { v ->
                notif = v; Prefs.setNotifications(context, v)
                try {
                    if (v) ContextCompat.startForegroundService(
                        context, Intent(context, KeepAliveService::class.java))
                    else context.stopService(Intent(context, KeepAliveService::class.java))
                } catch (_: Throwable) {}
            }

            Section(tr(context, "البيانات", "Data"))
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = onExportData) {
                    Icon(Icons.Default.Share, null, tint = Ink3)
                    Spacer(Modifier.width(6.dp))
                    Text(tr(context, "تصدير المحادثات", "Export chats"), color = Ink3)
                }
                OutlinedButton(onClick = { confirmClear = true }) {
                    Icon(Icons.Default.Delete, null, tint = Ink3)
                    Spacer(Modifier.width(6.dp))
                    Text(tr(context, "مسح كل المحادثات", "Delete all chats"), color = Ink3)
                }
            }
            Button(
                onClick = {
                    try {
                        val pm = context.getSystemService(PowerManager::class.java)
                        if (!pm.isIgnoringBatteryOptimizations(context.packageName)) {
                            context.startActivity(
                                Intent(
                                    Settings.ACTION_REQUEST_IGNORE_BATTERY_OPTIMIZATIONS,
                                    Uri.parse("package:${context.packageName}")
                                )
                            )
                        } else {
                            Toast.makeText(context, "مسموح من قبل", Toast.LENGTH_SHORT).show()
                        }
                    } catch (e: Throwable) {
                        Toast.makeText(context, "ما تفتحتش: ${e.message}", Toast.LENGTH_SHORT).show()
                    }
                },
                colors = ButtonDefaults.buttonColors(containerColor = Ink3, contentColor = Paper3)
            ) {
                Icon(Icons.Default.BatteryChargingFull, null)
                Spacer(Modifier.width(8.dp))
                Text(tr(context, "تجاهل تحسين البطارية", "Ignore battery optimization"))
            }

            Section(tr(context, "حول التطبيق", "About"))
            Text(
                "PocketMind — نسخة 2.0\n" +
                    tr(context,
                        "دردشة ذكاء اصطناعي تخدم بلا إنترنت بالنماذج المحلية. المحادثات والنماذج تبقى في هاتفك، والتحميل يحتاج إنترنت مرة واحدة فقط.",
                        "Offline AI chat with local models. Chats and models stay on your phone."),
                color = Grey3, fontSize = 14.sp
            )
            Spacer(Modifier.height(24.dp))
        }
    }
    if (confirmClear) {
        AlertDialog(
            onDismissRequest = { confirmClear = false },
            title = { Text(tr(context, "مسح كل المحادثات؟", "Delete all chats?")) },
            text = { Text(tr(context, "تنحذف نهائياً من الهاتف.", "This cannot be undone.")) },
            confirmButton = {
                TextButton(onClick = { confirmClear = false; onClearChats() }) {
                    Text(tr(context, "مسح", "Delete"), color = Ink3)
                }
            },
            dismissButton = {
                TextButton(onClick = { confirmClear = false }) {
                    Text(tr(context, "إلغاء", "Cancel"), color = Ink3)
                }
            }
        )
    }
}

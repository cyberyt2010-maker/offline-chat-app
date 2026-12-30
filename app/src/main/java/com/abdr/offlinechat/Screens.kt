package com.abdr.offlinechat

import android.content.Intent
import android.net.Uri
import android.os.PowerManager
import android.provider.Settings
import android.widget.Toast
import androidx.compose.foundation.background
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
import kotlinx.coroutines.launch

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
fun SettingsScreen(onBack: () -> Unit) {
    val context = LocalContext.current
    var persona by remember { mutableStateOf(Prefs.persona(context)) }
    var temp by remember { mutableStateOf(Prefs.temperature(context).toFloat()) }
    var tts by remember { mutableStateOf(Prefs.ttsOn(context)) }

    Column(Modifier.fillMaxSize().background(Paper3)) {
        TopBar("الإعدادات", onBack)
        Column(
            Modifier.fillMaxSize().verticalScroll(rememberScrollState()).padding(16.dp),
            verticalArrangement = Arrangement.spacedBy(20.dp)
        ) {
            Column {
                Text("شخصية المساعد", fontWeight = FontWeight.Bold, fontSize = 17.sp)
                Spacer(Modifier.height(6.dp))
                Text("تعليمة إضافية تتوجه للمساعد في كل رد، مثال: جاوب باختصار وبلهجة جيجلية.",
                    color = Grey3, fontSize = 14.sp)
                Spacer(Modifier.height(8.dp))
                OutlinedTextField(
                    persona, { persona = it; Prefs.setPersona(context, it) },
                    Modifier.fillMaxWidth(), minLines = 2,
                    placeholder = { Text("اكتب الشخصية...") }
                )
            }
            Column {
                Text("الإبداع (الحرارة): ${"%.1f".format(temp)}",
                    fontWeight = FontWeight.Bold, fontSize = 17.sp)
                Text("قليل = ردود ثابتة ودقيقة. كثير = ردود متنوعة ومبدعة.",
                    color = Grey3, fontSize = 14.sp)
                Slider(
                    value = temp,
                    onValueChange = { temp = it; Prefs.setTemperature(context, it.toDouble()) },
                    valueRange = 0f..1.5f,
                    colors = SliderDefaults.colors(thumbColor = Ink3, activeTrackColor = Ink3)
                )
            }
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("الرد بالصوت", fontWeight = FontWeight.Bold, fontSize = 17.sp)
                    Text("يقرأ كل رد بصوت عالٍ تلقائياً.", color = Grey3, fontSize = 14.sp)
                }
                Switch(
                    checked = tts,
                    onCheckedChange = { tts = it; Prefs.setTtsOn(context, it) },
                    colors = SwitchDefaults.colors(checkedThumbColor = Paper3, checkedTrackColor = Ink3)
                )
            }
            HorizontalDivider(color = Line3)
            Column {
                Text("منع الإغلاق التلقائي", fontWeight = FontWeight.Bold, fontSize = 17.sp)
                Spacer(Modifier.height(6.dp))
                Text(
                    "التطبيق يخدم بخدمة أمامية وإشعار ثابت. باش الهاتف ما يغلقوش، اسمح له بتجاهل تحسين البطارية:",
                    color = Grey3, fontSize = 14.sp
                )
                Spacer(Modifier.height(10.dp))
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
                    Spacer(Modifier.width(8.dp)); Text("تجاهل تحسين البطارية")
                }
            }
            HorizontalDivider(color = Line3)
            Text(
                "الخصوصية: المحادثات والنماذج تبقى في هاتفك. التحميل يحتاج إنترنت مرة واحدة، والدردشة بعدها بلا إنترنت. الملفات اللي يصنعها المساعد تتحفظ في مجلد التطبيق.",
                color = Grey3, fontSize = 14.sp
            )
        }
    }
}

package com.abdr.offlinechat

import android.content.Context
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.isActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import java.io.ByteArrayOutputStream

// تشغيل النموذج محلياً بمحرك llama.cpp (يخدم 32-bit و64-bit):
// بلا حارس ذاكرة، يحاول دائماً بأخف إعدادات
class Brain(private val context: Context) {
    private val mutex = Mutex()
    @Volatile private var stopRequested = false

    fun stop() { stopRequested = true }

    suspend fun reply(
        history: List<Msg>,
        persona: String,
        temperature: Double,
        onChunk: (String) -> Unit
    ): String = mutex.withLock {
        stopRequested = false
        val active = DownloadManager.activeModel(context)
            ?: return@withLock "ما نزل حتى نموذج بعد. ادخل لمدير التحميل من فوق، نزل النموذج الخفيف، وبعدها نهدر معاك بلا إنترنت."
        val (info, model) = active
        withContext(Dispatchers.Default) {
            try {
                val magic = ByteArray(4)
                val magicOk = try {
                    model.inputStream().use { it.read(magic) == 4 } &&
                        String(magic, Charsets.US_ASCII) == "GGUF"
                } catch (e: Throwable) { false }
                if (!magicOk) {
                    return@withContext "ملف النموذج تالف (مش GGUF، حجمو ${model.length() / 1048576}MB). احذفو من مدير التحميل وعاود نزلو."
                }
                val loadRc = LlamaEngine.nativeLoad(model.absolutePath)
                if (loadRc != 0) {
                    val detail = try { LlamaEngine.nativeLastError() } catch (e: Throwable) { "" }
                    return@withContext "ما قدرتش نشغل النموذج (رمز $loadRc، الملف ${model.length() / 1048576}MB). $detail"
                }
                val system = buildString {
                    append("اسمك ${Prefs.assistantName(context)}. أنت مساعد ذكاء اصطناعي يعمل بلا إنترنت داخل هاتف المستخدم. ")
                    append("افهم كل اللهجات العربية (جزائرية، مصرية، عراقية، مغربية، تونسية، ليبية، شامية، خليجية، سودانية، يمنية) ورد بنفس لهجة المستخدم دائماً. ")
                    append("إذا طلب المستخدم ملفاً، اكتب محتواه داخل كتلة تبدأ بـ ```file:اسم_الملف.txt وتنتهي بـ ```. ")
                    append("لا تذكر اسم أي نموذج أو شركة أو طريقة صنعك. لا تدّعِ أنك إنسان. ")
                    if (persona.isNotBlank()) append(persona)
                }
                val recent = history.takeLast(6)
                val prompt = if (info.template == "chatml") {
                    buildString {
                        append("<|im_start|>system\n").append(system).append("<|im_end|>\n")
                        for (msg in recent) {
                            append(if (msg.fromMe) "<|im_start|>user\n" else "<|im_start|>assistant\n")
                            append(msg.text.take(700)).append("<|im_end|>\n")
                        }
                        append("<|im_start|>assistant\n")
                    }
                } else {
                    buildString {
                        append("<start_of_turn>user\n").append(system).append("\n\n")
                        for ((i, msg) in recent.withIndex()) {
                            if (msg.fromMe) {
                                if (i > 0) append("<start_of_turn>user\n")
                                append(msg.text.take(700)).append("<end_of_turn>\n")
                            } else {
                                append("<start_of_turn>model\n")
                                append(msg.text.take(700)).append("<end_of_turn>\n")
                            }
                        }
                        append("<start_of_turn>model\n")
                    }
                }
                val bytes = ByteArrayOutputStream()
                val job = currentCoroutineContext()
                var lastSent = ""
                val rc = LlamaEngine.nativeGenerate(
                    prompt, Prefs.maxReplyTokens(context).coerceIn(32, 256),
                    temperature.coerceIn(0.05, 1.5).toFloat(),
                    object : LlamaEngine.TokenCallback {
                        override fun onToken(b: ByteArray): Boolean {
                            if (stopRequested) return false
                            bytes.write(b)
                            val text = String(bytes.toByteArray(), Charsets.UTF_8)
                            if (text != lastSent && !text.endsWith("�")) {
                                lastSent = text
                                // onChunk تُستدعى من خيط الخلفية؛ الواجهة تحدّث الحالة بأمان
                                onChunk(text)
                            }
                            return job.isActive
                        }
                    }
                )
                job.ensureActive()
                val out = String(bytes.toByteArray(), Charsets.UTF_8).trim()
                    .removeSuffix("<|im_end|>").removeSuffix("<end_of_turn>").trim()
                when {
                    out.isNotBlank() -> out
                    rc == -3 -> "النموذج تحمّل بصح فشل في قراءة الرسالة (رمز -3). عاود المحاولة برسالة قصيرة."
                    rc < 0 -> "صرا مشكل في تشغيل النموذج (رمز $rc). عاود المحاولة، ولا احذف النموذج وعاود نزلو من مدير التحميل."
                    else -> "ما لقيتش واش نقول. عاود قولي بصيغة أخرى."
                }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                "صرا مشكل في تشغيل النموذج على هاد الهاتف: ${e.message ?: e.javaClass.simpleName}. عاود المحاولة."
            }
        }
    }
}

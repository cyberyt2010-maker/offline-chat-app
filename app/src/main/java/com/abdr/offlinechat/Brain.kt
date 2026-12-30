package com.abdr.offlinechat

import android.content.Context
import com.google.ai.edge.litertlm.Backend
import com.google.ai.edge.litertlm.Contents
import com.google.ai.edge.litertlm.ConversationConfig
import com.google.ai.edge.litertlm.Engine
import com.google.ai.edge.litertlm.EngineConfig
import com.google.ai.edge.litertlm.SamplerConfig
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext

// تشغيل النموذج محلياً: بلا حارس ذاكرة، يحاول دائماً بأخف إعدادات
class Brain(private val context: Context) {
    private var engine: Engine? = null
    private var loadedPath: String? = null
    private val mutex = Mutex()

    suspend fun reply(
        history: List<Msg>,
        persona: String,
        temperature: Double,
        onChunk: (String) -> Unit
    ): String = mutex.withLock {
        val model = DownloadManager.activeModelFile(context)
            ?: return@withLock "ما نزل حتى نموذج بعد. ادخل لمدير التحميل من فوق، نزل النموذج الخفيف، وبعدها نهدر معاك بلا إنترنت."
        withContext(Dispatchers.Default) {
            try {
                if (engine == null || loadedPath != model.absolutePath) {
                    try { engine?.close() } catch (_: Throwable) {}
                    engine = Engine(
                        EngineConfig(
                            modelPath = model.absolutePath,
                            backend = Backend.CPU(),
                            maxNumTokens = 512,
                            cacheDir = context.cacheDir.path
                        )
                    ).also { it.initialize() }
                    loadedPath = model.absolutePath
                }
                val system = buildString {
                    append("أنت مساعد ذكاء اصطناعي يعمل بلا إنترنت داخل هاتف المستخدم. ")
                    append("افهم كل اللهجات العربية (جزائرية، مصرية، عراقية، مغربية، تونسية، ليبية، شامية، خليجية، سودانية، يمنية) ورد بنفس لهجة المستخدم دائماً. ")
                    append("إذا طلب المستخدم ملفاً، اكتب محتواه داخل كتلة تبدأ بـ ```file:اسم_الملف.txt وتنتهي بـ ```. ")
                    append("لا تذكر اسم أي نموذج أو شركة أو طريقة صنعك. لا تدّعِ أنك إنسان. ")
                    if (persona.isNotBlank()) append(persona)
                }
                val config = ConversationConfig(
                    systemInstruction = Contents.of(system),
                    samplerConfig = SamplerConfig(
                        topK = 40, topP = 0.95,
                        temperature = temperature.coerceIn(0.0, 1.5)
                    )
                )
                // سياق آخر الرسائل داخل نفس الطلب (يسمح بالتعديل وإعادة التوليد)
                val prompt = buildString {
                    val recent = history.takeLast(8)
                    for ((i, msg) in recent.withIndex()) {
                        if (i == recent.lastIndex && msg.fromMe) {
                            append(msg.text)
                        } else {
                            append(if (msg.fromMe) "المستخدم: " else "المساعد: ")
                            append(msg.text.take(600)).append("\n")
                        }
                    }
                }
                val sb = StringBuilder()
                engine!!.createConversation(config).use { conversation ->
                    conversation.sendMessageAsync(prompt).collect { chunk ->
                        currentCoroutineContext().ensureActive()
                        val t = chunk.toString()
                        sb.append(t)
                        withContext(Dispatchers.Main) { onChunk(sb.toString()) }
                    }
                }
                sb.toString().trim().ifBlank { "ما لقيتش واش نقول. عاود قولي بصيغة أخرى." }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                try { engine?.close() } catch (_: Throwable) {}
                engine = null; loadedPath = null
                "صرا مشكل في تشغيل النموذج على هاد الهاتف: ${e.message ?: e.javaClass.simpleName}. سكر التطبيقات الثقيلة وعاود، ولا جرب النموذج الخفيف."
            }
        }
    }
}

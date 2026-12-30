package com.abdr.offlinechat

import android.content.Context
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.withContext
import okhttp3.OkHttpClient
import okhttp3.Request
import java.io.File
import java.io.FileOutputStream
import java.security.MessageDigest
import java.util.concurrent.TimeUnit

data class ModelInfo(
    val id: String,
    val nameAr: String,
    val sizeLabel: String,
    val expectedBytes: Long,
    val url: String,
    val fileName: String,
    val sha256: String?,
    val featuresAr: String,
    val phoneAr: String,
    val template: String // gemma | chatml
)

object ModelCatalog {
    val models = listOf(
        ModelInfo(
            id = "light",
            nameAr = "النموذج الخفيف",
            sizeLabel = "806 MB",
            expectedBytes = 806058240L,
            url = "https://huggingface.co/ggml-org/gemma-3-1b-it-GGUF/resolve/main/gemma-3-1b-it-Q4_K_M.gguf",
            fileName = "core_light.gguf",
            sha256 = null,
            featuresAr = "الأسرع والأخف. يجاوب على الأسئلة البسيطة، يلخص، يترجم جمل قصيرة، ويكتب نصوص قصيرة. العربية واللهجات عنده محدودة وقد يغلط، فهو للاستعمال اليومي الخفيف.",
            phoneAr = "يخدم على أي هاتف، حتى الضعيف والقديم. هذا هو الاختيار المناسب للبداية.",
            template = "gemma"
        ),
        ModelInfo(
            id = "balanced",
            nameAr = "النموذج المتوسط",
            sizeLabel = "2.10 GB",
            expectedBytes = 2104932768L,
            url = "https://huggingface.co/Qwen/Qwen2.5-3B-Instruct-GGUF/resolve/main/qwen2.5-3b-instruct-q4_k_m.gguf",
            fileName = "core_balanced.gguf",
            sha256 = null,
            featuresAr = "توازن بين القوة والسرعة. عربية ولهجات أحسن بكثير، فهم أعمق للملفات، كتابة وبرمجة متوسطة، وردود أطول وأدق من الخفيف.",
            phoneAr = "أثقل على الذاكرة والتخزين، بصح التطبيق يحاول يشغلو في كل الأحوال.",
            template = "chatml"
        ),
        ModelInfo(
            id = "strong",
            nameAr = "النموذج القوي",
            sizeLabel = "2.49 GB",
            expectedBytes = 2489757856L,
            url = "https://huggingface.co/ggml-org/gemma-3-4b-it-GGUF/resolve/main/gemma-3-4b-it-Q4_K_M.gguf",
            fileName = "core_strong.gguf",
            sha256 = null,
            featuresAr = "الأقوى والأذكى: أحسن فهم للهجات والعربية، تحليل ملفات، برمجة، كتابة طويلة، واستنتاج. ردوده الأقرب لتطبيقات الدردشة الكبيرة، بصح أبطأ.",
            phoneAr = "الأثقل حجماً وذاكرة، والتطبيق يحاول يشغلو في كل الأحوال.",
            template = "gemma"
        )
    )
    fun byId(id: String) = models.firstOrNull { it.id == id }
}

data class DownloadState(
    val downloaded: Long = 0,
    val total: Long = 0,
    val running: Boolean = false,
    val error: String? = null,
    val verified: Boolean? = null
)

object DownloadManager {
    private val _states = MutableStateFlow<Map<String, DownloadState>>(emptyMap())
    val states: StateFlow<Map<String, DownloadState>> = _states
    @Volatile private var pauseFlags = mutableSetOf<String>()

    @Volatile private var lastNotif = 0L
    private val client = OkHttpClient.Builder()
        .connectTimeout(30, TimeUnit.SECONDS)
        .readTimeout(60, TimeUnit.SECONDS)
        .build()

    fun fileFor(context: Context, m: ModelInfo): File =
        File(File(context.filesDir, "models/${m.id}"), m.fileName)

    fun isComplete(context: Context, m: ModelInfo): Boolean {
        val f = fileFor(context, m)
        return f.exists() && f.length() >= m.expectedBytes
    }

    fun activeId(context: Context): String? =
        context.getSharedPreferences("chat_prefs", Context.MODE_PRIVATE)
            .getString("active_model", null)

    fun setActive(context: Context, id: String) {
        context.getSharedPreferences("chat_prefs", Context.MODE_PRIVATE)
            .edit().putString("active_model", id).apply()
    }

    fun activeModel(context: Context): Pair<ModelInfo, File>? {
        val active = activeId(context)
        val ordered = ModelCatalog.models.sortedByDescending { it.id == active }
        for (m in ordered) if (isComplete(context, m)) return m to fileFor(context, m)
        return null
    }

    fun pause(id: String) { pauseFlags.add(id) }

    private fun update(id: String, s: DownloadState) {
        _states.value = _states.value + (id to s)
    }

    suspend fun download(context: Context, m: ModelInfo) = withContext(Dispatchers.IO) {
        KeepAliveService.begin(context, "تحميل ${m.nameAr}", "يبدا التحميل...", 0)
        try {
        downloadInner(context, m)
        } finally {
            KeepAliveService.end(context)
            if (isComplete(context, m) && !AppState.foreground &&
                Prefs.notifications(context)) {
                KeepAliveService.notifyDownloadDone(context, m.nameAr)
            }
        }
    }

    private suspend fun downloadInner(context: Context, m: ModelInfo) {
        pauseFlags.remove(m.id)
        val dest = fileFor(context, m)
        dest.parentFile?.mkdirs()
        var attempt = 0
        while (attempt < 5) {
            try {
                val existing = if (dest.exists()) dest.length() else 0L
                if (existing >= m.expectedBytes) break
                val reqBuilder = Request.Builder().url(m.url)
                if (existing > 0) reqBuilder.header("Range", "bytes=$existing-")
                client.newCall(reqBuilder.build()).execute().use { resp ->
                    if (resp.code == 416) return@use
                    if (!resp.isSuccessful) throw RuntimeException("HTTP ${resp.code}")
                    val append = existing > 0 && resp.code == 206
                    if (!append && existing > 0) dest.delete()
                    var done = if (append) existing else 0L
                    val body = resp.body ?: throw RuntimeException("empty body")
                    body.byteStream().use { input ->
                        FileOutputStream(dest, append).use { out ->
                            val buf = ByteArray(128 * 1024)
                            while (true) {
                                if (pauseFlags.contains(m.id)) {
                                    update(m.id, DownloadState(done, m.expectedBytes, false))
                                    return
                                }
                                val n = input.read(buf)
                                if (n < 0) break
                                out.write(buf, 0, n)
                                done += n
                                update(m.id, DownloadState(done, m.expectedBytes, true))
                                val now = System.currentTimeMillis()
                                if (now - lastNotif > 1000) {
                                    lastNotif = now
                                    val pct = if (m.expectedBytes > 0)
                                        (done * 100 / m.expectedBytes).toInt() else 0
                                    KeepAliveService.update(
                                        context, "تحميل ${m.nameAr}",
                                        "$pct% — ${done / 1048576} / ${m.expectedBytes / 1048576} MB",
                                        pct)
                                }
                            }
                        }
                    }
                }
                if (dest.length() >= m.expectedBytes) break
                attempt++
            } catch (e: CancellationException) {
                throw e
            } catch (e: Throwable) {
                attempt++
                if (attempt >= 5) {
                    update(m.id, DownloadState(
                        if (dest.exists()) dest.length() else 0, m.expectedBytes, false,
                        error = e.message ?: e.javaClass.simpleName))
                    return
                }
                Thread.sleep(2000L * attempt)
            }
        }
        val len = if (dest.exists()) dest.length() else 0
        var verified: Boolean? = null
        if (len >= m.expectedBytes && m.sha256 != null) {
            verified = sha256(dest) == m.sha256
        }
        update(m.id, DownloadState(len, m.expectedBytes, false, verified = verified))
        if (len >= m.expectedBytes && activeId(context) == null) setActive(context, m.id)
    }

    private fun sha256(f: File): String {
        val md = MessageDigest.getInstance("SHA-256")
        f.inputStream().use { input ->
            val buf = ByteArray(1024 * 1024)
            while (true) {
                val n = input.read(buf)
                if (n < 0) break
                md.update(buf, 0, n)
            }
        }
        return md.digest().joinToString("") { "%02x".format(it) }
    }

    fun delete(context: Context, m: ModelInfo) {
        fileFor(context, m).delete()
        update(m.id, DownloadState())
        if (activeId(context) == m.id) setActive(context, "")
    }
}

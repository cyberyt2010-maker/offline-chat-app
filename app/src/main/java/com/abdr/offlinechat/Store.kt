package com.abdr.offlinechat

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.io.File

data class Msg(
    val id: Long = System.nanoTime(),
    val fromMe: Boolean,
    var text: String,
    val time: Long = System.currentTimeMillis(),
    val attachment: String? = null
)

data class Chat(
    val id: Long = System.nanoTime(),
    var title: String = "محادثة جديدة",
    val messages: MutableList<Msg> = mutableListOf(),
    var updated: Long = System.currentTimeMillis()
)

object Store {
    private fun file(context: Context) = File(context.filesDir, "chats.json")

    fun load(context: Context): MutableList<Chat> {
        val f = file(context)
        if (!f.exists()) return mutableListOf()
        return try {
            val arr = JSONArray(f.readText())
            val chats = mutableListOf<Chat>()
            for (i in 0 until arr.length()) {
                val o = arr.getJSONObject(i)
                val msgs = mutableListOf<Msg>()
                val ma = o.optJSONArray("messages") ?: JSONArray()
                for (j in 0 until ma.length()) {
                    val mo = ma.getJSONObject(j)
                    msgs.add(Msg(
                        id = mo.optLong("id", j.toLong()),
                        fromMe = mo.optBoolean("fromMe"),
                        text = mo.optString("text"),
                        time = mo.optLong("time"),
                        attachment = mo.optString("attachment").ifBlank { null }
                    ))
                }
                chats.add(Chat(o.optLong("id", i.toLong()), o.optString("title", "محادثة"), msgs, o.optLong("updated")))
            }
            chats.sortedByDescending { it.updated }.toMutableList()
        } catch (_: Throwable) { mutableListOf() }
    }

    fun save(context: Context, chats: List<Chat>) {
        try {
            val arr = JSONArray()
            for (c in chats) {
                val o = JSONObject()
                o.put("id", c.id); o.put("title", c.title); o.put("updated", c.updated)
                val ma = JSONArray()
                for (m in c.messages) {
                    val mo = JSONObject()
                    mo.put("id", m.id); mo.put("fromMe", m.fromMe); mo.put("text", m.text)
                    mo.put("time", m.time); mo.put("attachment", m.attachment ?: "")
                    ma.put(mo)
                }
                o.put("messages", ma)
                arr.put(o)
            }
            file(context).writeText(arr.toString())
        } catch (_: Throwable) {}
    }
}

// نصوص الواجهة بالعربية/الإنجليزية حسب إعداد اللغة
fun tr(context: Context, ar: String, en: String): String =
    if (Prefs.uiLang(context) == "en") en else ar

object Prefs {
    private fun p(context: Context) =
        context.getSharedPreferences("chat_prefs", Context.MODE_PRIVATE)
    fun persona(context: Context) = p(context).getString("persona", "") ?: ""
    fun setPersona(context: Context, v: String) = p(context).edit().putString("persona", v).apply()
    fun temperature(context: Context) = p(context).getFloat("temperature", 0.8f).toDouble()
    fun setTemperature(context: Context, v: Double) =
        p(context).edit().putFloat("temperature", v.toFloat()).apply()
    fun ttsOn(context: Context) = p(context).getBoolean("tts", false)
    fun setTtsOn(context: Context, v: Boolean) = p(context).edit().putBoolean("tts", v).apply()
    fun assistantName(context: Context) = p(context).getString("assistant_name", "المساعد") ?: "المساعد"
    fun setAssistantName(context: Context, v: String) =
        p(context).edit().putString("assistant_name", v.ifBlank { "المساعد" }).apply()
    fun avatarPath(context: Context) = p(context).getString("avatar_path", "") ?: ""
    fun setAvatarPath(context: Context, v: String) = p(context).edit().putString("avatar_path", v).apply()
    fun maxReplyTokens(context: Context) = p(context).getInt("max_tokens", 320)
    fun setMaxReplyTokens(context: Context, v: Int) = p(context).edit().putInt("max_tokens", v).apply()
    fun ttsRate(context: Context) = p(context).getFloat("tts_rate", 1f)
    fun setTtsRate(context: Context, v: Float) = p(context).edit().putFloat("tts_rate", v).apply()
    fun ttsPitch(context: Context) = p(context).getFloat("tts_pitch", 1f)
    fun setTtsPitch(context: Context, v: Float) = p(context).edit().putFloat("tts_pitch", v).apply()
    fun voiceInput(context: Context) = p(context).getBoolean("voice_input", true)
    fun setVoiceInput(context: Context, v: Boolean) = p(context).edit().putBoolean("voice_input", v).apply()
    fun uiLang(context: Context) = p(context).getString("ui_lang", "ar") ?: "ar"
    fun setUiLang(context: Context, v: String) = p(context).edit().putString("ui_lang", v).apply()
    fun fontScale(context: Context) = p(context).getFloat("font_scale", 1f)
    fun setFontScale(context: Context, v: Float) = p(context).edit().putFloat("font_scale", v).apply()
    fun notifications(context: Context) = p(context).getBoolean("notifications", true)
    fun setNotifications(context: Context, v: Boolean) = p(context).edit().putBoolean("notifications", v).apply()
}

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
}

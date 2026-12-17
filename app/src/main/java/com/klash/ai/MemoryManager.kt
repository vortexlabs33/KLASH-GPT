package com.klash.ai

import android.content.Context
import android.content.SharedPreferences

class MemoryManager(context: Context) {
    private val prefs: SharedPreferences =
        context.getSharedPreferences("klash_ai_prefs", Context.MODE_PRIVATE)

    var apiKey: String
        get() = prefs.getString("api_key", "") ?: ""
        set(value) = prefs.edit().putString("api_key", value.trim()).apply()

    var isListeningEnabled: Boolean
        get() = prefs.getBoolean("listening_enabled", false)
        set(value) = prefs.edit().putBoolean("listening_enabled", value).apply()

    var personalMemoryJson: String
        get() = prefs.getString(
            "personal_memory",
            """{"name":"Rufai Ikhlas Ajibola","brand":"KLASH / KLASH WORLD","location":"Osogbo, Nigeria","style":"Direct, sharp, practical"}"""
        ) ?: "{}"
        set(value) = prefs.edit().putString("personal_memory", value).apply()

    fun resolveEndpointAndModel(): Pair<String, String> {
        val key = apiKey
        return if (key.startsWith("sk-or-")) {
            Pair("https://openrouter.ai/api/v1/chat/completions", "openrouter/free")
        } else {
            Pair("https://api.groq.com/openai/v1/chat/completions", "llama-3.3-70b-versatile")
        }
    }
}

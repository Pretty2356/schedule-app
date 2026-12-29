package com.example.schedule

import android.content.Context
import android.content.SharedPreferences
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.Color

class ThemeDef(
    val name: String,
    val top: Color, val mid: Color, val bot: Color,
    val b1: Color, val b2: Color, val b3: Color
)

class AccentDef(val name: String, val a: Color, val b: Color)

val Themes = listOf(
    ThemeDef("Аврора", Color(0xFF0B1020), Color(0xFF1A1038), Color(0xFF0E1A33), Color(0x886A5CFF), Color(0x77FF7A59), Color(0x6633D1C6)),
    ThemeDef("Закат", Color(0xFF1A0B1F), Color(0xFF3A1230), Color(0xFF1F0E1A), Color(0x88FF5E7E), Color(0x77FFA24C), Color(0x66B84CFF)),
    ThemeDef("Океан", Color(0xFF061826), Color(0xFF0A2A44), Color(0xFF06202E), Color(0x88268BFF), Color(0x7733D1C6), Color(0x663C5CFF)),
    ThemeDef("Лес", Color(0xFF08150F), Color(0xFF0F2A1C), Color(0xFF08180F), Color(0x8833C77A), Color(0x77C2D14C), Color(0x6633B5D1)),
    ThemeDef("Ночь", Color(0xFF05060C), Color(0xFF0B0F24), Color(0xFF05060C), Color(0x663C4CFF), Color(0x44784CFF), Color(0x442E5CD6)),
    ThemeDef("AMOLED", Color(0xFF000000), Color(0xFF000000), Color(0xFF000000), Color(0x336A5CFF), Color(0x22FF7A59), Color(0x2233D1C6))
)

val Accents = listOf(
    AccentDef("Фиолет", Color(0xFF7C6CFF), Color(0xFFFF7A9C)),
    AccentDef("Синий", Color(0xFF4C7DFF), Color(0xFF2EC4D6)),
    AccentDef("Зелёный", Color(0xFF3DBE7A), Color(0xFFC2D14C)),
    AccentDef("Оранж", Color(0xFFFF9F43), Color(0xFFFF5E7E)),
    AccentDef("Розовый", Color(0xFFFF6B9D), Color(0xFFA15CFF)),
    AccentDef("Красный", Color(0xFFFF5252), Color(0xFFFF9F43)),
    AccentDef("Бирюза", Color(0xFF2EC4D6), Color(0xFF3DBE7A)),
    AccentDef("Золото", Color(0xFFFFD27A), Color(0xFFFF9F43))
)

/** Настройки оформления, уведомлений, сервера. Значения — Compose-состояние, поэтому экран обновляется сам. */
object Settings {
    private var sp: SharedPreferences? = null
    private var loaded = false

    var theme by mutableIntStateOf(0)
    var accent by mutableIntStateOf(0)
    var snow by mutableStateOf(true)
    var snowCount by mutableIntStateOf(70)
    var glass by mutableFloatStateOf(0.20f)
    var cardByAccent by mutableStateOf(false)
    var remind by mutableIntStateOf(10)
    var chatNotify by mutableStateOf(true)
    var linkPreview by mutableStateOf(true)
    var miniPlayer by mutableStateOf(true)
    var homeworkRemind by mutableStateOf(true)
    var shareNowPlaying by mutableStateOf(false)
    var serverUrl by mutableStateOf("")
    var serverKey by mutableStateOf("")
    var repo by mutableStateOf("Pretty2356/schedule-app")
    var autoUpdate by mutableStateOf(true)
    var chatBubble by mutableIntStateOf(-1)          // -1 — цвет приложения, иначе индекс в Accents
    var chatBg by mutableIntStateOf(0)               // 0 — без фона, 1..N — готовые, CHAT_BG_PHOTO — своё фото
    var chatBgDim by mutableFloatStateOf(0.35f)
    var chatBgVersion by mutableIntStateOf(0)

    @Synchronized
    fun init(c: Context) {
        if (sp == null) sp = c.applicationContext.getSharedPreferences("ui", Context.MODE_PRIVATE)
        if (loaded) return
        val s = sp ?: return
        theme = s.getInt("theme", 0)
        accent = s.getInt("accent", 0)
        snow = s.getBoolean("snow", true)
        snowCount = s.getInt("snowCount", 70)
        glass = s.getFloat("glass", 0.20f)
        cardByAccent = s.getBoolean("cardByAccent", false)
        remind = s.getInt("remind", 10)
        chatNotify = s.getBoolean("chatNotify", true)
        linkPreview = s.getBoolean("linkPreview", true)
        miniPlayer = s.getBoolean("miniPlayer", true)
        homeworkRemind = s.getBoolean("homeworkRemind", true)
        shareNowPlaying = s.getBoolean("shareNowPlaying", false)
        serverUrl = (s.getString("serverUrl", "") ?: "").ifBlank { BuildConfig.SUPABASE_URL }
        serverKey = (s.getString("serverKey", "") ?: "").ifBlank { BuildConfig.SUPABASE_ANON_KEY }
        repo = s.getString("repo", "Pretty2356/schedule-app") ?: "Pretty2356/schedule-app"
        autoUpdate = s.getBoolean("autoUpdate", true)
        chatBubble = s.getInt("chatBubble", -1)
        chatBg = s.getInt("chatBg", 0)
        chatBgDim = s.getFloat("chatBgDim", 0.35f)
        chatBgVersion = s.getInt("chatBgVersion", 0)
        loaded = true
    }

    private fun put(k: String, v: Any) {
        val e = sp?.edit() ?: return
        when (v) {
            is Int -> e.putInt(k, v)
            is Boolean -> e.putBoolean(k, v)
            is Float -> e.putFloat(k, v)
            is String -> e.putString(k, v)
        }
        e.apply()
    }

    fun accentPair(): AccentDef = Accents[accent.coerceIn(0, Accents.lastIndex)]
    fun chatBubblePair(): AccentDef =
        if (chatBubble in Accents.indices) Accents[chatBubble] else accentPair()

    fun themeDef(): ThemeDef = Themes[theme.coerceIn(0, Themes.lastIndex)]

    fun saveTheme(v: Int) { theme = v; put("theme", v) }
    fun saveAccent(v: Int) { accent = v; put("accent", v) }
    fun saveSnow(v: Boolean) { snow = v; put("snow", v) }
    fun saveSnowCount(v: Int) { snowCount = v; put("snowCount", v) }
    fun saveGlass(v: Float) { glass = v; put("glass", v) }
    fun saveCardByAccent(v: Boolean) { cardByAccent = v; put("cardByAccent", v) }
    fun saveRemind(v: Int) { remind = v; put("remind", v) }
    fun saveChatNotify(v: Boolean) { chatNotify = v; put("chatNotify", v) }
    fun saveLinkPreview(v: Boolean) { linkPreview = v; put("linkPreview", v) }
    fun saveMiniPlayer(v: Boolean) { miniPlayer = v; put("miniPlayer", v) }
    fun saveHomeworkRemind(v: Boolean) { homeworkRemind = v; put("homeworkRemind", v) }
    fun saveShareNowPlaying(v: Boolean) { shareNowPlaying = v; put("shareNowPlaying", v) }
    fun setServer(url: String, key: String) {
        serverUrl = url; serverKey = key
        put("serverUrl", url); put("serverKey", key)
    }
    fun saveRepo(v: String) { repo = v; put("repo", v) }
    fun saveAutoUpdate(v: Boolean) { autoUpdate = v; put("autoUpdate", v) }
    fun saveChatBubble(v: Int) { chatBubble = v; put("chatBubble", v) }
    fun saveChatBg(v: Int) { chatBg = v; put("chatBg", v) }
    fun saveChatBgDim(v: Float) { chatBgDim = v; put("chatBgDim", v) }
    fun bumpChatBgVersion() { chatBgVersion += 1; put("chatBgVersion", chatBgVersion) }
}

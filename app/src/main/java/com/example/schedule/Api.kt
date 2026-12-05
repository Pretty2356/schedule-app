package com.example.schedule

import android.content.Context
import org.json.JSONArray
import org.json.JSONObject
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

class User(val id: String, val email: String, val name: String)
class Msg(val id: Long, val userId: String, val name: String, val body: String, val createdAt: String)

/** SQL, который нужно один раз выполнить в Supabase (SQL Editor). */
val SETUP_SQL = """
create table if not exists public.messages (
  id bigint generated always as identity primary key,
  room text not null,
  user_id uuid not null default auth.uid(),
  name text not null,
  body text not null check (char_length(body) between 1 and 2000),
  created_at timestamptz not null default now()
);
create index if not exists messages_room_id_idx on public.messages (room, id desc);
alter table public.messages enable row level security;
drop policy if exists "read messages" on public.messages;
drop policy if exists "write messages" on public.messages;
create policy "read messages" on public.messages for select to authenticated using (true);
create policy "write messages" on public.messages for insert to authenticated with check (auth.uid() = user_id);
""".trimIndent()

/** Вход, токены и данные профиля. */
object Session {
    private fun sp(c: Context) = c.applicationContext.getSharedPreferences("auth", Context.MODE_PRIVATE)

    fun user(c: Context): User? {
        val s = sp(c)
        val id = s.getString("id", null) ?: return null
        return User(id, s.getString("email", "") ?: "", s.getString("name", "") ?: "")
    }

    fun access(c: Context): String = sp(c).getString("access", "") ?: ""
    fun refresh(c: Context): String = sp(c).getString("refresh", "") ?: ""
    fun expires(c: Context): Long = sp(c).getLong("exp", 0L)

    fun saveAuth(c: Context, j: JSONObject) {
        val u = j.optJSONObject("user") ?: return
        val meta = u.optJSONObject("user_metadata")
        val email = u.optString("email")
        val name = (meta?.optString("name") ?: "").ifBlank { email.substringBefore('@') }
        sp(c).edit()
            .putString("id", u.optString("id"))
            .putString("email", email)
            .putString("name", name)
            .putString("access", j.optString("access_token"))
            .putString("refresh", j.optString("refresh_token"))
            .putLong("exp", System.currentTimeMillis() / 1000 + j.optLong("expires_in", 3600L))
            .apply()
    }

    fun setName(c: Context, name: String) {
        sp(c).edit().putString("name", name).apply()
    }

    fun clear(c: Context) {
        sp(c).edit().clear().apply()
    }
}

/** Минимальный клиент Supabase (Auth + REST) без сторонних библиотек. Вызывать не из главного потока. */
object Api {
    fun configured(): Boolean = Settings.serverUrl.isNotBlank() && Settings.serverKey.isNotBlank()

    private fun base(): String = Settings.serverUrl.trim().trimEnd('/')

    private fun call(
        method: String,
        path: String,
        body: String? = null,
        token: String? = null,
        prefer: String? = null
    ): Pair<Int, String> {
        val conn = URL(base() + path).openConnection() as HttpURLConnection
        conn.requestMethod = method
        conn.connectTimeout = 15000
        conn.readTimeout = 20000
        conn.setRequestProperty("apikey", Settings.serverKey.trim())
        if (token != null) conn.setRequestProperty("Authorization", "Bearer $token")
        conn.setRequestProperty("Content-Type", "application/json")
        if (prefer != null) conn.setRequestProperty("Prefer", prefer)
        if (body != null) {
            conn.doOutput = true
            conn.outputStream.use { it.write(body.toByteArray(Charsets.UTF_8)) }
        }
        val code = conn.responseCode
        val stream = if (code in 200..299) conn.inputStream else conn.errorStream
        val text = stream?.bufferedReader()?.use { it.readText() } ?: ""
        return code to text
    }

    private fun errorText(code: Int, text: String): String {
        val raw = runCatching {
            val j = JSONObject(text)
            listOf("msg", "error_description", "message", "hint", "error")
                .map { j.optString(it) }
                .firstOrNull { it.isNotBlank() }
        }.getOrNull() ?: "Ошибка сервера ($code)"
        return when {
            raw.contains("Invalid login credentials", true) -> "Неверная почта или пароль"
            raw.contains("already registered", true) -> "Эта почта уже зарегистрирована"
            raw.contains("Password should be", true) -> "Пароль слишком короткий (минимум 6 символов)"
            raw.contains("Email not confirmed", true) -> "Почта не подтверждена"
            raw.contains("rate limit", true) -> "Слишком много попыток, подождите немного"
            code == 401 || code == 403 -> "Нет доступа ($raw). Проверьте ключ и выполнение SQL"
            code == 404 -> "Таблица не найдена. Выполните SQL из настроек сервера"
            else -> raw
        }
    }

    /** true — вход выполнен сразу; false — нужно подтвердить почту. */
    fun signUp(c: Context, email: String, pass: String, name: String): Result<Boolean> = runCatching {
        val body = JSONObject()
            .put("email", email.trim())
            .put("password", pass)
            .put("data", JSONObject().put("name", name.trim()))
            .toString()
        val (code, text) = call("POST", "/auth/v1/signup", body)
        if (code !in 200..299) throw Exception(errorText(code, text))
        val j = JSONObject(text)
        if (j.has("access_token")) {
            Session.saveAuth(c, j)
            true
        } else {
            false
        }
    }

    fun signIn(c: Context, email: String, pass: String): Result<Boolean> = runCatching {
        val body = JSONObject().put("email", email.trim()).put("password", pass).toString()
        val (code, text) = call("POST", "/auth/v1/token?grant_type=password", body)
        if (code !in 200..299) throw Exception(errorText(code, text))
        Session.saveAuth(c, JSONObject(text))
        true
    }

    private fun token(c: Context): String {
        val access = Session.access(c)
        val now = System.currentTimeMillis() / 1000
        if (access.isNotEmpty() && now < Session.expires(c) - 60) return access
        val r = Session.refresh(c)
        if (r.isEmpty()) throw Exception("Нужно войти заново")
        val (code, text) = call("POST", "/auth/v1/token?grant_type=refresh_token", JSONObject().put("refresh_token", r).toString())
        if (code !in 200..299) throw Exception("Сессия истекла, войдите заново")
        Session.saveAuth(c, JSONObject(text))
        return Session.access(c)
    }

    fun updateName(c: Context, name: String): Result<Boolean> = runCatching {
        val body = JSONObject().put("data", JSONObject().put("name", name.trim())).toString()
        val (code, text) = call("PUT", "/auth/v1/user", body, token(c))
        if (code !in 200..299) throw Exception(errorText(code, text))
        Session.setName(c, name.trim())
        true
    }

    /** afterId <= 0: последние 50 сообщений; иначе — только новее afterId. */
    fun fetchMessages(c: Context, room: String, afterId: Long): Result<List<Msg>> = runCatching {
        val enc = URLEncoder.encode(room, "UTF-8").replace("+", "%20")
        val path = if (afterId <= 0L)
            "/rest/v1/messages?room=eq.$enc&order=id.desc&limit=50"
        else
            "/rest/v1/messages?room=eq.$enc&id=gt.$afterId&order=id.asc&limit=100"
        val (code, text) = call("GET", path, null, token(c))
        if (code !in 200..299) throw Exception(errorText(code, text))
        val arr = JSONArray(text)
        val list = (0 until arr.length()).map {
            val o = arr.getJSONObject(it)
            Msg(o.getLong("id"), o.optString("user_id"), o.optString("name"), o.optString("body"), o.optString("created_at"))
        }
        if (afterId <= 0L) list.reversed() else list
    }

    fun sendMessage(c: Context, room: String, name: String, body: String): Result<Boolean> = runCatching {
        val json = JSONObject().put("room", room).put("name", name).put("body", body).toString()
        val (code, text) = call("POST", "/rest/v1/messages", json, token(c), "return=minimal")
        if (code !in 200..299) throw Exception(errorText(code, text))
        true
    }
}

/** Список комнат чата и «прочитанное». */
object Rooms {
    private fun sp(c: Context) = c.applicationContext.getSharedPreferences("rooms", Context.MODE_PRIVATE)

    fun list(c: Context): List<String> {
        val out = mutableListOf("general")
        val g = Store.group(c).ifBlank { availableGroups(c).firstOrNull() ?: "" }
        if (g.isNotBlank()) out += "group:$g"
        out += (sp(c).getString("custom", "") ?: "").split('\n').filter { it.isNotBlank() }
        return out.distinct()
    }

    fun add(c: Context, name: String) {
        val n = name.trim().take(40)
        if (n.isEmpty()) return
        val cur = (sp(c).getString("custom", "") ?: "").split('\n').filter { it.isNotBlank() }
        val room = "room:$n"
        if (room in cur) return
        sp(c).edit().putString("custom", (cur + room).joinToString("\n")).apply()
    }

    fun remove(c: Context, room: String) {
        val cur = (sp(c).getString("custom", "") ?: "").split('\n').filter { it.isNotBlank() && it != room }
        sp(c).edit().putString("custom", cur.joinToString("\n")).apply()
    }

    fun seen(c: Context, room: String): Long = sp(c).getLong("seen_$room", 0L)
    fun setSeen(c: Context, room: String, id: Long) {
        sp(c).edit().putLong("seen_$room", id).apply()
    }

    fun title(room: String): String = when {
        room == "general" -> "🌐 Общий чат"
        room.startsWith("group:") -> "👥 Группа ${room.removePrefix("group:")}"
        room.startsWith("room:") -> "💬 ${room.removePrefix("room:")}"
        else -> room
    }
}

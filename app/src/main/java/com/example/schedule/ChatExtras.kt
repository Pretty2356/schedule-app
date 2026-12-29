package com.example.schedule

import android.content.Context
import android.util.LruCache
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.SpanStyle
import androidx.compose.ui.text.TextLayoutResult
import androidx.compose.ui.text.buildAnnotatedString
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.TextUnit
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.text.HtmlCompat
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.ByteArrayOutputStream
import java.io.File
import java.io.IOException
import java.net.HttpURLConnection
import java.net.InetAddress
import java.net.URL

// ───────────────────────── Черновики ─────────────────────────

/** Недописанное сообщение для каждой комнаты. */
internal object Drafts {
    private fun sp(c: Context) = c.applicationContext.getSharedPreferences("drafts", Context.MODE_PRIVATE)
    fun get(c: Context, room: String): String = sp(c).getString("d_$room", "") ?: ""
    fun set(c: Context, room: String, text: String) {
        val e = sp(c).edit()
        if (text.isBlank()) e.remove("d_$room") else e.putString("d_$room", text)
        e.apply()
    }
}

// ───────────────────────── Кэш сообщений (работа без сети) ─────────────────────────

/** Последние сообщения комнаты на диске: чат открывается и без интернета. */
internal object MsgCache {
    private fun file(c: Context, room: String) =
        File(c.applicationContext.filesDir, "msgcache_" + room.replace(Regex("[^A-Za-z0-9]"), "_") + "_" + room.hashCode() + ".json")

    fun save(c: Context, room: String, list: List<Msg>) {
        runCatching {
            val arr = JSONArray()
            list.forEach { m ->
                val o = JSONObject()
                    .put("id", m.id).put("uid", m.userId).put("name", m.name).put("body", m.body)
                    .put("at", m.createdAt).put("mt", m.mediaType).put("rb", m.replyToBody)
                    .put("dur", m.durationMs).put("mp", m.mediaPath).put("poll", m.pollId).put("ed", m.editedAt)
                if (m.replyToId != null) o.put("rid", m.replyToId)
                arr.put(o)
            }
            file(c, room).writeText(arr.toString())
        }
    }

    fun load(c: Context, room: String): List<Msg> = runCatching {
        val f = file(c, room)
        if (!f.exists()) return@runCatching emptyList<Msg>()
        val arr = JSONArray(f.readText())
        (0 until arr.length()).map {
            val o = arr.getJSONObject(it)
            Msg(
                id = o.getLong("id"),
                userId = o.optString("uid"),
                name = o.optString("name"),
                body = o.optString("body"),
                createdAt = o.optString("at"),
                mediaUrl = "", // ссылки на вложения временные, из кэша их не восстановить
                mediaType = o.optString("mt"),
                replyToId = if (o.has("rid")) o.getLong("rid") else null,
                replyToBody = o.optString("rb"),
                durationMs = o.optLong("dur"),
                mediaPath = o.optString("mp"),
                pollId = o.optLong("poll"),
                editedAt = o.optString("ed")
            )
        }
    }.getOrDefault(emptyList())
}

// ───────────────────────── Ссылки в сообщениях ─────────────────────────

private val URL_REGEX = Regex("https?://[^\\s<>\"]+", RegexOption.IGNORE_CASE)

private fun trimUrl(u: String): String = u.trimEnd('.', ',', ')', '!', '?', ';', ':', '\'', '»')

internal fun urlsIn(text: String): List<String> =
    URL_REGEX.findAll(text).map { trimUrl(it.value) }.filter { it.length > 8 }.toList()

/** Текст сообщения: ссылки подсвечены и нажимаются; обычное нажатие и долгое нажатие работают как раньше. */
@Composable
internal fun LinkText(text: String, fontSize: TextUnit, onClick: () -> Unit, onLongClick: () -> Unit) {
    val ctx = LocalContext.current
    val annotated = remember(text) {
        buildAnnotatedString {
            append(text)
            URL_REGEX.findAll(text).forEach { mr ->
                val url = trimUrl(mr.value)
                val start = mr.range.first
                val end = start + url.length
                addStyle(SpanStyle(color = Color(0xFF8AB4FF), textDecoration = TextDecoration.Underline), start, end)
                addStringAnnotation("URL", url, start, end)
            }
        }
    }
    var layout by remember { mutableStateOf<TextLayoutResult?>(null) }
    Text(
        annotated,
        fontSize = fontSize,
        onTextLayout = { layout = it },
        modifier = Modifier.pointerInput(annotated) {
            detectTapGestures(
                onTap = { pos ->
                    val off = layout?.getOffsetForPosition(pos)
                    val hit = off?.let { annotated.getStringAnnotations("URL", it, it).firstOrNull() }
                    if (hit != null) openUrl(ctx, hit.item) else onClick()
                },
                onLongPress = { onLongClick() }
            )
        }
    )
}

internal data class LinkInfo(val title: String, val description: String, val host: String)

/** Предпросмотр ссылки: загружает начало страницы и берёт заголовок и описание. Результаты кэшируются. */
internal object LinkPreviews {
    private val cache = LruCache<String, LinkInfo>(150)
    private val failed = java.util.Collections.synchronizedSet(HashSet<String>())

    fun cached(url: String): LinkInfo? = cache.get(url)

    private fun metaContent(html: String, key: String): String? {
        val k = Regex.escape(key)
        val attr = "content=(?:\"([^\"]*)\"|'([^']*)')"
        val a = Regex("<meta[^>]+(?:property|name)=[\"']$k[\"'][^>]*$attr", RegexOption.IGNORE_CASE).find(html)
        val b = Regex("<meta[^>]+$attr[^>]*(?:property|name)=[\"']$k[\"']", RegexOption.IGNORE_CASE).find(html)
        val m = a ?: b ?: return null
        return (m.groupValues[1].ifBlank { m.groupValues[2] }).takeIf { it.isNotBlank() }
    }

    private fun clean(s: String): String =
        HtmlCompat.fromHtml(s, HtmlCompat.FROM_HTML_MODE_LEGACY).toString().replace(Regex("\\s+"), " ").trim()

    fun load(url: String): LinkInfo? {
        cache.get(url)?.let { return it }
        if (url in failed) return null
        val info = runCatching {
            val u = URL(url)
            val host = u.host ?: return@runCatching null
            if (u.protocol != "http" && u.protocol != "https") return@runCatching null
            val addr = InetAddress.getByName(host)
            if (addr.isLoopbackAddress || addr.isSiteLocalAddress || addr.isLinkLocalAddress || addr.isAnyLocalAddress) {
                return@runCatching null
            }
            val conn = u.openConnection() as HttpURLConnection
            conn.connectTimeout = 5000
            conn.readTimeout = 5000
            conn.instanceFollowRedirects = true
            conn.setRequestProperty("User-Agent", "Mozilla/5.0 (Linux; Android 14) LinkPreview/1.0")
            conn.setRequestProperty("Accept", "text/html")
            if (conn.responseCode !in 200..299) return@runCatching null
            val ctype = conn.contentType ?: ""
            if (!ctype.contains("html", ignoreCase = true)) return@runCatching null
            val cs = Regex("charset=([\\w-]+)", RegexOption.IGNORE_CASE).find(ctype)?.groupValues?.get(1)
                ?.let { runCatching { charset(it) }.getOrNull() } ?: Charsets.UTF_8
            val out = ByteArrayOutputStream()
            conn.inputStream.use { ins ->
                val buf = ByteArray(8192)
                while (out.size() < 120_000) {
                    val n = ins.read(buf)
                    if (n < 0) break
                    out.write(buf, 0, n)
                }
            }
            val html = String(out.toByteArray(), cs)
            val title = metaContent(html, "og:title") ?: metaContent(html, "twitter:title")
                ?: Regex("<title[^>]*>(.*?)</title>", setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL))
                    .find(html)?.groupValues?.get(1)
            val desc = metaContent(html, "og:description") ?: metaContent(html, "description") ?: ""
            val t = clean(title ?: "").take(120)
            if (t.isBlank()) null else LinkInfo(t, clean(desc).take(200), host.removePrefix("www."))
        }.getOrNull()
        if (info != null) cache.put(url, info) else failed.add(url)
        return info
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
internal fun LinkPreviewCard(url: String, onClick: () -> Unit, onLongClick: () -> Unit) {
    if (!Settings.linkPreview) return
    val info by produceState<LinkInfo?>(LinkPreviews.cached(url), url) {
        if (value == null) value = withContext(Dispatchers.IO) { LinkPreviews.load(url) }
    }
    val i = info ?: return
    Column(
        Modifier
            .fillMaxWidth()
            .padding(top = 6.dp, bottom = 2.dp)
            .clip(RoundedCornerShape(10.dp))
            .background(Color.Black.copy(alpha = 0.22f))
            .border(1.dp, Color.White.copy(alpha = 0.25f), RoundedCornerShape(10.dp))
            .combinedClickable(onClick = onClick, onLongClick = onLongClick)
            .padding(horizontal = 10.dp, vertical = 6.dp)
    ) {
        Text(i.host, fontSize = 11.sp, color = Settings.accentPair().a, maxLines = 1)
        Text(i.title, fontSize = 14.sp, fontWeight = FontWeight.Bold, maxLines = 2)
        if (i.description.isNotBlank()) {
            Text(i.description, fontSize = 12.sp, color = Color.White.copy(alpha = 0.75f), maxLines = 2)
        }
    }
}

// ───────────────────────── Мелкие элементы чата ─────────────────────────

@Composable
internal fun UnreadDivider() {
    Box(Modifier.fillMaxWidth().padding(vertical = 4.dp), contentAlignment = Alignment.Center) {
        Text(
            "Новые сообщения",
            fontSize = 12.sp,
            fontWeight = FontWeight.SemiBold,
            modifier = Modifier
                .clip(RoundedCornerShape(12.dp))
                .background(Settings.accentPair().a.copy(alpha = 0.35f))
                .padding(horizontal = 12.dp, vertical = 3.dp)
        )
    }
}

@Composable
internal fun ScrollDownButton(count: Int, modifier: Modifier = Modifier, onClick: () -> Unit) {
    Box(modifier) {
        Box(
            Modifier
                .size(46.dp)
                .clip(CircleShape)
                .background(Color(0xE61C1C22))
                .border(1.dp, Color.White.copy(alpha = 0.2f), CircleShape)
                .clickable(onClick = onClick),
            contentAlignment = Alignment.Center
        ) {
            Icon(Ic.ArrowDown, contentDescription = "Вниз", tint = Color.White, modifier = Modifier.size(24.dp))
        }
        if (count > 0) {
            Text(
                if (count > 99) "99+" else "$count",
                fontSize = 11.sp,
                fontWeight = FontWeight.Bold,
                color = Color.White,
                modifier = Modifier
                    .align(Alignment.TopEnd)
                    .offset(x = 4.dp, y = (-4).dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(Settings.accentPair().a)
                    .padding(horizontal = 6.dp, vertical = 1.dp)
            )
        }
    }
}


// ───────────────────────── Очередь отправки без сети ─────────────────────────

internal data class OutMsg(
    val localId: Long,
    val body: String,
    val replyToId: Long?,
    val replyToBody: String,
    val createdAt: String
)

/** Сообщения, написанные без сети. Хранятся на телефоне и уходят сами, когда сеть появляется. */
internal object Outbox {
    private fun sp(c: Context) = c.applicationContext.getSharedPreferences("outbox", Context.MODE_PRIVATE)

    @Synchronized
    fun list(c: Context, room: String): List<OutMsg> = runCatching {
        val arr = JSONArray(sp(c).getString("q_$room", "[]") ?: "[]")
        (0 until arr.length()).map {
            val o = arr.getJSONObject(it)
            OutMsg(
                localId = o.getLong("id"),
                body = o.optString("body"),
                replyToId = if (o.has("rid")) o.getLong("rid") else null,
                replyToBody = o.optString("rb"),
                createdAt = o.optString("at")
            )
        }
    }.getOrDefault(emptyList())

    private fun write(c: Context, room: String, list: List<OutMsg>) {
        val arr = JSONArray()
        list.forEach { m ->
            val o = JSONObject().put("id", m.localId).put("body", m.body).put("rb", m.replyToBody).put("at", m.createdAt)
            if (m.replyToId != null) o.put("rid", m.replyToId)
            arr.put(o)
        }
        val e = sp(c).edit()
        if (list.isEmpty()) e.remove("q_$room") else e.putString("q_$room", arr.toString())
        e.apply()
    }

    @Synchronized
    fun add(c: Context, room: String, body: String, replyToId: Long?, replyToBody: String): OutMsg {
        val existing = list(c, room)
        // уникальный отрицательный id для показа в списке
        val id = maxOf(System.currentTimeMillis(), (existing.maxOfOrNull { it.localId } ?: 0L) + 1)
        val m = OutMsg(id, body, replyToId, replyToBody, java.time.OffsetDateTime.now().toString())
        write(c, room, existing + m)
        return m
    }

    @Synchronized
    fun remove(c: Context, room: String, localId: Long) {
        write(c, room, list(c, room).filter { it.localId != localId })
    }

    fun rooms(c: Context): List<String> =
        sp(c).all.keys.filter { it.startsWith("q_") }.map { it.removePrefix("q_") }

    /**
     * Отправляет очередь комнаты по порядку. Возвращает число отправленных и текст ошибки, если сервер отклонил сообщение.
     * Останавливается на первой сетевой ошибке и оставляет остальное в очереди.
     */
    @Synchronized
    fun flush(c: Context, room: String): Pair<Int, String?> {
        val name = Session.user(c)?.name ?: return 0 to null
        var sent = 0
        var error: String? = null
        for (m in list(c, room)) {
            val r = Api.sendMessage(c, room, name, m.body, replyToId = m.replyToId, replyToBody = m.replyToBody)
            val e = r.exceptionOrNull()
            when {
                e == null -> {
                    remove(c, room, m.localId)
                    sent++
                }
                e is IOException -> return sent to error
                else -> {
                    // сервер отклонил сообщение: убираем его из очереди, чтобы она не застряла
                    remove(c, room, m.localId)
                    error = e.message ?: "Сообщение не отправлено"
                }
            }
        }
        return sent to error
    }
}

package com.example.schedule

import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.media.MediaMetadata
import android.media.session.MediaController
import android.media.session.MediaSessionManager
import android.media.session.PlaybackState
import android.os.SystemClock
import android.service.notification.NotificationListenerService
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.material3.LocalContentColor
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.core.app.NotificationManagerCompat
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.io.IOException
import java.net.HttpURLConnection
import java.net.URL
import java.net.URLEncoder

/**
 * Пустая служба: само её наличие позволяет пользователю выдать приложению «Доступ к уведомлениям»,
 * а с этим доступом Android разрешает видеть активные медиасессии других плееров (VK Музыка и т.д.).
 * Уведомления и их содержимое приложение не читает.
 */
class MediaListenerService : NotificationListenerService()

/** Что сейчас играет в другом приложении и управление им. */
internal object NowPlaying {
    var active by mutableStateOf(false)
    var title by mutableStateOf("")
    var artist by mutableStateOf("")
    var album by mutableStateOf("")
    var cover by mutableStateOf<ImageBitmap?>(null)
    var playing by mutableStateOf(false)
    var durationMs by mutableLongStateOf(0L)

    /** Трек сейчас опубликован в профиле (чтобы снять его, когда музыка остановилась). */
    var published = false

    private var posMs = 0L
    private var posTime = 0L
    private var speed = 1f
    private var started = false
    private var selfPkg = ""
    private var manager: MediaSessionManager? = null
    private var controllers: List<MediaController> = emptyList()
    private var current: MediaController? = null

    private val callback = object : MediaController.Callback() {
        override fun onPlaybackStateChanged(state: PlaybackState?) = repick()
        override fun onMetadataChanged(metadata: MediaMetadata?) = repick()
        override fun onSessionDestroyed() = repick()
    }

    private val listener = MediaSessionManager.OnActiveSessionsChangedListener { list ->
        attach(list.orEmpty())
    }

    fun hasAccess(c: Context): Boolean =
        NotificationManagerCompat.getEnabledListenerPackages(c).contains(c.packageName)

    fun start(c: Context) {
        if (started || !hasAccess(c)) return
        val app = c.applicationContext
        selfPkg = app.packageName
        val comp = ComponentName(app, MediaListenerService::class.java)
        val m = app.getSystemService(Context.MEDIA_SESSION_SERVICE) as MediaSessionManager
        runCatching {
            m.addOnActiveSessionsChangedListener(listener, comp)
            manager = m
            started = true
            attach(m.getActiveSessions(comp))
        }
    }

    fun stop() {
        runCatching { manager?.removeOnActiveSessionsChangedListener(listener) }
        controllers.forEach { runCatching { it.unregisterCallback(callback) } }
        controllers = emptyList()
        current = null
        started = false
        active = false
    }

    private fun attach(list: List<MediaController>) {
        controllers.forEach { runCatching { it.unregisterCallback(callback) } }
        controllers = list.filter { it.packageName != selfPkg }
        controllers.forEach { runCatching { it.registerCallback(callback) } }
        repick()
    }

    private fun repick() {
        val playingNow = controllers.firstOrNull { it.playbackState?.state == PlaybackState.STATE_PLAYING }
        current = playingNow
            ?: current?.takeIf { cur -> controllers.any { it.sessionToken == cur.sessionToken } }
            ?: controllers.firstOrNull()
        update()
    }

    private fun update() {
        val c = current
        val md = c?.metadata
        val st = c?.playbackState
        if (c == null || md == null) {
            active = false
            return
        }
        title = md.getString(MediaMetadata.METADATA_KEY_TITLE)
            ?: md.getString(MediaMetadata.METADATA_KEY_DISPLAY_TITLE) ?: ""
        artist = md.getString(MediaMetadata.METADATA_KEY_ARTIST)
            ?: md.getString(MediaMetadata.METADATA_KEY_ALBUM_ARTIST)
            ?: md.getString(MediaMetadata.METADATA_KEY_DISPLAY_SUBTITLE) ?: ""
        album = md.getString(MediaMetadata.METADATA_KEY_ALBUM) ?: ""
        durationMs = md.getLong(MediaMetadata.METADATA_KEY_DURATION)
        val bmp = md.getBitmap(MediaMetadata.METADATA_KEY_ALBUM_ART)
            ?: md.getBitmap(MediaMetadata.METADATA_KEY_ART)
            ?: md.getBitmap(MediaMetadata.METADATA_KEY_DISPLAY_ICON)
        cover = bmp?.asImageBitmap()
        val state = st?.state ?: PlaybackState.STATE_NONE
        playing = state == PlaybackState.STATE_PLAYING
        posMs = st?.position ?: 0L
        posTime = st?.lastPositionUpdateTime ?: SystemClock.elapsedRealtime()
        speed = st?.playbackSpeed ?: 1f
        active = title.isNotBlank() && state != PlaybackState.STATE_NONE && state != PlaybackState.STATE_STOPPED
    }

    fun positionMs(): Long {
        if (!playing) return posMs
        val p = posMs + ((SystemClock.elapsedRealtime() - posTime) * speed).toLong()
        return if (durationMs > 0) p.coerceAtMost(durationMs) else p
    }

    fun playPause() {
        current?.transportControls?.let { if (playing) it.pause() else it.play() }
    }
    fun next() { current?.transportControls?.skipToNext() }
    fun previous() { current?.transportControls?.skipToPrevious() }
    fun seekTo(ms: Long) { current?.transportControls?.seekTo(ms) }
    fun openSource() { runCatching { current?.sessionActivity?.send() } }
}

// ───────────────────────── Панель плеера ─────────────────────────

@Composable
internal fun MiniPlayerBar(modifier: Modifier = Modifier) {
    if (!Settings.miniPlayer || !NowPlaying.active) return
    val accent = Settings.accentPair()
    var pos by remember { mutableStateOf(0L) }
    var showLyrics by remember { mutableStateOf(false) }

    LaunchedEffect(NowPlaying.title, NowPlaying.playing) {
        while (true) {
            pos = NowPlaying.positionMs()
            delay(500)
        }
    }

    GlassCard(modifier.fillMaxWidth(), corner = 22) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            val cover = NowPlaying.cover
            Box(
                Modifier
                    .size(46.dp)
                    .clip(RoundedCornerShape(10.dp))
                    .background(Color.White.copy(alpha = 0.12f))
                    .clickable { NowPlaying.openSource() },
                contentAlignment = Alignment.Center
            ) {
                if (cover != null) {
                    Image(cover, contentDescription = null, contentScale = ContentScale.Crop, modifier = Modifier.fillMaxSize())
                } else {
                    Icon(Ic.Notes, contentDescription = null, tint = Color.White.copy(alpha = 0.7f), modifier = Modifier.size(22.dp))
                }
            }
            Column(
                Modifier.weight(1f).padding(horizontal = 10.dp).clickable { NowPlaying.openSource() }
            ) {
                Text(NowPlaying.title, fontSize = 14.sp, fontWeight = FontWeight.Bold, maxLines = 1)
                if (NowPlaying.artist.isNotBlank()) {
                    Text(NowPlaying.artist, fontSize = 12.sp, color = Color.White.copy(alpha = 0.7f), maxLines = 1)
                }
            }
            Row(
                Modifier
                    .clip(RoundedCornerShape(14.dp))
                    .clickable { showLyrics = true }
                    .padding(horizontal = 8.dp, vertical = 6.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(Ic.Notes, contentDescription = null, tint = accent.a, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(4.dp))
                Text("Текст", fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = accent.a)
            }
            Icon(
                Ic.SkipPrev, contentDescription = "Предыдущий",
                modifier = Modifier.clickable { NowPlaying.previous() }.padding(6.dp).size(24.dp)
            )
            Icon(
                if (NowPlaying.playing) Ic.Pause else Ic.Play,
                contentDescription = if (NowPlaying.playing) "Пауза" else "Играть",
                modifier = Modifier.clickable { NowPlaying.playPause() }.padding(4.dp).size(32.dp)
            )
            Icon(
                Ic.SkipNext, contentDescription = "Следующий",
                modifier = Modifier.clickable { NowPlaying.next() }.padding(6.dp).size(24.dp)
            )
        }
        val dur = NowPlaying.durationMs
        if (dur > 0) {
            val progress = (pos.toFloat() / dur).coerceIn(0f, 1f)
            Box(
                Modifier
                    .fillMaxWidth()
                    .padding(top = 6.dp)
                    .height(14.dp)
                    .pointerInput(dur) {
                        detectTapGestures { o -> NowPlaying.seekTo((o.x / size.width * dur).toLong()) }
                    },
                contentAlignment = Alignment.CenterStart
            ) {
                Box(Modifier.fillMaxWidth().height(3.dp).clip(RoundedCornerShape(2.dp)).background(Color.White.copy(alpha = 0.15f)))
                Box(Modifier.fillMaxWidth(progress).height(3.dp).clip(RoundedCornerShape(2.dp)).background(accent.a))
            }
        }
    }

    if (showLyrics) {
        LyricsDialog(
            artist = NowPlaying.artist,
            title = NowPlaying.title,
            album = NowPlaying.album,
            durationMs = NowPlaying.durationMs,
            onDismiss = { showLyrics = false }
        )
    }
}

// ───────────────────────── Текст песни ─────────────────────────

internal data class LyricsUi(
    val status: Int, // 0 загрузка, 1 найден, 2 не найден, 3 нет сети
    val text: String = "",
    val lines: List<Pair<Long, String>> = emptyList() // строки с таймкодами, если они есть
)

/** Тексты берутся из открытой базы LRCLIB (lrclib.net) по названию и исполнителю. */
internal object Lyrics {
    private fun enc(s: String) = URLEncoder.encode(s, "UTF-8").replace("+", "%20")

    private fun get(url: String): String? {
        val conn = URL(url).openConnection() as HttpURLConnection
        conn.connectTimeout = 8000
        conn.readTimeout = 8000
        conn.setRequestProperty("User-Agent", "ScheduleApp/1.0 (https://github.com/Pretty2356/schedule-app)")
        val code = conn.responseCode
        if (code == 404) return null
        if (code !in 200..299) throw IOException("HTTP $code")
        return conn.inputStream.bufferedReader().use { it.readText() }
    }

    private fun norm(s: String) = s.lowercase().filter { it.isLetterOrDigit() }

    private fun str(o: JSONObject, key: String) = if (o.isNull(key)) "" else o.optString(key)

    private val LRC_LINE = Regex("^((?:\\[\\d+:\\d+(?:[.:]\\d+)?\\])+)(.*)$")
    private val LRC_TAG = Regex("\\[(\\d+):(\\d+)(?:[.:](\\d+))?\\]")

    /** Разбирает формат LRC: «[01:23.45] строка» в пары (время в мс, текст). */
    internal fun parseLrc(s: String): List<Pair<Long, String>> {
        val out = ArrayList<Pair<Long, String>>()
        for (raw in s.lines()) {
            val m = LRC_LINE.find(raw.trim()) ?: continue
            val text = m.groupValues[2].trim().ifBlank { "♪" }
            for (t in LRC_TAG.findAll(m.groupValues[1])) {
                val min = t.groupValues[1].toLong()
                val sec = t.groupValues[2].toLong()
                val frac = t.groupValues[3]
                val fracMs = when (frac.length) {
                    0 -> 0L
                    1 -> frac.toLong() * 100
                    2 -> frac.toLong() * 10
                    else -> frac.take(3).toLong()
                }
                out.add((min * 60_000 + sec * 1000 + fracMs) to text)
            }
        }
        return out.sortedBy { it.first }
    }

    private fun parse(o: JSONObject): LyricsUi? {
        if (o.optBoolean("instrumental")) return LyricsUi(1, "Инструментальная композиция, текста нет.")
        val plain = str(o, "plainLyrics")
        val synced = str(o, "syncedLyrics")
        val lines = if (synced.isNotBlank()) parseLrc(synced) else emptyList()
        if (plain.isNotBlank()) return LyricsUi(1, plain.trim(), if (lines.size >= 3) lines else emptyList())
        if (lines.isNotEmpty()) {
            return LyricsUi(1, lines.joinToString("\n") { it.second }, if (lines.size >= 3) lines else emptyList())
        }
        return null
    }

    fun fetch(artist: String, title: String, album: String, durationMs: Long): LyricsUi {
        val cleanTitle = title.replace(Regex("\\s*[(\\[].*?[)\\]]"), "").trim().ifBlank { title }
        val firstArtist = artist.split(Regex(",|;|&|\\bfeat\\.?\\b|\\bft\\.?\\b", RegexOption.IGNORE_CASE)).first().trim()
        val attempts = listOf(artist to title, artist to cleanTitle, firstArtist to cleanTitle).distinct()
        return try {
            for ((a, t) in attempts) {
                var q = "track_name=${enc(t)}&artist_name=${enc(a)}"
                if (album.isNotBlank()) q += "&album_name=${enc(album)}"
                if (durationMs > 0) q += "&duration=${durationMs / 1000}"
                get("https://lrclib.net/api/get?$q")?.let { body ->
                    parse(JSONObject(body))?.let { return it }
                }
            }
            for ((a, t) in attempts) {
                val body = get("https://lrclib.net/api/search?track_name=${enc(t)}&artist_name=${enc(a)}") ?: continue
                val arr = JSONArray(body)
                val want = norm(t)
                for (i in 0 until arr.length()) {
                    val o = arr.getJSONObject(i)
                    val got = norm(str(o, "trackName"))
                    if (got.isBlank() || (got != want && !got.contains(want) && !want.contains(got))) continue
                    parse(o)?.let { return it }
                }
            }
            LyricsUi(2)
        } catch (e: IOException) {
            LyricsUi(3)
        } catch (e: Exception) {
            LyricsUi(2)
        }
    }
}

@Composable
internal fun LyricsDialog(artist: String, title: String, album: String, durationMs: Long, onDismiss: () -> Unit) {
    val ctx = LocalContext.current
    var ui by remember(artist, title) { mutableStateOf(LyricsUi(0)) }
    LaunchedEffect(artist, title) {
        ui = LyricsUi(0)
        ui = withContext(Dispatchers.IO) { Lyrics.fetch(artist, title, album, durationMs) }
    }
    val heading = if (artist.isNotBlank()) "$artist — $title" else title
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(heading, fontSize = 17.sp, maxLines = 2) },
        text = {
            when (ui.status) {
                0 -> Text("Ищу текст…")
                1 -> if (ui.lines.isNotEmpty()) {
                    SyncedLyrics(ui.lines)
                } else {
                    Column(Modifier.heightIn(max = 420.dp).verticalScroll(rememberScrollState())) {
                        Text(ui.text, fontSize = 15.sp, lineHeight = 22.sp)
                    }
                }
                3 -> Text("Нужно подключение к сети.")
                else -> Text("Текст этой песни не найден в базе.")
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Закрыть") } },
        dismissButton = {
            if (ui.status != 0) {
                TextButton(onClick = {
                    openUrl(ctx, "https://www.google.com/search?q=" + URLEncoder.encode("$artist $title текст песни", "UTF-8"))
                }) { Text("Искать в браузере") }
            }
        }
    )
}

/** Текст песни, который прокручивается и подсвечивает текущую строку по ходу трека. Нажатие на строку перематывает к ней. */
@Composable
private fun SyncedLyrics(lines: List<Pair<Long, String>>) {
    var pos by remember { mutableStateOf(NowPlaying.positionMs()) }
    LaunchedEffect(Unit) {
        while (true) {
            pos = NowPlaying.positionMs()
            delay(250)
        }
    }
    val idx = lines.indexOfLast { it.first <= pos + 200 }
    val state = rememberLazyListState()
    LaunchedEffect(idx) {
        if (idx >= 0) state.animateScrollToItem(maxOf(0, idx - 2))
    }
    val base = LocalContentColor.current
    LazyColumn(Modifier.fillMaxWidth().heightIn(max = 420.dp), state = state) {
        itemsIndexed(lines) { i, line ->
            val current = i == idx
            Text(
                line.second,
                fontSize = if (current) 19.sp else 16.sp,
                fontWeight = if (current) FontWeight.Bold else FontWeight.Normal,
                color = if (current) base else base.copy(alpha = 0.5f),
                modifier = Modifier
                    .fillMaxWidth()
                    .clickable { NowPlaying.seekTo(line.first) }
                    .padding(vertical = 6.dp)
            )
        }
    }
}

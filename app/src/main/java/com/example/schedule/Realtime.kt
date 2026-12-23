package com.example.schedule

import android.content.Context
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.CompletableDeferred
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.cancel
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.withTimeoutOrNull
import okhttp3.OkHttpClient
import okhttp3.Request
import okhttp3.Response
import okhttp3.WebSocket
import okhttp3.WebSocketListener
import org.json.JSONArray
import org.json.JSONObject
import java.net.URLEncoder
import java.util.concurrent.ConcurrentHashMap
import java.util.concurrent.TimeUnit
import java.util.concurrent.atomic.AtomicInteger

/** Одно изменение в таблице, пришедшее по Realtime. */
data class RtEvent(
    val table: String,
    val type: String,      // INSERT / UPDATE / DELETE
    val room: String?,
    val userId: String?,
    val id: Long?,
    val record: JSONObject?
)

/** Общее состояние чата: на экране ли приложение и какая комната открыта. */
object ChatState {
    var foreground by mutableStateOf(false)

    @Volatile
    var openRoom: String? = null
}

/**
 * Подключение к Supabase Realtime (WebSocket, протокол Phoenix).
 * Это ускоритель поверх обычного опроса: если подключиться не удалось (например, не выполнен
 * REALTIME_SETUP.sql), чат продолжает работать как раньше — просто с задержкой в пару секунд.
 */
object Realtime {
    private const val TOPIC = "realtime:schedule-chat"
    private val TABLES = listOf("messages", "message_reactions", "room_reads", "room_typing")

    private val _events = MutableSharedFlow<RtEvent>(extraBufferCapacity = 256)
    val events: SharedFlow<RtEvent> = _events

    private val _connected = MutableStateFlow(false)
    val connected: StateFlow<Boolean> = _connected

    private val client = OkHttpClient.Builder()
        .readTimeout(0, TimeUnit.MILLISECONDS)
        .pingInterval(20, TimeUnit.SECONDS)
        .build()

    private var scope: CoroutineScope? = null
    private var appCtx: Context? = null

    @Volatile private var socket: WebSocket? = null
    @Volatile private var gen = 0
    @Volatile private var lastRx = 0L
    @Volatile private var joinRef = ""
    @Volatile private var tokenInUse = ""
    private val refCounter = AtomicInteger(0)

    /** Запускает подключение (повторные вызовы ничего не делают). Можно звать из главного потока. */
    @Synchronized
    fun start(c: Context) {
        appCtx = c.applicationContext
        if (scope != null) return
        if (!Api.configured() || Session.user(c) == null) return
        val s = CoroutineScope(SupervisorJob() + Dispatchers.IO)
        scope = s
        s.launch { runLoop(s) }
    }

    @Synchronized
    fun stop() {
        scope?.cancel()
        scope = null
        gen++
        socket?.cancel()
        socket = null
        _connected.value = false
    }

    private suspend fun runLoop(s: CoroutineScope) {
        var backoff = 2_000L
        while (s.isActive) {
            val ctx = appCtx ?: return
            val startedAt = System.currentTimeMillis()
            try {
                val closed = CompletableDeferred<Unit>()
                if (connect(ctx, closed)) watch(ctx, closed)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                // тихо: останемся на обычном опросе и попробуем снова
            }
            _connected.value = false
            socket?.cancel()
            socket = null
            if (System.currentTimeMillis() - startedAt > 30_000L) backoff = 2_000L
            delay(backoff)
            backoff = (backoff * 2).coerceAtMost(30_000L)
        }
    }

    private fun connect(ctx: Context, closed: CompletableDeferred<Unit>): Boolean {
        val token = runCatching { Api.accessToken(ctx) }.getOrNull() ?: return false
        val base = Api.serverBase()
            .replaceFirst("https://", "wss://")
            .replaceFirst("http://", "ws://")
        val key = URLEncoder.encode(Settings.serverKey.trim(), "UTF-8")
        val req = Request.Builder()
            .url("$base/realtime/v1/websocket?apikey=$key&vsn=1.0.0")
            .build()
        val myGen = ++gen
        tokenInUse = token
        lastRx = System.currentTimeMillis()
        socket = client.newWebSocket(req, object : WebSocketListener() {
            override fun onOpen(webSocket: WebSocket, response: Response) {
                if (myGen != gen) return
                lastRx = System.currentTimeMillis()
                join(webSocket, token)
            }

            override fun onMessage(webSocket: WebSocket, text: String) {
                if (myGen != gen) return
                lastRx = System.currentTimeMillis()
                runCatching { handle(text, closed) }
            }

            override fun onClosing(webSocket: WebSocket, code: Int, reason: String) {
                webSocket.close(1000, null)
                closed.complete(Unit)
            }

            override fun onClosed(webSocket: WebSocket, code: Int, reason: String) {
                closed.complete(Unit)
            }

            override fun onFailure(webSocket: WebSocket, t: Throwable, response: Response?) {
                closed.complete(Unit)
            }
        })
        return true
    }

    /** Следит за соединением: heartbeat, обновление токена, обнаружение «зависшего» сокета. */
    private suspend fun watch(ctx: Context, closed: CompletableDeferred<Unit>) {
        while (true) {
            if (withTimeoutOrNull(25_000L) { closed.await() } != null) return
            if (System.currentTimeMillis() - lastRx > 70_000L) return
            val ws = socket ?: return
            send(ws, "phoenix", "heartbeat", JSONObject())
            val t = runCatching { Api.accessToken(ctx) }.getOrNull()
            if (t != null && t != tokenInUse) {
                tokenInUse = t
                send(ws, TOPIC, "access_token", JSONObject().put("access_token", t))
            }
        }
    }

    private fun join(ws: WebSocket, token: String) {
        val changes = JSONArray()
        TABLES.forEach {
            changes.put(JSONObject().put("event", "*").put("schema", "public").put("table", it))
        }
        val config = JSONObject()
            .put("broadcast", JSONObject().put("ack", false).put("self", false))
            .put("presence", JSONObject().put("key", ""))
            .put("postgres_changes", changes)
        val payload = JSONObject().put("config", config).put("access_token", token)
        joinRef = send(ws, TOPIC, "phx_join", payload)
    }

    private fun send(ws: WebSocket, topic: String, event: String, payload: JSONObject): String {
        val ref = refCounter.incrementAndGet().toString()
        val msg = JSONObject()
            .put("topic", topic)
            .put("event", event)
            .put("payload", payload)
            .put("ref", ref)
        ws.send(msg.toString())
        return ref
    }

    private fun JSONObject.str(key: String): String? =
        if (has(key) && !isNull(key)) optString(key).ifBlank { null } else null

    private fun handle(text: String, closed: CompletableDeferred<Unit>) {
        val j = JSONObject(text)
        val payload = j.optJSONObject("payload") ?: JSONObject()
        when (j.optString("event")) {
            "phx_reply" -> if (j.optString("ref") == joinRef) {
                val ok = payload.optString("status") == "ok"
                _connected.value = ok
                if (!ok) closed.complete(Unit)
            }
            "system" -> if (payload.optString("status") == "error") {
                // например, таблицы не добавлены в публикацию supabase_realtime
                _connected.value = false
                closed.complete(Unit)
            }
            "phx_error", "phx_close" -> if (j.optString("topic") == TOPIC) {
                closed.complete(Unit)
            }
            "postgres_changes" -> {
                val data = payload.optJSONObject("data") ?: return
                val rec = data.optJSONObject("record")?.takeIf { it.length() > 0 }
                    ?: data.optJSONObject("old_record")
                val ev = RtEvent(
                    table = data.optString("table"),
                    type = data.optString("type"),
                    room = rec?.str("room"),
                    userId = rec?.str("user_id"),
                    id = if (rec != null && rec.has("id") && !rec.isNull("id")) rec.optLong("id") else null,
                    record = rec
                )
                _events.tryEmit(ev)
                if (ev.table == "messages" && ev.type == "INSERT") {
                    appCtx?.let { ChatNotifier.onInsert(it, ev) }
                }
            }
        }
    }
}

/** Мгновенные уведомления о новых сообщениях, пока приложение запущено. */
object ChatNotifier {
    private val pending = ConcurrentHashMap<String, Int>()

    fun onInsert(c: Context, ev: RtEvent) {
        val rec = ev.record ?: return
        Settings.init(c)
        if (!Settings.chatNotify) return
        val me = Session.user(c) ?: return
        val room = ev.room ?: return
        if (ev.userId == null || ev.userId == me.id) return
        // Realtime присылает сообщения всех комнат — берём только те, что есть у этого пользователя
        // (личные чаты приходят только участникам: это гарантирует база)
        val isDm = room.startsWith("dm:")
        if (!isDm && room !in Rooms.list(c)) return
        if (isDm) Dm.remember(c, room, rec.optString("name"))
        // комната открыта прямо сейчас — уведомление не нужно
        if (ChatState.foreground && ChatState.openRoom == room) return

        val type = rec.optString("media_type")
        val body = rec.optString("body").ifBlank {
            when {
                type.startsWith("image/") -> "📷 Фото"
                type.startsWith("video/") -> "🎥 Видео"
                else -> "Сообщение"
            }
        }
        // чтобы фоновая проверка (ChatWorker) не показала это же сообщение второй раз
        val id = ev.id ?: 0L
        if (id > Rooms.seen(c, room)) Rooms.setSeen(c, room, id)

        val n = (pending[room] ?: 0) + 1
        pending[room] = n
        val prefix = if (n > 1) "$n новых · " else ""
        Notify.post(
            c, Notify.chatId(room), Notify.CH_CHAT,
            Rooms.title(room), "$prefix${rec.optString("name")}: $body"
        )
    }

    /** Комнату открыли — убираем её уведомление и счётчик. */
    fun clear(c: Context, room: String) {
        pending.remove(room)
        Notify.cancelChat(c, room)
    }
}

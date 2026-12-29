package com.example.schedule

import android.net.Uri
import android.widget.Toast
import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.Image
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.TextButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusRequester
import androidx.compose.material3.Icon
import androidx.compose.ui.draw.blur
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.foundation.gestures.detectHorizontalDragGestures
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.IntOffset
import kotlin.math.roundToInt
import android.os.Build
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.net.URL
import java.time.LocalDate
import java.time.OffsetDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

internal fun openUrl(c: Context, url: String) {
    runCatching {
        c.startActivity(Intent(Intent.ACTION_VIEW, Uri.parse(url)).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK))
    }
}

@Composable
internal fun fieldColors() = OutlinedTextFieldDefaults.colors(
    focusedTextColor = Color.White,
    unfocusedTextColor = Color.White,
    focusedBorderColor = Color(0xCCFFFFFF),
    unfocusedBorderColor = Color(0x55FFFFFF),
    focusedLabelColor = Color(0xCCFFFFFF),
    unfocusedLabelColor = Color(0x99FFFFFF),
    focusedPlaceholderColor = Color(0x88FFFFFF),
    unfocusedPlaceholderColor = Color(0x88FFFFFF),
    cursorColor = Color.White
)

@Composable
internal fun ChatsTab(
    user: User?,
    room: String?,
    onRoom: (String?) -> Unit,
    goProfile: () -> Unit,
    goServer: () -> Unit,
    unread: Map<String, Int> = emptyMap()
) {
    val ctx = LocalContext.current
    BackHandler(enabled = room != null) { onRoom(null) }
    var rooms by remember(Dm.version) { mutableStateOf(Rooms.list(ctx)) }
    var newRoom by remember { mutableStateOf("") }
    var dmPicker by remember { mutableStateOf(false) }
    if (room != null && user != null && Api.configured()) {
        key(room) { ChatScreen(room, user, { onRoom(it) }) { onRoom(null) } }
    } else {
        Page("Чаты") {
            if (!Api.configured()) {
                GlassCard(Modifier.fillMaxWidth()) {
                    Text("Сервер чатов не подключён", fontSize = 18.sp, fontWeight = FontWeight.Bold)
                    Text(
                        "Чаты и аккаунты работают через ваш бесплатный сервер Supabase. Настройка занимает несколько минут.",
                        Modifier.padding(top = 6.dp, bottom = 12.dp),
                        fontSize = 14.sp, color = Color.White.copy(alpha = 0.75f)
                    )
                    GlassButton("Настроить сервер", accent = true, onClick = goServer)
                }
            } else if (user == null) {
                GlassCard(Modifier.fillMaxWidth()) {
                    Text("Войдите в аккаунт", fontSize = 18.sp, fontWeight = FontWeight.Bold)
                    Text(
                        "Чтобы писать в чатах, нужна регистрация во вкладке «Профиль».",
                        Modifier.padding(top = 6.dp, bottom = 12.dp),
                        fontSize = 14.sp, color = Color.White.copy(alpha = 0.75f)
                    )
                    GlassButton("Открыть профиль", accent = true, onClick = goProfile)
                }
            } else {
                rooms.forEach { r ->
                    val n = unread[r] ?: 0
                    GlassCard(Modifier.fillMaxWidth().clickable { onRoom(r) }) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                Rooms.title(r), fontSize = 17.sp,
                                fontWeight = if (n > 0) FontWeight.Bold else FontWeight.SemiBold,
                                modifier = Modifier.weight(1f)
                            )
                            if (n > 0) {
                                CountBadge(n)
                                Spacer(Modifier.width(8.dp))
                            }
                            if (r.startsWith("room:")) {
                                Text(
                                    "✕", fontSize = 16.sp,
                                    modifier = Modifier.clickable {
                                        Rooms.remove(ctx, r)
                                        rooms = Rooms.list(ctx)
                                    }.padding(8.dp)
                                )
                            } else Text("›", fontSize = 22.sp)
                        }
                    }
                }
                GlassCard(Modifier.fillMaxWidth()) {
                    Text("Личные сообщения", fontSize = 17.sp, fontWeight = FontWeight.Bold)
                    Text(
                        "Напишите человеку напрямую. Такую переписку видите только вы двое.",
                        Modifier.padding(top = 4.dp, bottom = 10.dp),
                        fontSize = 13.sp, color = Color.White.copy(alpha = 0.7f)
                    )
                    GlassButton("✉️ Новый личный чат") { dmPicker = true }
                }
                if (dmPicker) {
                    DmPickerDialog(
                        meId = user.id,
                        onPick = { p ->
                            dmPicker = false
                            onRoom(Dm.open(ctx, user.id, p.userId, p.name))
                        },
                        onDismiss = { dmPicker = false }
                    )
                }
                GlassCard(Modifier.fillMaxWidth()) {
                    Text("Своя комната", fontSize = 17.sp, fontWeight = FontWeight.Bold)
                    Text(
                        "Введите название. Все, кто введёт то же название, окажутся в одном чате.",
                        Modifier.padding(top = 4.dp, bottom = 10.dp),
                        fontSize = 13.sp, color = Color.White.copy(alpha = 0.7f)
                    )
                    OutlinedTextField(
                        value = newRoom,
                        onValueChange = { newRoom = it },
                        label = { Text("Название комнаты") },
                        singleLine = true,
                        shape = RoundedCornerShape(16.dp),
                        colors = fieldColors(),
                        modifier = Modifier.fillMaxWidth()
                    )
                    Box(Modifier.padding(top = 10.dp)) {
                        GlassButton("Добавить") {
                            Rooms.add(ctx, newRoom)
                            rooms = Rooms.list(ctx)
                            newRoom = ""
                        }
                    }
                }
            }
        }
    }
}

private fun timeOf(iso: String): String = runCatching {
    OffsetDateTime.parse(iso).atZoneSameInstant(ZoneId.systemDefault()).format(timeFmt)
}.getOrDefault("")

private fun msgDate(iso: String): LocalDate? = runCatching {
    OffsetDateTime.parse(iso).atZoneSameInstant(ZoneId.systemDefault()).toLocalDate()
}.getOrNull()

/** «Сегодня», «Вчера», «15 декабря» (с годом, если не текущий). */
private fun dateLabel(d: LocalDate): String {
    val today = LocalDate.now()
    return when {
        d == today -> "Сегодня"
        d == today.minusDays(1) -> "Вчера"
        d.year == today.year -> d.format(DateTimeFormatter.ofPattern("d MMMM", Locale("ru")))
        else -> d.format(DateTimeFormatter.ofPattern("d MMMM yyyy", Locale("ru")))
    }
}

@Composable
private fun ActionRow(label: String, onClick: () -> Unit) {
    Text(
        label,
        fontSize = 16.sp,
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 6.dp, vertical = 10.dp)
    )
}

@Composable
private fun MenuItem(icon: ImageVector, label: String, danger: Boolean = false, onClick: () -> Unit) {
    val col = if (danger) Color(0xFFFF5A5F) else Color.White
    Row(
        Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .padding(horizontal = 20.dp, vertical = 13.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(label, fontSize = 17.sp, color = col, modifier = Modifier.weight(1f))
        Icon(icon, contentDescription = null, tint = col.copy(alpha = 0.9f), modifier = Modifier.size(22.dp))
    }
}

/** Перевод через публичный Google Translate: кириллица -> английский, остальное -> русский. */
private suspend fun translateText(text: String): String? = withContext(Dispatchers.IO) {
    runCatching {
        val cyr = text.count { it in 'а'..'я' || it in 'А'..'Я' || it == 'ё' || it == 'Ё' }
        val letters = text.count { it.isLetter() }.coerceAtLeast(1)
        val target = if (cyr * 2 >= letters) "en" else "ru"
        val q = java.net.URLEncoder.encode(text, "UTF-8")
        val conn = URL("https://translate.googleapis.com/translate_a/single?client=gtx&sl=auto&tl=$target&dt=t&q=$q")
            .openConnection() as java.net.HttpURLConnection
        conn.connectTimeout = 8000
        conn.readTimeout = 8000
        val raw = conn.inputStream.bufferedReader().use { it.readText() }
        val arr = org.json.JSONArray(raw).getJSONArray(0)
        buildString { for (i in 0 until arr.length()) append(arr.getJSONArray(i).getString(0)) }
    }.getOrNull()
}

@Composable
private fun DateChip(label: String) {
    Box(Modifier.fillMaxWidth(), contentAlignment = Alignment.Center) {
        Text(
            label,
            fontSize = 12.sp,
            fontWeight = FontWeight.SemiBold,
            color = Color.White.copy(alpha = 0.9f),
            modifier = Modifier
                .clip(RoundedCornerShape(50))
                .background(Color.Black.copy(alpha = 0.28f))
                .padding(horizontal = 12.dp, vertical = 4.dp)
        )
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun Bubble(
    m: Msg,
    mine: Boolean,
    reactions: List<Reaction>,
    myUserId: String,
    othersMaxReadId: Long,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
    onReply: () -> Unit,
    onToggleReaction: (String) -> Unit,
    onAvatar: () -> Unit,
    poll: PollData? = null,
    onVote: (Int) -> Unit = {},
    swipeEnabled: Boolean = true,
    onReactionInfo: (String) -> Unit = {},
    onReplyClick: (Long) -> Unit = {},
    selecting: Boolean = false
) {
    val ctx = LocalContext.current
    val accent = Settings.accentPair()
    val bub = Settings.chatBubblePair()
    val shape = RoundedCornerShape(
        topStart = 20.dp, topEnd = 20.dp,
        bottomEnd = if (mine) 6.dp else 20.dp,
        bottomStart = if (mine) 20.dp else 6.dp
    )
    var dragX by remember { mutableStateOf(0f) }
    val maxDrag = with(LocalDensity.current) { 80.dp.toPx() }
    Box(
        Modifier
            .fillMaxWidth()
            .pointerInput(swipeEnabled) {
                if (swipeEnabled) detectHorizontalDragGestures(
                    onDragEnd = {
                        if (dragX >= maxDrag * 0.85f) onReply()
                        dragX = 0f
                    },
                    onDragCancel = { dragX = 0f },
                    onHorizontalDrag = { change, amount ->
                        change.consume()
                        dragX = (dragX + amount).coerceIn(0f, maxDrag)
                    }
                )
            }
    ) {
    if (dragX > 6f) Icon(
        Ic.Reply, contentDescription = null,
        tint = Color.White.copy(alpha = (dragX / maxDrag).coerceIn(0f, 1f)),
        modifier = Modifier.align(Alignment.CenterStart).padding(start = 14.dp).size(22.dp)
    )
    Column(
        Modifier.fillMaxWidth().offset { IntOffset(dragX.roundToInt(), 0) },
        horizontalAlignment = if (mine) Alignment.End else Alignment.Start
    ) {
        Row(
            Modifier.fillMaxWidth(),
            horizontalArrangement = if (mine) Arrangement.End else Arrangement.Start
        ) {
            if (!mine) {
                UserAvatar(m.userId, m.name, 34, Modifier.clickable(onClick = onAvatar))
                Spacer(Modifier.width(6.dp))
            }
            Column(
                Modifier
                    .widthIn(max = 290.dp)
                    .clip(shape)
                    .background(
                        if (mine) Brush.linearGradient(listOf(bub.a.copy(alpha = 0.85f), bub.b.copy(alpha = 0.65f)))
                        else Brush.linearGradient(listOf(Color.White.copy(alpha = 0.18f), Color.White.copy(alpha = 0.08f)))
                    )
                    .border(1.dp, Color.White.copy(alpha = 0.25f), shape)
                    .combinedClickable(
                        onClick = onClick,
                        onLongClick = onLongClick
                    )
                    .padding(horizontal = 12.dp, vertical = 8.dp)
            ) {
                if (!mine) Text(m.name, fontSize = 12.sp, fontWeight = FontWeight.Bold, color = accent.a)
                if (m.replyToId != null && m.replyToBody.isNotBlank()) {
                    Column(
                        Modifier
                            .fillMaxWidth()
                            .padding(bottom = 4.dp)
                            .clip(RoundedCornerShape(10.dp))
                            .background(Color.Black.copy(alpha = 0.22f))
                            .border(1.dp, Color.White.copy(alpha = 0.3f), RoundedCornerShape(10.dp))
                            .combinedClickable(
                                onClick = { m.replyToId?.let(onReplyClick) },
                                onLongClick = onLongClick
                            )
                            .padding(horizontal = 8.dp, vertical = 4.dp)
                    ) {
                        Text(
                            "↩ ${if (mine) "Вы" else m.name}",
                            fontSize = 11.sp,
                            fontWeight = FontWeight.Bold,
                            color = accent.a
                        )
                        Text(
                            m.replyToBody,
                            fontSize = 12.sp,
                            color = Color.White.copy(alpha = 0.8f),
                            maxLines = 2
                        )
                    }
                }
                if (m.pollId > 0L) PollBubble(m, poll, onVote)
                else if (m.mediaType == "lesson") LessonCardBubble(m.body)
                else if (m.body.isNotBlank() && !m.mediaType.startsWith("audio/")) {
                    LinkText(m.body, 15.sp, onClick = onClick, onLongClick = onLongClick)
                    urlsIn(m.body).firstOrNull()?.let { u ->
                        LinkPreviewCard(
                            u,
                            onClick = { if (selecting) onClick() else openUrl(ctx, u) },
                            onLongClick = onLongClick
                        )
                    }
                }
                if (m.mediaUrl.isBlank() && m.mediaPath.isNotBlank() && m.mediaType.isNotBlank()) {
                    Text("📎 Вложение откроется при подключении к сети", fontSize = 12.sp, color = Color.White.copy(alpha = 0.7f))
                }
                if (m.mediaUrl.isNotBlank()) {
                    if (m.mediaType.startsWith("image/")) {
                        RemoteChatImage(m.mediaUrl)
                    } else if (m.mediaType.startsWith("audio/")) {
                        VoiceBubble(m)
                    } else {
                        Text(
                            "▶ Видео · открыть",
                            Modifier.padding(vertical = 8.dp),
                            fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = Color.White
                        )
                    }
                }
                Text(
                    (if (m.id < 0) "🕓 в очереди · " else "") + (if (m.editedAt.isNotBlank()) "изменено · " else "") + timeOf(m.createdAt), fontSize = 10.sp,
                    color = Color.White.copy(alpha = 0.6f),
                    modifier = Modifier.align(Alignment.End)
                )
                if (mine) {
                    val read = othersMaxReadId >= m.id
                    Text(
                        if (read) "✓✓ прочитано" else "✓ отправлено",
                        fontSize = 10.sp,
                        fontWeight = if (read) FontWeight.Bold else FontWeight.Normal,
                        color = if (read) Color.White else Color.White.copy(alpha = 0.6f),
                        modifier = Modifier.align(Alignment.End)
                    )
                }
            }
        }
        if (reactions.isNotEmpty()) {
            Row(
                Modifier.padding(top = 2.dp, start = if (mine) 4.dp else 44.dp, end = 4.dp),
                horizontalArrangement = Arrangement.spacedBy(4.dp)
            ) {
                reactions.groupBy { it.emoji }.forEach { (emoji, list) ->
                    val mineReaction = list.any { it.userId == myUserId }
                    Text(
                        "$emoji ${list.size}",
                        fontSize = 13.sp,
                        modifier = Modifier
                            .clip(RoundedCornerShape(12.dp))
                            .background(
                                if (mineReaction) accent.a.copy(alpha = 0.35f)
                                else Color.White.copy(alpha = 0.15f)
                            )
                            .border(
                                1.dp,
                                if (mineReaction) accent.a.copy(alpha = 0.7f) else Color.White.copy(alpha = 0.25f),
                                RoundedCornerShape(12.dp)
                            )
                            .combinedClickable(onClick = { onToggleReaction(emoji) }, onLongClick = { onReactionInfo(emoji) })
                            .padding(horizontal = 8.dp, vertical = 2.dp)
                    )
                }
            }
        }
    }
    }
}

@Composable
private fun ChatScreen(room: String, me: User, onOpenRoom: (String) -> Unit, onBack: () -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var msgs by remember(room) { mutableStateOf(listOf<Msg>()) }
    var text by remember { mutableStateOf("") }
    var err by remember { mutableStateOf("") }
    var uploading by remember { mutableStateOf(false) }
    var selectedMessage by remember { mutableStateOf<Msg?>(null) }
    var cardFor by remember { mutableStateOf<Msg?>(null) }
    var viewerMsg by remember { mutableStateOf<Msg?>(null) }
    var forwardMsg by remember { mutableStateOf<Msg?>(null) }
    var pins by remember(room) { mutableStateOf<List<Pin>>(emptyList()) }
    var pinIdx by remember(room) { mutableStateOf(0) }
    var pinOpen by remember { mutableStateOf(false) }
    var polls by remember(room) { mutableStateOf<Map<Long, PollData>>(emptyMap()) }
    var attachMenu by remember { mutableStateOf(false) }
    var lessonPicker by remember { mutableStateOf(false) }
    var pollDialog by remember { mutableStateOf(false) }
    var replyingMessage by remember { mutableStateOf<Msg?>(null) }
    var editingMessage by remember { mutableStateOf<Msg?>(null) }
    var editText by remember { mutableStateOf("") }
    var confirmDelete by remember { mutableStateOf<Msg?>(null) }
    var translation by remember { mutableStateOf<Pair<String, String?>?>(null) }
    var translating by remember { mutableStateOf(false) }
    var reactions by remember { mutableStateOf(mapOf<Long, List<Reaction>>()) }
    var hidden by remember(room) { mutableStateOf(setOf<Long>()) }
    var selecting by remember(room) { mutableStateOf(false) }
    var selectedIds by remember(room) { mutableStateOf(setOf<Long>()) }
    var pendingDelete by remember { mutableStateOf<Set<Long>?>(null) }
    var searching by remember(room) { mutableStateOf(false) }
    var query by remember(room) { mutableStateOf("") }
    var results by remember(room) { mutableStateOf(listOf<Msg>()) }
    var searchBusy by remember(room) { mutableStateOf(false) }
    var historyMode by remember(room) { mutableStateOf(false) }
    var highlightId by remember(room) { mutableStateOf(0L) }
    var reactionInfo by remember { mutableStateOf<Pair<Long, String>?>(null) }
    val initialSeen = remember(room) { Rooms.seen(ctx, room) }
    var bottomSeenId by remember(room) { mutableStateOf(initialSeen) }
    var firstScrollDone by remember(room) { mutableStateOf(false) }
    val searchFocus = remember { FocusRequester() }
    var outbox by remember(room) { mutableStateOf(Outbox.list(ctx, room)) }
    var pendingCancel by remember { mutableStateOf<OutMsg?>(null) }
    var forwardList by remember { mutableStateOf<List<Msg>?>(null) }
    val visibleMsgs = msgs.filter { it.id !in hidden }

    fun toggleSel(id: Long) {
        selectedIds = if (id in selectedIds) selectedIds - id else selectedIds + id
        if (selectedIds.isEmpty()) selecting = false
    }
    BackHandler(enabled = selecting) {
        selecting = false
        selectedIds = emptySet()
    }
    BackHandler(enabled = searching) {
        searching = false
        query = ""
        results = emptyList()
    }
    var reads by remember { mutableStateOf(listOf<RoomRead>()) }
    var working by remember { mutableStateOf(false) }
    var typers by remember(room) { mutableStateOf(listOf<Typer>()) }
    var lastTypingPing by remember(room) { mutableStateOf(0L) }
    val listState = rememberLazyListState()
    val nearBottom by remember { derivedStateOf { listState.firstVisibleItemIndex == 0 } }
    val firstUnreadId: Long? =
        if (initialSeen > 0L) visibleMsgs.firstOrNull { it.id > initialSeen && it.userId != me.id }?.id else null
    val newCount = visibleMsgs.count { it.id > bottomSeenId && it.userId != me.id }

    var lastMarked by remember(room) { mutableStateOf(0L) }

    suspend fun refreshReactions() {
        val ids = msgs.map { it.id }
        if (ids.isEmpty()) return
        val idsKey = ids.joinToString(",")
        withContext(Dispatchers.IO) { Api.Reactions.fetch(ctx, ids) }.onSuccess { list2 ->
            if (idsKey == msgs.joinToString(",") { it.id.toString() }) reactions = list2.groupBy { it.messageId }
        }.onFailure { }
    }

    suspend fun refreshHidden() {
        val ids = msgs.map { it.id }
        if (ids.isEmpty()) return
        withContext(Dispatchers.IO) { Api.Hidden.fetch(ctx, ids) }.onSuccess { hidden = hidden + it }
    }

    suspend fun refreshReads() {
        withContext(Dispatchers.IO) { Api.Reads.fetch(ctx, room) }.onSuccess { list2 ->
            reads = list2
        }.onFailure { }
    }

    suspend fun refreshPolls() {
        val ids = msgs.filter { it.pollId > 0L }.map { it.pollId }
        if (ids.isEmpty()) return
        withContext(Dispatchers.IO) { Api.Polls.fetch(ctx, ids) }.onSuccess { polls = it }
    }

    fun vote(pollId: Long, option: Int) {
        scope.launch {
            withContext(Dispatchers.IO) { Api.Polls.vote(ctx, pollId, option) }
                .onFailure { err = it.message ?: "Не удалось проголосовать" }
            refreshPolls()
        }
    }

    /** Отмечаем «прочитано» только когда приложение на экране, иначе статус был бы ложным. */
    suspend fun markRead() {
        if (!ChatState.foreground) return
        val top = msgs.maxOfOrNull { it.id } ?: 0L
        if (top <= lastMarked) return
        val prev = lastMarked
        lastMarked = top
        withContext(Dispatchers.IO) { Api.Reads.mark(ctx, room, top) }.onFailure { lastMarked = prev }
    }

    suspend fun flushOutbox() {
        if (Outbox.list(ctx, room).isEmpty()) {
            if (outbox.isNotEmpty()) outbox = emptyList()
            return
        }
        val res = withContext(Dispatchers.IO) { Outbox.flush(ctx, room) }
        outbox = Outbox.list(ctx, room)
        if (res.second != null) err = res.second ?: ""
    }

    suspend fun pull(full: Boolean = false) {
        if (historyMode) return
        flushOutbox()
        val last = if (full) 0L else (msgs.maxOfOrNull { it.id } ?: 0L)
        val r = withContext(Dispatchers.IO) { Api.fetchMessages(ctx, room, last) }
        r.onSuccess { list ->
            err = ""
            if (full) {
                msgs = list
                if (list.isNotEmpty()) Rooms.setSeen(ctx, room, list.maxOf { it.id })
            } else if (list.isNotEmpty()) {
                msgs = (msgs + list).distinctBy { it.id }.sortedBy { it.id }
                Rooms.setSeen(ctx, room, msgs.maxOf { it.id })
                typers = typers.filter { t -> list.none { it.userId == t.userId } }
            }
            refreshReactions()
            refreshHidden()
            refreshReads()
            refreshPolls()
            markRead()
            val snapshot = msgs.filter { it.id !in hidden }.takeLast(100)
            withContext(Dispatchers.IO) { MsgCache.save(ctx, room, snapshot) }
        }.onFailure {
            err = if (it is java.io.IOException && msgs.isNotEmpty()) "Нет сети · показаны сохранённые сообщения"
            else it.message ?: "Ошибка сети"
        }
    }

    suspend fun refreshTyping() {
        withContext(Dispatchers.IO) { Api.Typing.fetch(ctx, room) }.onSuccess { list ->
            val others = list.filter { it.userId != me.id }
            val someoneStopped = typers.any { old -> others.none { it.userId == old.userId } }
            typers = others
            // человек перестал печатать — скорее всего, его сообщение уже отправлено: подтянем сразу
            if (someoneStopped) pull(false)
        }
    }

    suspend fun refreshPin() {
        withContext(Dispatchers.IO) { Api.Pins.fetch(ctx, room) }.onSuccess { pins = it; if (pinIdx >= it.size) pinIdx = 0 }
    }

    fun jumpToId(targetId: Long, missingText: String = "Не удалось открыть сообщение") {
        searching = false
        query = ""
        results = emptyList()
        scope.launch {
            val shown = msgs.filter { it.id !in hidden }.asReversed()
            val idx = shown.indexOfFirst { it.id == targetId }
            if (idx >= 0) {
                listState.animateScrollToItem(maxOf(0, idx - 2))
            } else {
                val list = withContext(Dispatchers.IO) { Api.fetchMessages(ctx, room, maxOf(1L, targetId - 20)) }.getOrNull()
                if (list == null || list.none { it.id == targetId }) {
                    err = missingText
                    return@launch
                }
                historyMode = true
                msgs = list
                refreshHidden()
                refreshReactions()
                refreshPolls()
                delay(80)
                val shown2 = msgs.filter { it.id !in hidden }.asReversed()
                listState.scrollToItem(maxOf(0, shown2.indexOfFirst { it.id == targetId } - 2))
            }
            highlightId = targetId
        }
    }

    fun jumpTo(target: Msg) = jumpToId(target.id)

    fun copySelected() {
        val chosen = msgs.filter {
            it.id in selectedIds && it.mediaUrl.isBlank() && it.mediaPath.isBlank() &&
                it.pollId == 0L && it.mediaType != "lesson" && it.body.isNotBlank()
        }
        if (chosen.isEmpty()) {
            Toast.makeText(ctx, "В выбранном нет текста для копирования", Toast.LENGTH_SHORT).show()
            return
        }
        val joined = if (chosen.size == 1) chosen[0].body else chosen.joinToString("\n") { it.name + ": " + it.body }
        val cm = ctx.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
        cm.setPrimaryClip(ClipData.newPlainText("messages", joined))
        Toast.makeText(ctx, "Скопировано: ${chosen.size}", Toast.LENGTH_SHORT).show()
        selecting = false
        selectedIds = emptySet()
    }

    fun exitHistory() {
        historyMode = false
        scope.launch {
            pull(true)
            listState.scrollToItem(0)
        }
    }

    fun nameOf(userId: String): String =
        if (userId == me.id) "Вы"
        else ProfileStore.profiles[userId]?.name?.takeIf { it.isNotBlank() }
            ?: msgs.lastOrNull { it.userId == userId }?.name?.takeIf { it.isNotBlank() }
            ?: "Участник"

    fun previewOf(m: Msg): String = when {
        m.mediaType.startsWith("audio/") -> "🎤 Голосовое сообщение"
        m.mediaType.startsWith("image/") -> "📷 Фото"
        m.mediaType.startsWith("video/") -> "🎥 Видео"
        else -> m.body
    }.replace("\n", " ").take(200)

    fun togglePin(m: Msg) {
        val unpinIt = pins.any { it.messageId == m.id }
        scope.launch {
            val r = withContext(Dispatchers.IO) {
                if (unpinIt) Api.Pins.unpin(ctx, room, m.id)
                else Api.Pins.pin(ctx, room, m.id, m.name, previewOf(m))
            }
            r.onFailure { err = it.message ?: "Не удалось закрепить сообщение" }
            refreshPin()
        }
    }

    fun toggleReaction(m: Msg, emoji: String) {
        scope.launch {
            val r = withContext(Dispatchers.IO) { Api.Reactions.toggle(ctx, m.id, emoji) }
            r.onFailure { err = it.message ?: "Не удалось поставить реакцию" }
            r.onSuccess { pull(false) }
        }
    }

    val mediaPicker = rememberLauncherForActivityResult(
        ActivityResultContracts.PickVisualMedia()
    ) { uri ->
        if (uri != null && !uploading) {
            scope.launch {
                uploading = true
                err = "Загружаю вложение…"
                val uploaded = withContext(Dispatchers.IO) { Api.uploadChatMedia(ctx, room, uri) }
                uploaded.onSuccess { (path, type) ->
                    val body = if (type.startsWith("image/")) "Фото" else "Видео"
                    val sent = withContext(Dispatchers.IO) { Api.sendMessage(ctx, room, me.name, body, path, type) }
                    sent.onFailure { err = it.message ?: "Не удалось отправить вложение" }
                    sent.onSuccess {
    replyingMessage = null
}
                    if (sent.isSuccess) err = ""
                    pull(true)
                }.onFailure { err = it.message ?: "Не удалось загрузить файл" }
                uploading = false
            }
        }
    }

    fun stopTyping() {
        if (lastTypingPing == 0L) return
        lastTypingPing = 0L
        scope.launch { withContext(Dispatchers.IO) { Api.Typing.stop(ctx, room) } }
    }

    fun send(body: String) {
        stopTyping()
        val replyId = replyingMessage?.id
        val replyBody = replyingMessage?.body ?: ""
        scope.launch {
            // если в очереди уже есть неотправленные сообщения, новое встаёт за ними, чтобы порядок не нарушился
            if (outbox.isNotEmpty()) {
                Outbox.add(ctx, room, body, replyId, replyBody)
                outbox = Outbox.list(ctx, room)
                replyingMessage = null
                flushOutbox()
                return@launch
            }
            val r = withContext(Dispatchers.IO) {
                Api.sendMessage(ctx, room, me.name, body, replyToId = replyId, replyToBody = replyBody)
            }
            r.onFailure {
                if (it is java.io.IOException) {
                    Outbox.add(ctx, room, body, replyId, replyBody)
                    outbox = Outbox.list(ctx, room)
                    replyingMessage = null
                    err = "Нет сети · сообщение отправится само"
                } else {
                    err = it.message ?: "Не отправлено"
                    if (text.isBlank()) text = body
                }
            }
            r.onSuccess { replyingMessage = null }
            historyMode = false
            pull(true)
        }
    }

    // --- голосовые сообщения
    val recorder = remember { VoiceRecorder(ctx) }
    var recording by remember { mutableStateOf(false) }
    var recSeconds by remember { mutableStateOf(0) }

    fun finishRecording(sendIt: Boolean) {
        if (!recording) return
        recording = false
        if (!sendIt) {
            recorder.cancel()
            return
        }
        val res = recorder.stop()
        if (res == null) {
            err = "Слишком короткое сообщение"
            return
        }
        val (file, dur) = res
        scope.launch {
            uploading = true
            err = "Отправляю голосовое…"
            val up = withContext(Dispatchers.IO) { Api.uploadVoice(ctx, room, file) }
            up.onSuccess { (path, type) ->
                val sent = withContext(Dispatchers.IO) {
                    Api.sendMessage(
                        ctx, room, me.name, "🎤 Голосовое сообщение", path, type,
                        replyToId = replyingMessage?.id,
                        replyToBody = replyingMessage?.body ?: "",
                        durationMs = dur
                    )
                }
                sent.onFailure { err = it.message ?: "Не удалось отправить голосовое" }
                sent.onSuccess {
                    replyingMessage = null
                    err = ""
                }
                pull(true)
            }.onFailure { err = it.message ?: "Не удалось загрузить голосовое" }
            file.delete()
            uploading = false
        }
    }

    fun startRecording() {
        if (recording || uploading) return
        stopTyping()
        if (recorder.start()) {
            VoicePlayer.release()
            recSeconds = 0
            recording = true
        } else {
            err = "Не удалось начать запись"
        }
    }

    val micPermission = rememberLauncherForActivityResult(
        ActivityResultContracts.RequestPermission()
    ) { ok ->
        if (ok) startRecording() else err = "Нет доступа к микрофону. Разрешите его в настройках приложения"
    }

    LaunchedEffect(recording) {
        while (recording) {
            recSeconds = (recorder.elapsedMs() / 1000).toInt()
            if (recorder.elapsedMs() >= 300_000L) finishRecording(true) // не дольше 5 минут
            delay(250)
        }
    }
    DisposableEffect(room) {
        onDispose {
            recorder.cancel()
            VoicePlayer.release()
        }
    }

    // Сначала показываем сохранённые сообщения — чат открывается мгновенно и без сети
    LaunchedEffect(room) {
        if (msgs.isEmpty()) {
            val cached = withContext(Dispatchers.IO) { MsgCache.load(ctx, room) }
            if (cached.isNotEmpty() && msgs.isEmpty()) msgs = cached
        }
    }
    // Черновик сообщения для комнаты
    LaunchedEffect(room) { text = Drafts.get(ctx, room) }
    LaunchedEffect(room, text) {
        delay(400)
        Drafts.set(ctx, room, text)
    }
    DisposableEffect(room) { onDispose { Drafts.set(ctx, room, text) } }
    LaunchedEffect(searching) {
        if (searching) runCatching { searchFocus.requestFocus() }
    }
    LaunchedEffect(highlightId) {
        if (highlightId != 0L) {
            delay(1800)
            highlightId = 0L
        }
    }
    LaunchedEffect(query) {
        val q = query.trim()
        if (q.length < 2) {
            results = emptyList()
            searchBusy = false
            return@LaunchedEffect
        }
        searchBusy = true
        delay(350)
        withContext(Dispatchers.IO) { Api.searchMessages(ctx, room, q) }
            .onSuccess { found -> results = found.filter { it.id !in hidden } }
            .onFailure {
                results = emptyList()
                err = if (it is java.io.IOException) "Поиск работает только при подключении к сети" else it.message ?: "Ошибка поиска"
            }
        searchBusy = false
    }

    LaunchedEffect(room) {
        var ticks = 0
        while (true) {
            pull(full = ticks % 5 == 0)
            ticks++
            delay(if (Realtime.connected.value) 15_000L else 3000L)
        }
    }
    LaunchedEffect(msgs.size) {
        if (msgs.isEmpty() || historyMode) return@LaunchedEffect
        if (!firstScrollDone) {
            firstScrollDone = true
            val shown = msgs.filter { it.id !in hidden }.asReversed()
            val idx = if (firstUnreadId != null) shown.indexOfFirst { it.id == firstUnreadId } else -1
            if (idx > 5) {
                // непрочитанные есть и они не помещаются на экран: показываем начало непрочитанного
                listState.scrollToItem(idx - 5)
                bottomSeenId = initialSeen
            } else {
                listState.scrollToItem(0)
                bottomSeenId = msgs.maxOf { it.id }
            }
        } else {
            val last = msgs.last()
            // новое сообщение: прокручиваем вниз, только если мы и так внизу или это своё сообщение
            if (nearBottom || last.userId == me.id) listState.animateScrollToItem(0)
        }
    }
    LaunchedEffect(outbox.size) {
        if (outbox.isNotEmpty()) listState.animateScrollToItem(0)
    }
    LaunchedEffect(nearBottom, msgs.size) {
        if (nearBottom && firstScrollDone && !historyMode) {
            msgs.maxOfOrNull { it.id }?.let { bottomSeenId = it }
        }
    }
    // Статус «печатает…»: пока Realtime не подключён — опрашиваем часто; иначе редкая страховка
    // на случай, если событие «перестал печатать» потерялось.
    LaunchedEffect(room) {
        while (true) {
            refreshTyping()
            delay(if (Realtime.connected.value) 3000L else 1500L)
        }
    }
    // Закреплённое сообщение: проверяем раз в несколько секунд
    LaunchedEffect(room) {
        while (true) {
            refreshPin()
            refreshPolls()
            delay(5000L)
        }
    }
    // Мгновенные обновления через Realtime.
    val rtOn by Realtime.connected.collectAsState()
    LaunchedEffect(rtOn) { if (rtOn) pull(true) } // после (пере)подключения догоняем пропущенное
    LaunchedEffect(room) {
        Realtime.events.collect { ev ->
            when (ev.table) {
                "messages" -> {
                    if (ev.room != null && ev.room != room) return@collect
                    if (ev.room == null && ev.type != "DELETE") return@collect
                    if (ev.type == "INSERT") pull(false) else pull(true)
                }
                "message_reactions" -> {
                    if (ev.userId == me.id && ev.type != "DELETE") return@collect
                    val mid = ev.record?.takeIf { it.has("message_id") }?.optLong("message_id")
                    if (mid == null || msgs.any { it.id == mid }) refreshReactions()
                }
                "room_reads" -> if (ev.room == room && ev.userId != me.id) refreshReads()
                "room_typing" -> if (ev.room == room && ev.userId != me.id) refreshTyping()
                else -> {}
            }
        }
    }
    // Вернулись в приложение: отмечаем прочитанное и убираем уведомление этой комнаты.
    LaunchedEffect(room, ChatState.foreground) {
        if (ChatState.foreground) {
            ChatNotifier.clear(ctx, room)
            markRead()
        }
    }
    DisposableEffect(room) {
        onDispose {
            val appCtx = ctx.applicationContext
            Thread { Api.Typing.stop(appCtx, room) }.start()
        }
    }

    fun forwardAll(list: List<Msg>, target: String) {
        forwardMsg = null
        forwardList = null
        val fromSelection = selecting
        scope.launch {
            err = "Пересылаю…"
            val fwd = "↪ Переслано от "
            var failed: String? = null
            var okCount = 0
            for (m in list) {
                val body = when {
                    m.mediaType.startsWith("audio/") -> m.body
                    m.body.startsWith(fwd) -> m.body
                    m.mediaPath.isNotBlank() ->
                        fwd + m.name + (if (m.body == "Фото" || m.body == "Видео") "" else "\n" + m.body)
                    else -> fwd + m.name + "\n" + m.body
                }.take(2000)
                val r = withContext(Dispatchers.IO) {
                    Api.sendMessage(
                        ctx, target, me.name, body, m.mediaPath, m.mediaType,
                        durationMs = m.durationMs
                    )
                }
                r.onSuccess { okCount++ }.onFailure { failed = it.message ?: "Не удалось переслать" }
                if (failed != null) break
            }
            err = failed ?: ""
            if (okCount > 0) {
                Toast.makeText(ctx, "Переслано: $okCount · " + Rooms.title(target), Toast.LENGTH_SHORT).show()
                if (target == room) pull(false)
            }
            if (fromSelection) {
                selecting = false
                selectedIds = emptySet()
            }
        }
    }

    reactionInfo?.let { (mid, emoji) ->
        val who = reactions[mid].orEmpty().filter { it.emoji == emoji }
        AlertDialog(
            onDismissRequest = { reactionInfo = null },
            title = { Text("$emoji · ${who.size}") },
            text = {
                Column {
                    who.forEach { r ->
                        Text(nameOf(r.userId), fontSize = 16.sp, modifier = Modifier.padding(vertical = 4.dp))
                    }
                }
            },
            confirmButton = { TextButton(onClick = { reactionInfo = null }) { Text("Закрыть") } }
        )
    }

    if (attachMenu) {
        AlertDialog(
            onDismissRequest = { attachMenu = false },
            title = { Text("Прикрепить") },
            text = {
                Column {
                    ActionRow("📷 Фото или видео") {
                        attachMenu = false
                        mediaPicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageAndVideo))
                    }
                    ActionRow("📚 Пара из расписания") {
                        attachMenu = false
                        lessonPicker = true
                    }
                    ActionRow("📊 Опрос") {
                        attachMenu = false
                        pollDialog = true
                    }
                }
            },
            confirmButton = { TextButton(onClick = { attachMenu = false }) { Text("Отмена") } }
        )
    }

    if (lessonPicker) {
        LessonPickerDialog(
            onPick = { l ->
                lessonPicker = false
                scope.launch {
                    err = "Отправляю…"
                    withContext(Dispatchers.IO) {
                        Api.sendMessage(ctx, room, me.name, lessonCardText(l), mediaType = "lesson")
                    }
                        .onSuccess {
                            err = ""
                            pull(false)
                        }
                        .onFailure { err = it.message ?: "Не удалось отправить пару" }
                }
            },
            onDismiss = { lessonPicker = false }
        )
    }

    if (pollDialog) {
        PollCreateDialog(
            onDismiss = { pollDialog = false },
            onCreate = { question, options, multi ->
                pollDialog = false
                scope.launch {
                    err = "Создаю опрос…"
                    withContext(Dispatchers.IO) { Api.Polls.create(ctx, room, me.name, question, options, multi) }
                        .onSuccess {
                            err = ""
                            pull(false)
                        }
                        .onFailure { err = it.message ?: "Не удалось создать опрос" }
                }
            }
        )
    }

    if (pinOpen) {
        pins.getOrNull(pinIdx)?.let { p ->
            AlertDialog(
                onDismissRequest = { pinOpen = false },
                title = { Text("📌 " + p.author) },
                text = { Text(p.preview) },
                confirmButton = { TextButton(onClick = { pinOpen = false }) { Text("Закрыть") } }
            )
        }
    }

    (forwardList ?: forwardMsg?.let { listOf(it) })?.let { items ->
        val targets = Rooms.list(ctx)
        AlertDialog(
            onDismissRequest = { forwardMsg = null; forwardList = null },
            title = { Text(if (items.size > 1) "Переслать (${items.size}) в…" else "Переслать в…") },
            text = {
                Column {
                    targets.forEach { r ->
                        ActionRow(Rooms.title(r)) { forwardAll(items, r) }
                    }
                }
            },
            confirmButton = { TextButton(onClick = { forwardMsg = null; forwardList = null }) { Text("Отмена") } }
        )
    }

    pendingCancel?.let { om ->
        AlertDialog(
            onDismissRequest = { pendingCancel = null },
            title = { Text("Сообщение ещё не отправлено") },
            text = { Text("Оно уйдёт само, когда появится сеть. Удалить его из очереди?") },
            confirmButton = {
                TextButton(onClick = {
                    Outbox.remove(ctx, room, om.localId)
                    outbox = Outbox.list(ctx, room)
                    pendingCancel = null
                }) { Text("Удалить") }
            },
            dismissButton = { TextButton(onClick = { pendingCancel = null }) { Text("Оставить") } }
        )
    }

    selectedMessage?.let { message ->
        val own = message.userId == me.id
        val canEdit = own && !message.mediaType.startsWith("audio/") && message.mediaType != "lesson" && message.pollId == 0L
        val canCopy = message.mediaUrl.isBlank() && message.body.isNotBlank() && message.pollId == 0L && message.mediaType != "lesson"
        val liked = reactions[message.id].orEmpty().any { it.userId == me.id && it.emoji == "❤️" }
        val isPinned = pins.any { it.messageId == message.id }
        val glass = Color(0xE61C1C22)
        val glassBorder = Color.White.copy(alpha = 0.16f)
        Dialog(onDismissRequest = { selectedMessage = null }) {
            Column(
                Modifier.fillMaxWidth(),
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Row(
                    Modifier
                        .clip(RoundedCornerShape(30.dp))
                        .background(glass)
                        .border(1.dp, glassBorder, RoundedCornerShape(30.dp))
                        .padding(horizontal = 8.dp, vertical = 6.dp),
                    horizontalArrangement = Arrangement.spacedBy(2.dp)
                ) {
                    listOf("❤️", "🔥", "😂", "👍", "😮", "😟").forEach { e ->
                        Text(
                            e,
                            fontSize = 26.sp,
                            modifier = Modifier
                                .clip(RoundedCornerShape(14.dp))
                                .clickable {
                                    selectedMessage = null
                                    toggleReaction(message, e)
                                }
                                .padding(horizontal = 6.dp, vertical = 4.dp)
                        )
                    }
                }
                Column(
                    Modifier
                        .fillMaxWidth()
                        .clip(RoundedCornerShape(24.dp))
                        .background(glass)
                        .border(1.dp, glassBorder, RoundedCornerShape(24.dp))
                        .padding(vertical = 6.dp)
                ) {
                    MenuItem(Ic.Reply, "Ответить") {
                        replyingMessage = message
                        selectedMessage = null
                    }
                    MenuItem(if (liked) Ic.Favorite else Ic.FavoriteBorder, "Нравится") {
                        selectedMessage = null
                        toggleReaction(message, "❤️")
                    }
                    MenuItem(Ic.Forward, "Переслать") {
                        forwardMsg = message
                        selectedMessage = null
                    }
                    MenuItem(Ic.PushPin, if (isPinned) "Открепить" else "Закрепить") {
                        togglePin(message)
                        selectedMessage = null
                    }
                    if (canCopy) {
                        MenuItem(Ic.Copy, "Скопировать") {
                            val cm = ctx.getSystemService(Context.CLIPBOARD_SERVICE) as ClipboardManager
                            cm.setPrimaryClip(ClipData.newPlainText("message", message.body))
                            Toast.makeText(ctx, "Скопировано", Toast.LENGTH_SHORT).show()
                            selectedMessage = null
                        }
                        MenuItem(Ic.Translate, "Перевести") {
                            selectedMessage = null
                            translating = true
                            translation = message.body to null
                            scope.launch {
                                val tr = translateText(message.body)
                                translation = message.body to (tr ?: "")
                                translating = false
                            }
                        }
                    }
                    MenuItem(Ic.CheckCircle, "Выбрать") {
                        selecting = true
                        selectedIds = setOf(message.id)
                        selectedMessage = null
                    }
                    // Изменить — только автор своего сообщения
                    if (canEdit) {
                        MenuItem(Ic.Edit, "Изменить") {
                            editText = message.body
                            editingMessage = message
                            selectedMessage = null
                        }
                    }
                    if (own) {
                        MenuItem(Ic.Delete, "Удалить", danger = true) {
                            confirmDelete = message
                            selectedMessage = null
                        }
                    } else {
                        MenuItem(Ic.Delete, "Удалить у меня", danger = true) {
                            pendingDelete = setOf(message.id)
                            selectedMessage = null
                        }
                    }
                }
            }
        }
    }

    translation?.let { (orig, result) ->
        AlertDialog(
            onDismissRequest = { translation = null; translating = false },
            title = { Text("Перевод") },
            text = {
                Column {
                    Text(orig, fontSize = 13.sp, color = Color.Gray)
                    Spacer(Modifier.height(10.dp))
                    when {
                        result == null -> Text("Перевожу…")
                        result.isBlank() -> Text("Не удалось перевести. Проверьте интернет.")
                        else -> Text(result, fontSize = 16.sp)
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { translation = null; translating = false }) { Text("Закрыть") }
            }
        )
    }

    editingMessage?.let { message ->
        AlertDialog(
            onDismissRequest = { if (!working) editingMessage = null },
            title = { Text("Редактировать сообщение") },
            text = {
                OutlinedTextField(
                    value = editText,
                    onValueChange = { editText = it },
                    modifier = Modifier.fillMaxWidth(),
                    minLines = 2,
                    maxLines = 6,
                    label = { Text("Текст сообщения") }
                )
            },
            confirmButton = {
                TextButton(enabled = !working && editText.trim().isNotEmpty(), onClick = {
                    scope.launch {
                        working = true
                        val result = withContext(Dispatchers.IO) {
    if (message.userId == me.id) Api.editMessage(ctx, message.id, room, me.id, editText.trim()) else false
}
if (result) {
    editingMessage = null
    err = ""
    pull(true)
} else {
    err = "Не удалось изменить сообщение"
}
                        working = false
                    }
                }) { Text(if (working) "Сохранение…" else "Сохранить") }
            },
            dismissButton = {
                TextButton(enabled = !working, onClick = { editingMessage = null }) { Text("Отмена") }
            }
        )
    }

    confirmDelete?.let { message ->
        AlertDialog(
            onDismissRequest = { if (!working) confirmDelete = null },
            title = { Text("Удалить сообщение?") },
            text = { Text("Сообщение будет удалено из чата. Это действие нельзя отменить.") },
            confirmButton = {
                TextButton(enabled = !working, onClick = {
                    scope.launch {
                        working = true
                        val result = withContext(Dispatchers.IO) {
    if (message.userId == me.id) Api.deleteMessage(ctx, message.id, room, me.id) else false
}
if (result) {
    confirmDelete = null
    err = ""
    pull(true)
} else {
    err = "Не удалось удалить сообщение"
}
                        working = false
                    }
                }) { Text(if (working) "Удаление…" else "Удалить") }
            },
            dismissButton = {
                TextButton(enabled = !working, onClick = { confirmDelete = null }) { Text("Отмена") }
            }
        )
    }

    pendingDelete?.let { ids ->
        val chosen = msgs.filter { it.id in ids }
        val mine = chosen.filter { it.userId == me.id }
        val others = chosen.filter { it.userId != me.id }

        fun runDelete(forAll: Boolean) {
            scope.launch {
                working = true
                var failed = 0
                var lastError = ""
                // «У всех» — только свои; всё остальное скрывается только у меня
                val toDeleteForAll = if (forAll) mine else emptyList()
                val toHide = if (forAll) others else chosen
                val deleted = withContext(Dispatchers.IO) {
                    toDeleteForAll.count { Api.deleteMessage(ctx, it.id, room, me.id) }
                }
                failed += toDeleteForAll.size - deleted
                if (toHide.isNotEmpty()) {
                    withContext(Dispatchers.IO) { Api.Hidden.hide(ctx, toHide.map { it.id }) }
                        .onSuccess { hidden = hidden + toHide.map { it.id } }
                        .onFailure { failed += toHide.size; lastError = it.message ?: "" }
                }
                pendingDelete = null
                selecting = false
                selectedIds = emptySet()
                err = if (failed > 0) (if (lastError.isNotBlank()) lastError else "Не удалось удалить: $failed") else ""
                pull(true)
                working = false
            }
        }

        AlertDialog(
            onDismissRequest = { if (!working) pendingDelete = null },
            title = { Text("Удалить сообщения: ${chosen.size}?") },
            text = { Text("Сообщения исчезнут только у вас, у остальных они останутся.") },
            confirmButton = {
                Column(horizontalAlignment = Alignment.End) {
                    TextButton(enabled = !working && chosen.isNotEmpty(), onClick = { runDelete(false) }) {
                        Text(if (working) "Удаление…" else "Удалить у меня")
                    }
                    if (mine.isNotEmpty()) {
                        TextButton(enabled = !working, onClick = { runDelete(true) }) {
                            Text("Удалить у всех (только свои: ${mine.size})", color = Color(0xFFFF5A5F))
                        }
                    }
                    TextButton(enabled = !working, onClick = { pendingDelete = null }) { Text("Отмена") }
                }
            }
        )
    }

    cardFor?.let { who ->
        ProfileCardDialog(
            who.userId, who.name,
            onMessage = if (who.userId != me.id) {
                { onOpenRoom(Dm.open(ctx, me.id, who.userId, who.name)) }
            } else null
        ) { cardFor = null }
    }
    viewerMsg?.let { v -> PhotoViewerDialog(v.mediaUrl, v.mediaType) { viewerMsg = null } }

    Box(
        Modifier.fillMaxSize()
            .then(if (selectedMessage != null && Build.VERSION.SDK_INT >= 31) Modifier.blur(14.dp) else Modifier)
    ) {
    ChatBackground(Modifier.fillMaxSize())
    Column(Modifier.fillMaxSize().navigationBarsPadding().imePadding()) {
        if (selecting) {
            Row(
                Modifier.fillMaxWidth().padding(start = 12.dp, end = 12.dp, top = 8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(
                    Ic.Close, contentDescription = "Отмена",
                    modifier = Modifier.clickable {
                        selecting = false
                        selectedIds = emptySet()
                    }.padding(10.dp).size(26.dp)
                )
                Text("Выбрано: ${selectedIds.size}", fontSize = 20.sp, fontWeight = FontWeight.Bold, maxLines = 1, modifier = Modifier.weight(1f))
                Icon(
                    Ic.Copy, contentDescription = "Копировать",
                    modifier = Modifier.clickable(enabled = selectedIds.isNotEmpty()) { copySelected() }.padding(10.dp).size(26.dp)
                )
                Icon(
                    Ic.Forward, contentDescription = "Переслать",
                    modifier = Modifier.clickable(enabled = selectedIds.isNotEmpty()) {
                        forwardList = msgs.filter { it.id in selectedIds }
                    }.padding(10.dp).size(26.dp)
                )
                Icon(
                    Ic.Delete, contentDescription = "Удалить", tint = Color(0xFFFF5A5F),
                    modifier = Modifier.clickable(enabled = selectedIds.isNotEmpty()) { pendingDelete = selectedIds }.padding(10.dp).size(26.dp)
                )
            }
        } else if (searching) {
            Row(
                Modifier.fillMaxWidth().padding(start = 12.dp, end = 12.dp, top = 8.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                Icon(
                    Ic.Close, contentDescription = "Закрыть поиск",
                    modifier = Modifier.clickable {
                        searching = false
                        query = ""
                        results = emptyList()
                    }.padding(10.dp).size(26.dp)
                )
                OutlinedTextField(
                    value = query,
                    onValueChange = { query = it },
                    modifier = Modifier.weight(1f).focusRequester(searchFocus),
                    placeholder = { Text("Поиск по сообщениям") },
                    singleLine = true,
                    shape = RoundedCornerShape(24.dp),
                    colors = fieldColors()
                )
            }
        } else {
        Row(
            Modifier.fillMaxWidth().padding(start = 12.dp, end = 12.dp, top = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text("‹", fontSize = 34.sp, modifier = Modifier.clickable(onClick = onBack).padding(horizontal = 10.dp))
            Text(Rooms.title(room), fontSize = 20.sp, fontWeight = FontWeight.Bold, maxLines = 1, modifier = Modifier.weight(1f))
            Icon(
                Ic.Search, contentDescription = "Поиск",
                modifier = Modifier.clickable { searching = true }.padding(10.dp).size(26.dp)
            )
        }
        }
        if (err.isNotEmpty()) {
            Text(err, fontSize = 12.sp, color = Color(0xFFFFB4B4), modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp))
        }
        pins.getOrNull(pinIdx)?.let { p ->
            PinnedBanner(
                p, pinIdx, pins.size,
                onClick = {
                    val idx = visibleMsgs.asReversed().indexOfFirst { it.id == p.messageId }
                    if (idx >= 0) scope.launch { listState.animateScrollToItem(idx) } else pinOpen = true
                    if (pins.size > 1) pinIdx = (pinIdx + 1) % pins.size
                },
                onUnpin = {
                    scope.launch {
                        withContext(Dispatchers.IO) { Api.Pins.unpin(ctx, room, p.messageId) }
                        refreshPin()
                    }
                }
            )
        }
        Box(Modifier.weight(1f).fillMaxWidth()) {
        LazyColumn(
            Modifier.fillMaxSize(),
            state = listState,
            reverseLayout = true,
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            val pendingList = outbox.map { om ->
                Msg(
                    id = -om.localId, userId = me.id, name = me.name, body = om.body, createdAt = om.createdAt,
                    mediaUrl = "", mediaType = "", replyToId = om.replyToId, replyToBody = om.replyToBody,
                    durationMs = 0L, mediaPath = "", pollId = 0L
                )
            }
            val shownList = (visibleMsgs + pendingList).asReversed()
            itemsIndexed(shownList, key = { _, msg -> msg.id }) { idx, m ->
                val day = msgDate(m.createdAt)
                val olderDay = shownList.getOrNull(idx + 1)?.let { msgDate(it.createdAt) }
                Column(Modifier.fillMaxWidth(), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                if (day != null && day != olderDay) DateChip(dateLabel(day))
                if (m.id == firstUnreadId) UnreadDivider()
                val isSel = m.id in selectedIds
                Row(
                    Modifier
                        .fillMaxWidth()
                        .then(if (isSel || m.id == highlightId) Modifier.clip(RoundedCornerShape(16.dp)).background(Settings.accentPair().a.copy(alpha = 0.18f)) else Modifier),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                if (selecting) Icon(
                    if (isSel) Ic.CheckCircle else Ic.RadioOff, contentDescription = null,
                    tint = if (isSel) Settings.accentPair().a else Color.White.copy(alpha = 0.6f),
                    modifier = Modifier.padding(horizontal = 6.dp).size(24.dp)
                )
                Box(Modifier.weight(1f)) {
                Bubble(
                    m = m,
                    mine = m.userId == me.id,
                    reactions = reactions[m.id].orEmpty(),
                    myUserId = me.id,
                    othersMaxReadId = reads.filter { it.userId != me.id }.maxOfOrNull { it.lastReadId } ?: 0L,
                    onClick = {
                        if (selecting) { if (m.id > 0) toggleSel(m.id) }
                        else if (m.mediaUrl.isNotBlank() && m.mediaType.startsWith("image/")) viewerMsg = m
                        else if (m.mediaUrl.isNotBlank() && !m.mediaType.startsWith("audio/")) openUrl(ctx, m.mediaUrl)
                    },
                    onLongClick = {
                        if (m.id < 0) pendingCancel = outbox.firstOrNull { -it.localId == m.id }
                        else if (selecting) toggleSel(m.id)
                        else selectedMessage = m
                    },
                    onReply = { if (m.id > 0) replyingMessage = m },
                    onToggleReaction = { emoji -> toggleReaction(m, emoji) },
                    onReactionInfo = { emoji -> reactionInfo = m.id to emoji },
                    onReplyClick = { id -> jumpToId(id, "Исходное сообщение недоступно") },
                    onAvatar = { cardFor = m },
                    poll = polls[m.pollId],
                    onVote = { option -> vote(m.pollId, option) },
                    swipeEnabled = !selecting,
                    selecting = selecting
                )
                }
                }
                }
            }
        }
        if (searching) {
            Box(Modifier.fillMaxSize().background(Color(0xF2121216))) {
                val q = query.trim()
                when {
                    q.length < 2 -> Text("Введите минимум 2 символа", color = Color.White.copy(alpha = 0.6f), modifier = Modifier.align(Alignment.Center))
                    searchBusy && results.isEmpty() -> Text("Ищу…", color = Color.White.copy(alpha = 0.6f), modifier = Modifier.align(Alignment.Center))
                    results.isEmpty() -> Text("Ничего не найдено", color = Color.White.copy(alpha = 0.6f), modifier = Modifier.align(Alignment.Center))
                    else -> LazyColumn(Modifier.fillMaxSize(), contentPadding = PaddingValues(vertical = 8.dp)) {
                        itemsIndexed(results, key = { _, mm -> mm.id }) { _, mm ->
                            Column(
                                Modifier
                                    .fillMaxWidth()
                                    .clickable { jumpTo(mm) }
                                    .padding(horizontal = 16.dp, vertical = 10.dp)
                            ) {
                                Row(verticalAlignment = Alignment.CenterVertically) {
                                    Text(mm.name, fontSize = 13.sp, fontWeight = FontWeight.Bold, color = Settings.accentPair().a, modifier = Modifier.weight(1f), maxLines = 1)
                                    Text(
                                        (msgDate(mm.createdAt)?.let { dateLabel(it) + ", " } ?: "") + timeOf(mm.createdAt),
                                        fontSize = 11.sp, color = Color.White.copy(alpha = 0.6f)
                                    )
                                }
                                Text(mm.body, fontSize = 15.sp, maxLines = 3)
                            }
                        }
                    }
                }
            }
        }
        if (!searching && (!nearBottom || historyMode)) {
            ScrollDownButton(
                count = if (historyMode) 0 else newCount,
                modifier = Modifier.align(Alignment.BottomEnd).padding(end = 14.dp, bottom = 10.dp)
            ) {
                if (historyMode) exitHistory() else scope.launch { listState.animateScrollToItem(0) }
            }
        }
        }
        if (typers.isNotEmpty()) {
            val typingLabel = when (typers.size) {
                1 -> "${typers[0].name} печатает…"
                2 -> "${typers[0].name} и ${typers[1].name} печатают…"
                else -> "${typers[0].name}, ${typers[1].name} и ещё ${typers.size - 2} печатают…"
            }
            Text(
                typingLabel,
                fontSize = 12.sp,
                color = Color.White.copy(alpha = 0.7f),
                maxLines = 1,
                modifier = Modifier.padding(horizontal = 20.dp, vertical = 2.dp)
            )
        }
        if (replyingMessage != null) {
    Row(
        modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 4.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            "Ответ: ${replyingMessage!!.name} — ${replyingMessage!!.body}",
            modifier = Modifier.weight(1f),
            maxLines = 2,
            fontSize = 13.sp
        )
        TextButton(onClick = { replyingMessage = null }) {
            Text("Отмена")
        }
    }
}
        if (recording) {
            Row(Modifier.fillMaxWidth().padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
                Text("🔴", fontSize = 14.sp)
                Text(
                    "  " + fmtDur(recSeconds * 1000L) + "  Идёт запись…",
                    modifier = Modifier.weight(1f),
                    fontSize = 16.sp
                )
                GlassButton("✕") { finishRecording(false) }
                Spacer(Modifier.width(6.dp))
                GlassButton("➤", accent = true) { finishRecording(true) }
            }
        } else Row(Modifier.fillMaxWidth().padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
            OutlinedTextField(
                value = text,
                onValueChange = { new ->
                    text = new
                    if (new.isBlank()) {
                        stopTyping()
                    } else {
                        val now = System.currentTimeMillis()
                        if (now - lastTypingPing > 2500L) {
                            lastTypingPing = now
                            scope.launch { withContext(Dispatchers.IO) { Api.Typing.ping(ctx, room, me.name) } }
                        }
                    }
                },
                modifier = Modifier.weight(1f),
                placeholder = { Text("Сообщение") },
                shape = RoundedCornerShape(24.dp),
                colors = fieldColors(),
                maxLines = 4
            )
            Spacer(Modifier.width(6.dp))
            GlassButton(if (uploading) "…" else "＋") {
                if (!uploading) attachMenu = true
            }
            Spacer(Modifier.width(6.dp))
            if (text.isBlank()) {
                GlassButton("🎤", accent = true) {
                    if (!uploading) {
                        val has = androidx.core.content.ContextCompat.checkSelfPermission(
                            ctx, android.Manifest.permission.RECORD_AUDIO
                        ) == android.content.pm.PackageManager.PERMISSION_GRANTED
                        if (has) startRecording() else micPermission.launch(android.Manifest.permission.RECORD_AUDIO)
                    }
                }
            } else {
                GlassButton("➤", accent = true) {
                    val t = text.trim()
                    if (t.isNotEmpty() && !uploading) {
                        text = ""
                        send(t)
                    }
                }
            }
        }
    }
    }
}

@Composable
private fun RemoteChatImage(url: String) {
    var bitmap by remember(url) { mutableStateOf<Bitmap?>(null) }
    LaunchedEffect(url) {
        bitmap = withContext(Dispatchers.IO) {
            runCatching {
                val connection = URL(url).openConnection()
                connection.connectTimeout = 15000
                connection.readTimeout = 20000
                connection.getInputStream().use { BitmapFactory.decodeStream(it) }
            }.getOrNull()
        }
    }
    bitmap?.let {
        Image(
            bitmap = it.asImageBitmap(),
            contentDescription = "Фото в чате",
            contentScale = ContentScale.Crop,
            modifier = Modifier.fillMaxWidth().heightIn(max = 220.dp).clip(RoundedCornerShape(12.dp))
        )
    } ?: Text("Загрузка фото…", fontSize = 12.sp, color = Color.White.copy(alpha = 0.7f))
}

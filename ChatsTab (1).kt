package com.example.schedule

import android.net.Uri
import android.content.Context
import android.content.Intent
import android.graphics.Bitmap
import android.graphics.BitmapFactory
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.combinedClickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.Image
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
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
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.net.URL
import java.time.OffsetDateTime
import java.time.ZoneId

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
    goServer: () -> Unit
) {
    val ctx = LocalContext.current
    BackHandler(enabled = room != null) { onRoom(null) }
    var rooms by remember { mutableStateOf(Rooms.list(ctx)) }
    var newRoom by remember { mutableStateOf("") }

    if (room != null && user != null && Api.configured()) {
        ChatScreen(room, user) { onRoom(null) }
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
                    GlassCard(Modifier.fillMaxWidth().clickable { onRoom(r) }) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Text(
                                Rooms.title(r), fontSize = 17.sp, fontWeight = FontWeight.SemiBold,
                                modifier = Modifier.weight(1f)
                            )
                            if (r.startsWith("room:")) {
                                Text(
                                    "✕", fontSize = 16.sp,
                                    modifier = Modifier.clickable {
                                        Rooms.remove(ctx, r)
                                        rooms = Rooms.list(ctx)
                                    }.padding(8.dp)
                                )
                            } else {
                                Text("›", fontSize = 22.sp)
                            }
                        }
                    }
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

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun Bubble(
    m: Msg,
    mine: Boolean,
    onClick: () -> Unit,
    onLongClick: () -> Unit
) {
    val accent = Settings.accentPair()
    val shape = RoundedCornerShape(
        topStart = 20.dp, topEnd = 20.dp,
        bottomEnd = if (mine) 6.dp else 20.dp,
        bottomStart = if (mine) 20.dp else 6.dp
    )
    Row(
        Modifier.fillMaxWidth(),
        horizontalArrangement = if (mine) Arrangement.End else Arrangement.Start
    ) {
        Column(
            Modifier
                .widthIn(max = 290.dp)
                .clip(shape)
                .background(
                    if (mine) Brush.linearGradient(
                        listOf(accent.a.copy(alpha = 0.85f), accent.b.copy(alpha = 0.65f))
                    ) else Brush.linearGradient(
                        listOf(Color.White.copy(alpha = 0.18f), Color.White.copy(alpha = 0.08f))
                    )
                )
                .border(1.dp, Color.White.copy(alpha = 0.25f), shape)
                .combinedClickable(onClick = onClick, onLongClick = onLongClick)
                .padding(horizontal = 12.dp, vertical = 8.dp)
        ) {
            if (!mine) Text(m.name, fontSize = 12.sp, fontWeight = FontWeight.Bold, color = accent.a)
            if (m.body.isNotBlank()) Text(m.body, fontSize = 15.sp)
            if (m.mediaUrl.isNotBlank()) {
                if (m.mediaType.startsWith("image/")) {
                    RemoteChatImage(m.mediaUrl)
                } else {
                    Text(
                        "▶ Видео · открыть",
                        Modifier.padding(vertical = 8.dp),
                        fontSize = 14.sp, fontWeight = FontWeight.SemiBold, color = Color.White
                    )
                }
            }
            Text(
                timeOf(m.createdAt), fontSize = 10.sp,
                color = Color.White.copy(alpha = 0.6f),
                modifier = Modifier.align(Alignment.End)
            )
        }
    }
}

@Composable
private fun ChatScreen(room: String, me: User, onBack: () -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var msgs by remember(room) { mutableStateOf(listOf<Msg>()) }
    var text by remember { mutableStateOf("") }
    var err by remember { mutableStateOf("") }
    var uploading by remember { mutableStateOf(false) }
    var working by remember { mutableStateOf(false) }
    var selectedMsg by remember { mutableStateOf<Msg?>(null) }
    var editingMsg by remember { mutableStateOf<Msg?>(null) }
    var deletingMsg by remember { mutableStateOf<Msg?>(null) }
    var editText by remember { mutableStateOf("") }
    val listState = rememberLazyListState()

    suspend fun pull(full: Boolean = false) {
        val last = if (full) 0L else (msgs.lastOrNull()?.id ?: 0L)
        val r = withContext(Dispatchers.IO) { Api.fetchMessages(ctx, room, last) }
        r.onSuccess { list ->
            err = ""
            if (full || msgs.isEmpty()) {
                msgs = list
            } else if (list.isNotEmpty()) {
                msgs = (msgs + list).distinctBy { it.id }
            }
            msgs.lastOrNull()?.let { Rooms.setSeen(ctx, room, it.id) }
        }.onFailure { err = it.message ?: "Ошибка сети" }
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
                    val sent = withContext(Dispatchers.IO) {
                        Api.sendMessage(ctx, room, me.name, body, path, type)
                    }
                    sent.onFailure { err = it.message ?: "Не удалось отправить вложение" }
                    if (sent.isSuccess) err = ""
                    pull()
                }.onFailure { err = it.message ?: "Не удалось загрузить файл" }
                uploading = false
            }
        }
    }

    fun send(body: String) {
        scope.launch {
            val r = withContext(Dispatchers.IO) { Api.sendMessage(ctx, room, me.name, body) }
            r.onFailure { err = it.message ?: "Не отправлено" }
            pull()
        }
    }

    fun saveEdit() {
        val target = editingMsg ?: return
        val newBody = editText.trim()
        if (newBody.isBlank()) {
            err = "Сообщение не может быть пустым"
            return
        }
        if (newBody.length > 2000) {
            err = "Максимум 2000 символов"
            return
        }
        scope.launch {
            working = true
            val result = withContext(Dispatchers.IO) {
                Api.editMessage(ctx, target.id, room, me.id, newBody)
            }
            result.onSuccess {
                msgs = msgs.map { m ->
                    if (m.id == target.id) Msg(
                        m.id, m.userId, m.name, newBody, m.createdAt, m.mediaUrl, m.mediaType
                    ) else m
                }
                editingMsg = null
                err = ""
            }.onFailure { err = it.message ?: "Не удалось изменить сообщение" }
            working = false
        }
    }

    fun confirmDelete() {
        val target = deletingMsg ?: return
        scope.launch {
            working = true
            val result = withContext(Dispatchers.IO) {
                Api.deleteMessage(ctx, target.id, room, me.id)
            }
            result.onSuccess {
                msgs = msgs.filterNot { it.id == target.id }
                deletingMsg = null
                err = ""
            }.onFailure { err = it.message ?: "Не удалось удалить сообщение" }
            working = false
        }
    }

    LaunchedEffect(room) {
        var ticks = 0
        while (true) {
            pull(full = ticks % 5 == 0)
            ticks++
            delay(3000)
        }
    }

    LaunchedEffect(msgs.size) {
        if (msgs.isNotEmpty()) listState.animateScrollToItem(0)
    }

    Column(Modifier.fillMaxSize().navigationBarsPadding().imePadding()) {
        Row(
            Modifier.fillMaxWidth().padding(start = 12.dp, end = 12.dp, top = 8.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Text("‹", fontSize = 34.sp,
                modifier = Modifier.clickable(onClick = onBack).padding(horizontal = 10.dp))
            Text(
                Rooms.title(room), fontSize = 20.sp, fontWeight = FontWeight.Bold,
                maxLines = 1, modifier = Modifier.weight(1f)
            )
        }
        if (err.isNotEmpty()) {
            Text(err, fontSize = 12.sp, color = Color(0xFFFFB4B4),
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp))
        }
        LazyColumn(
            Modifier.weight(1f).fillMaxWidth(),
            state = listState,
            reverseLayout = true,
            contentPadding = PaddingValues(16.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp)
        ) {
            items(msgs.asReversed(), key = { it.id }) { m ->
                val mine = m.userId == me.id
                Bubble(
                    m = m,
                    mine = mine,
                    onClick = {
                        if (m.mediaUrl.isNotBlank()) openUrl(ctx, m.mediaUrl)
                        else {
                            val link = Regex("https?://\\S+").find(m.body)
                            if (link != null) openUrl(ctx, link.value)
                        }
                    },
                    onLongClick = {
                        if (mine) selectedMsg = m
                    }
                )
            }
        }
        Row(
            Modifier.fillMaxWidth().padding(12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            OutlinedTextField(
                value = text,
                onValueChange = { text = it },
                modifier = Modifier.weight(1f),
                placeholder = { Text("Сообщение") },
                shape = RoundedCornerShape(24.dp),
                colors = fieldColors(),
                maxLines = 4
            )
            Spacer(Modifier.width(6.dp))
            GlassButton(if (uploading) "…" else "＋") {
                if (!uploading) mediaPicker.launch(
                    PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageAndVideo)
                )
            }
            Spacer(Modifier.width(6.dp))
            GlassButton("➤", accent = true) {
                val t = text.trim()
                if (t.isNotEmpty() && !uploading) {
                    text = ""
                    send(t)
                }
            }
        }
    }

    selectedMsg?.let { message ->
        AlertDialog(
            onDismissRequest = { selectedMsg = null },
            title = { Text("Моё сообщение") },
            text = { Text("Что хотите сделать?") },
            confirmButton = {
                TextButton(onClick = {
                    editText = message.body
                    editingMsg = message
                    selectedMsg = null
                }) { Text("Редактировать") }
            },
            dismissButton = {
                Row {
                    TextButton(onClick = {
                        deletingMsg = message
                        selectedMsg = null
                    }) { Text("Удалить") }
                    TextButton(onClick = { selectedMsg = null }) { Text("Отмена") }
                }
            }
        )
    }

    editingMsg?.let {
        AlertDialog(
            onDismissRequest = { if (!working) editingMsg = null },
            title = { Text("Редактировать сообщение") },
            text = {
                OutlinedTextField(
                    value = editText,
                    onValueChange = { if (it.length <= 2000) editText = it },
                    modifier = Modifier.fillMaxWidth(),
                    minLines = 2,
                    maxLines = 6,
                    shape = RoundedCornerShape(16.dp),
                    colors = fieldColors()
                )
            },
            confirmButton = {
                TextButton(
                    onClick = { saveEdit() },
                    enabled = !working && editText.trim().isNotBlank()
                ) { Text(if (working) "Сохранение…" else "Сохранить") }
            },
            dismissButton = {
                TextButton(onClick = { editingMsg = null }, enabled = !working) {
                    Text("Отмена")
                }
            }
        )
    }

    deletingMsg?.let {
        AlertDialog(
            onDismissRequest = { if (!working) deletingMsg = null },
            title = { Text("Удалить сообщение?") },
            text = { Text("Сообщение исчезнет из чата. Это действие нельзя отменить.") },
            confirmButton = {
                TextButton(onClick = { confirmDelete() }, enabled = !working) {
                    Text(if (working) "Удаление…" else "Удалить")
                }
            },
            dismissButton = {
                TextButton(onClick = { deletingMsg = null }, enabled = !working) {
                    Text("Отмена")
                }
            }
        )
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
            modifier = Modifier.fillMaxWidth().heightIn(max = 220.dp)
                .clip(RoundedCornerShape(12.dp))
        )
    } ?: Text("Загрузка фото…", fontSize = 12.sp, color = Color.White.copy(alpha = 0.7f))
}

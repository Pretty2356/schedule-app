package com.example.schedule

import android.appwidget.AppWidgetManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.animation.Crossfade
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.Duration
import java.time.LocalDate
import java.time.LocalDateTime

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT)
        )
        super.onCreate(savedInstanceState)
        Settings.init(this)
        Notify.channels(this)
        Notify.scheduleLesson(this)
        Notify.scheduleChat(this)
        val shared = if (intent?.action == Intent.ACTION_SEND)
            intent.getStringExtra(Intent.EXTRA_TEXT)?.trim() else null
        setContent {
            MaterialTheme(colorScheme = darkColorScheme()) {
                Surface(color = Color.Transparent, contentColor = Color.White) { App(shared) }
            }
        }
    }

    override fun onStart() {
        super.onStart()
        ChatState.foreground = true
    }

    override fun onStop() {
        ChatState.foreground = false
        super.onStop()
    }
}

private val TABS = listOf(
    "📅" to "Сегодня", "🗓" to "Неделя", "💬" to "Чаты", "👤" to "Профиль", "⚙️" to "Ещё"
)

private fun loadLessons(c: Context): Map<LocalDate, List<Lesson>> {
    if (!hasSchedule(c)) return emptyMap()
    val today = LocalDate.now()
    return lessonsBetween(c, today, today.plusDays(13)).groupBy { it.start.toLocalDate() }
}

internal fun pinWidget(c: Context, cls: Class<*>) {
    val m = AppWidgetManager.getInstance(c)
    if (m.isRequestPinAppWidgetSupported) {
        m.requestPinAppWidget(ComponentName(c, cls), null, null)
    } else {
        Toast.makeText(c, "Долгое нажатие на рабочем столе → Виджеты → Расписание", Toast.LENGTH_LONG).show()
    }
}

@Composable
private fun App(shared: String?) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()

    // --- расписание
    var url by remember { mutableStateOf(shared ?: Store.url(ctx)) }
    var status by remember { mutableStateOf("") }
    var loading by remember { mutableStateOf(false) }
    var lessons by remember { mutableStateOf(loadLessons(ctx)) }
    var groups by remember { mutableStateOf(availableGroups(ctx)) }
    var group by remember { mutableStateOf(Store.group(ctx)) }
    val current = if (group in groups) group else groups.firstOrNull() ?: ""

    // --- навигация
    var tab by remember { mutableIntStateOf(if (shared != null || !hasSchedule(ctx)) 4 else 0) }
    var settingsPage by remember { mutableIntStateOf(if (shared != null || !hasSchedule(ctx)) 1 else 0) }
    var chatRoom by remember { mutableStateOf<String?>(null) }
    var now by remember { mutableStateOf(LocalDateTime.now()) }

    // --- аккаунт
    var user by remember { mutableStateOf(Session.user(ctx)) }

    // --- Realtime и счётчики непрочитанных
    var unread by remember { mutableStateOf(mapOf<String, Int>()) }
    val openRoom = if (tab == 2) chatRoom else null

    suspend fun refreshUnread() {
        if (user == null || !Api.configured()) {
            unread = emptyMap()
            return
        }
        val rooms = Rooms.list(ctx)
        withContext(Dispatchers.IO) { Api.Unread.counts(ctx, rooms) }.onSuccess { unread = it }
    }

    LaunchedEffect(user?.id) {
        if (user != null && Api.configured()) Realtime.start(ctx) else Realtime.stop()
    }
    LaunchedEffect(openRoom) { ChatState.openRoom = openRoom }
    // Профили: отмечаем, что я в сети, и подтягиваем аватарки и статусы остальных
    LaunchedEffect(user?.id, ChatState.foreground) {
        if (user == null || !Api.configured() || !ChatState.foreground) return@LaunchedEffect
        while (true) {
            withContext(Dispatchers.IO) { Api.Profiles.touch(ctx) }
            ProfileStore.refresh(ctx)
            Dm.syncFromServer(ctx)
            LessonNotes.refresh(ctx)
            delay(30_000L)
        }
    }
    LaunchedEffect(user?.id, openRoom) { refreshUnread() }
    LaunchedEffect(user?.id) {
        while (true) {
            delay(if (Realtime.connected.value) 60_000L else 15_000L)
            refreshUnread()
        }
    }
    LaunchedEffect(user?.id) {
        var job: Job? = null
        Realtime.events.collect { ev ->
            if (ev.table == "messages" || (ev.table == "room_reads" && ev.userId == user?.id)) {
                job?.cancel()
                job = launch {
                    delay(500)
                    refreshUnread()
                }
            }
        }
    }
    // Открытая комната считается прочитанной — без мигания бейджа
    val shownUnread = if (openRoom != null) unread + (openRoom to 0) else unread
    val chatBadge = shownUnread.values.sum()
    LessonShare.request?.let { l -> LessonSendDialog(l) { LessonShare.request = null } }
    LessonNotes.sheet?.let { l -> LessonNotesDialog(l) { LessonNotes.sheet = null } }

    // --- обновление приложения
    var update by remember { mutableStateOf<Updater.Info?>(null) }
    var updMsg by remember { mutableStateOf("") }
    var updProgress by remember { mutableIntStateOf(-1) }
    var updBusy by remember { mutableStateOf(false) }

    LaunchedEffect(Unit) {
        while (true) {
            delay(30_000)
            now = LocalDateTime.now()
        }
    }
    LaunchedEffect(Unit) {
        if (Settings.autoUpdate) {
            val r = withContext(Dispatchers.IO) { Updater.check() }
            r.onSuccess { update = it }
        }
    }

    BackHandler(enabled = tab == 4 && settingsPage != 0) { settingsPage = 0 }

    val load: () -> Unit = {
        scope.launch {
            loading = true
            status = "Загрузка…"
            val r = refreshSchedule(ctx, url)
            r.onSuccess { n ->
                status = "Готово. Занятий на ближайшие 30 дней: $n"
                groups = availableGroups(ctx)
                lessons = loadLessons(ctx)
                schedulePeriodicRefresh(ctx)
            }.onFailure { status = "Ошибка: ${it.message}" }
            loading = false
        }
    }
    val pickGroup: (String) -> Unit = { g ->
        Store.setGroup(ctx, g)
        group = g
        lessons = loadLessons(ctx)
        updateWidgets(ctx)
        Notify.scheduleLesson(ctx)
    }
    val checkUpdate: () -> Unit = {
        scope.launch {
            updBusy = true
            updMsg = "Проверяю…"
            val r = withContext(Dispatchers.IO) { Updater.check() }
            r.onSuccess { i ->
                update = i
                updMsg = if (i == null) "У вас последняя версия" else "Доступна сборка ${i.build}"
            }.onFailure { updMsg = "Ошибка: ${it.message}" }
            updBusy = false
        }
    }
    val installUpdate: () -> Unit = {
        val i = update
        if (i != null) {
            scope.launch {
                updBusy = true
                updProgress = 0
                updMsg = "Скачиваю…"
                val r = withContext(Dispatchers.IO) { Updater.download(ctx, i) { p -> updProgress = p } }
                r.onSuccess { f ->
                    updMsg = "Открываю установщик…"
                    Updater.install(ctx, f)
                }.onFailure { updMsg = "Ошибка: ${it.message}" }
                updBusy = false
                updProgress = -1
            }
        }
    }

    val src = SourceState(url, { url = it }, status, loading, load, groups, current, pickGroup)
    val upd = UpdateState(update, updMsg, updProgress, updBusy, checkUpdate, installUpdate)
    val barHidden = tab == 2 && chatRoom != null

    // «Сейчас слушаю»: публикуем трек в профиле, только если пользователь включил это в настройках
    LaunchedEffect(
        Settings.shareNowPlaying, NowPlaying.active, NowPlaying.playing, NowPlaying.title, NowPlaying.artist, user?.id
    ) {
        if (user == null) return@LaunchedEffect
        delay(1500)
        if (Settings.shareNowPlaying && NowPlaying.active && NowPlaying.playing && NowPlaying.title.isNotBlank()) {
            val track = if (NowPlaying.artist.isNotBlank()) NowPlaying.artist + " — " + NowPlaying.title else NowPlaying.title
            NowPlaying.published = true
            while (true) {
                withContext(Dispatchers.IO) { Api.Profiles.setNowPlaying(ctx, track) }
                delay(120_000)
            }
        } else if (NowPlaying.published) {
            NowPlaying.published = false
            withContext(Dispatchers.IO) { Api.Profiles.setNowPlaying(ctx, null) }
        }
    }

    LaunchedEffect(Settings.miniPlayer, ChatState.foreground) {
        if (!Settings.miniPlayer) NowPlaying.stop()
        else if (ChatState.foreground) NowPlaying.start(ctx)
    }

    Box(Modifier.fillMaxSize()) {
        GlassBackground(Modifier.fillMaxSize())
        if (Settings.snow) Snowfall(Settings.snowCount, Modifier.fillMaxSize())
        Box(Modifier.fillMaxSize().statusBarsPadding()) {
            Crossfade(targetState = tab, label = "tab") { t ->
                when (t) {
                    0 -> TodayTab(lessons, now, hasSchedule(ctx), update, { tab = 4; settingsPage = 1 }, { tab = 4; settingsPage = 6 })
                    1 -> WeekTab(lessons, now)
                    2 -> ChatsTab(user, chatRoom, { chatRoom = it }, { tab = 3 }, { tab = 4; settingsPage = 5 }, shownUnread)
                    3 -> ProfileTab(user, { user = it }, current, { tab = 4; settingsPage = 5 })
                    else -> SettingsTab(settingsPage, { settingsPage = it }, src, upd)
                }
            }
        }
        if (!barHidden) {
            Column(
                Modifier
                    .align(Alignment.BottomCenter)
                    .navigationBarsPadding()
                    .padding(horizontal = 12.dp, vertical = 12.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                MiniPlayerBar()
                GlassBar(
                    TABS, tab, { tab = it },
                    Modifier,
                    badges = mapOf(2 to chatBadge)
                )
            }
        }
    }
}

@Composable
internal fun Header(text: String) {
    Text(text, fontSize = 32.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(top = 8.dp, bottom = 4.dp))
}

/** Прокручиваемая страница с заголовком (и стрелкой «назад», если задана). */
@Composable
internal fun Page(title: String, onBack: (() -> Unit)? = null, content: @Composable ColumnScope.() -> Unit) {
    Column(
        Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 120.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            if (onBack != null) {
                Text(
                    "‹", fontSize = 34.sp,
                    modifier = Modifier.clickable(onClick = onBack).padding(end = 12.dp, bottom = 4.dp)
                )
            }
            Header(title)
        }
        content()
    }
}

private val listPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 120.dp)

// ---------------------------------------------------------------- Сегодня

@Composable
private fun TodayTab(
    lessons: Map<LocalDate, List<Lesson>>,
    now: LocalDateTime,
    hasData: Boolean,
    update: Updater.Info?,
    goSource: () -> Unit,
    goUpdate: () -> Unit
) {
    val upcoming = lessons.values.flatten().filter { it.end.isAfter(now) }.sortedBy { it.start }
    val first = upcoming.firstOrNull()
    val day = first?.start?.toLocalDate()
    val rest = upcoming.filter { it.start.toLocalDate() == day }.drop(1)

    LazyColumn(contentPadding = listPadding, verticalArrangement = Arrangement.spacedBy(14.dp)) {
        item { Header("Сегодня") }
        if (update != null) {
            item {
                GlassCard(Modifier.fillMaxWidth()) {
                    Text("⬆️ Доступно обновление", fontSize = 17.sp, fontWeight = FontWeight.Bold)
                    Text(
                        "Новая сборка ${update.build}. Ставится поверх, данные сохранятся.",
                        Modifier.padding(top = 4.dp, bottom = 10.dp),
                        fontSize = 13.sp, color = Color.White.copy(alpha = 0.75f)
                    )
                    GlassButton("Обновить", accent = true, onClick = goUpdate)
                }
            }
        }
        if (!hasData) {
            item {
                GlassCard(Modifier.fillMaxWidth()) {
                    Text("Расписание не добавлено", fontSize = 18.sp, fontWeight = FontWeight.Bold)
                    Text(
                        "Вставьте ссылку на календарь или таблицу в разделе «Ещё → Источник».",
                        Modifier.padding(top = 6.dp, bottom = 12.dp),
                        color = Color.White.copy(alpha = 0.75f)
                    )
                    GlassButton("Добавить расписание", accent = true, onClick = goSource)
                }
            }
        } else if (first == null) {
            item {
                GlassCard(Modifier.fillMaxWidth()) {
                    Text("🎉 Занятий нет", fontSize = 20.sp, fontWeight = FontWeight.Bold)
                    Text(
                        "В ближайшие две недели пар не найдено.",
                        Modifier.padding(top = 6.dp),
                        color = Color.White.copy(alpha = 0.75f)
                    )
                }
            }
        } else {
            item { NextCard(first, now) }
            if (rest.isNotEmpty()) {
                item {
                    GlassCard(Modifier.fillMaxWidth()) {
                        Text(
                            "ДАЛЬШЕ", fontSize = 12.sp, fontWeight = FontWeight.Bold,
                            color = Color.White.copy(alpha = 0.7f)
                        )
                        rest.forEach { LessonRow(it) }
                    }
                }
            }
        }
    }
}

@Composable
private fun NextCard(l: Lesson, now: LocalDateTime) {
    val accent = Settings.accentPair()
    val (c1, c2) = if (Settings.cardByAccent) accent.a to accent.b else Palettes[paletteIndex(l.title)]
    val d = l.details()
    val ongoing = !l.start.isAfter(now)
    val sub = when {
        ongoing -> "Идёт сейчас · до ${l.end.format(timeFmt)}"
        l.start.toLocalDate() == now.toLocalDate() -> {
            val mins = Duration.between(now, l.start).toMinutes()
            "Сегодня · " + (if (mins < 60) "через $mins мин" else "через ${mins / 60} ч ${mins % 60} мин")
        }
        else -> shortDay(l.start.toLocalDate())
    }
    val shape = RoundedCornerShape(28.dp)
    Box(
        Modifier
            .fillMaxWidth()
            .clip(shape)
            .background(Brush.linearGradient(listOf(c1, c2)))
            .border(
                1.dp,
                Brush.linearGradient(listOf(Color(0xAAFFFFFF), Color(0x11FFFFFF), Color(0x55FFFFFF))),
                shape
            )
    ) {
        Box(
            Modifier
                .matchParentSize()
                .background(Brush.verticalGradient(listOf(Color(0x40FFFFFF), Color.Transparent)))
        )
        Column(Modifier.padding(20.dp)) {
            Text(
                if (ongoing) "СЕЙЧАС" else "СЛЕДУЮЩИЙ УРОК",
                fontSize = 12.sp, fontWeight = FontWeight.Bold,
                color = Color.White.copy(alpha = 0.8f)
            )
            Row(Modifier.padding(top = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                EmojiTile(emojiFor(l.title))
                Column(Modifier.padding(start = 14.dp)) {
                    Text(l.title, fontSize = 20.sp, fontWeight = FontWeight.Bold)
                    if (d.room.isNotEmpty()) {
                        Box(Modifier.padding(top = 6.dp)) { RoomPill(d.room) }
                    }
                }
            }
            Text(l.range(), fontSize = 40.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(top = 16.dp))
            Text(sub, fontSize = 16.sp, fontWeight = FontWeight.Bold, color = Color(0xFFFFE0A3))
            if (d.teacher.isNotEmpty()) {
                Text(
                    d.teacher + if (d.extra.isNotEmpty()) " · ${d.extra}" else "",
                    fontSize = 13.sp, color = Color.White.copy(alpha = 0.8f),
                    modifier = Modifier.padding(top = 6.dp)
                )
            }
        }
    }
}

@Composable
private fun LessonRow(l: Lesson, dim: Boolean = false) {
    val d = l.details()
    val sub = listOfNotNull(
        d.teacher.ifBlank { null },
        d.room.ifBlank { null }?.let { "каб. $it" },
        d.extra.ifBlank { null }
    ).joinToString(" · ")
    val noteCtx = LocalContext.current
    val notes = LessonNotes.forLesson(l)
    val homework = notes.firstOrNull { it.kind == "homework" && it.id !in LessonNotes.done }
    Row(
        Modifier
            .fillMaxWidth()
            .clickable {
                if (Api.configured() && Session.user(noteCtx) != null) {
                    LessonNotes.sheet = l
                } else {
                    Toast.makeText(
                        noteCtx, "Войдите в аккаунт (вкладка «Профиль»), чтобы вести заметки и ДЗ",
                        Toast.LENGTH_SHORT
                    ).show()
                }
            }
            .padding(vertical = 8.dp)
            .alpha(if (dim) 0.45f else 1f),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(Modifier.width(54.dp)) {
            Text(l.start.format(timeFmt), fontWeight = FontWeight.Bold, fontSize = 15.sp)
            Text(l.end.format(timeFmt), fontSize = 12.sp, color = Color.White.copy(alpha = 0.6f))
        }
        Text(emojiFor(l.title), fontSize = 22.sp, modifier = Modifier.padding(horizontal = 10.dp))
        Column(Modifier.weight(1f)) {
            Text(l.title, fontWeight = FontWeight.SemiBold, fontSize = 15.sp)
            if (sub.isNotEmpty()) Text(sub, fontSize = 12.sp, color = Color.White.copy(alpha = 0.7f))
            if (homework != null) {
                Text(
                    "🏠 ДЗ" + (
                        homework.dueDate.takeIf { it.isNotBlank() }?.let { dd ->
                            runCatching {
                                LocalDate.parse(dd).format(java.time.format.DateTimeFormatter.ofPattern("d MMM", java.util.Locale("ru")))
                            }.getOrNull()
                        }?.let { " до $it" }.orEmpty()
                    ) + ": " + homework.body.replace("\n", " "),
                    fontSize = 12.sp, color = Color(0xFFFFD27A),
                    maxLines = 1, overflow = TextOverflow.Ellipsis
                )
            } else if (notes.isNotEmpty()) {
                Text("📝 Заметок: ${notes.size}", fontSize = 12.sp, color = Color(0xFFFFD27A))
            }
        }
        val shareCtx = LocalContext.current
        if (Api.configured() && Session.user(shareCtx) != null) {
            Text(
                "📤", fontSize = 18.sp,
                modifier = Modifier.clickable { LessonShare.request = l }.padding(8.dp)
            )
        }
    }
}

// ---------------------------------------------------------------- Неделя

@Composable
private fun WeekTab(lessons: Map<LocalDate, List<Lesson>>, now: LocalDateTime) {
    LazyColumn(contentPadding = listPadding, verticalArrangement = Arrangement.spacedBy(14.dp)) {
        item { Header("Неделя") }
        if (lessons.isEmpty()) {
            item {
                GlassCard(Modifier.fillMaxWidth()) {
                    Text("Пока нет данных", fontWeight = FontWeight.Bold, fontSize = 18.sp)
                    Text(
                        "Добавьте расписание в разделе «Ещё → Источник».",
                        Modifier.padding(top = 6.dp),
                        color = Color.White.copy(alpha = 0.75f)
                    )
                }
            }
        }
        lessons.forEach { (day, list) ->
            item {
                GlassCard(Modifier.fillMaxWidth()) {
                    Text(shortDay(day), fontSize = 17.sp, fontWeight = FontWeight.Bold)
                    list.forEach { LessonRow(it, dim = it.end.isBefore(now)) }
                }
            }
        }
    }
}

package com.example.schedule

import android.appwidget.AppWidgetManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.Bundle
import android.widget.Toast
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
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
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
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
        val shared = if (intent?.action == Intent.ACTION_SEND)
            intent.getStringExtra(Intent.EXTRA_TEXT)?.trim() else null
        setContent {
            MaterialTheme(colorScheme = darkColorScheme()) {
                Surface(color = Color.Transparent, contentColor = Color.White) { App(shared) }
            }
        }
    }
}

private val TABS = listOf("📅" to "Сегодня", "🗓" to "Неделя", "🔗" to "Источник", "🧩" to "Виджеты")

private fun loadLessons(c: Context): Map<LocalDate, List<Lesson>> {
    if (!hasSchedule(c)) return emptyMap()
    val today = LocalDate.now()
    return lessonsBetween(c, today, today.plusDays(13)).groupBy { it.start.toLocalDate() }
}

private fun pinWidget(c: Context, cls: Class<*>) {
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
    var url by remember { mutableStateOf(shared ?: Store.url(ctx)) }
    var status by remember { mutableStateOf("") }
    var loading by remember { mutableStateOf(false) }
    var lessons by remember { mutableStateOf(loadLessons(ctx)) }
    var groups by remember { mutableStateOf(availableGroups(ctx)) }
    var group by remember { mutableStateOf(Store.group(ctx)) }
    var tab by remember { mutableIntStateOf(if (shared != null || !hasSchedule(ctx)) 2 else 0) }
    var now by remember { mutableStateOf(LocalDateTime.now()) }
    LaunchedEffect(Unit) {
        while (true) {
            delay(30_000)
            now = LocalDateTime.now()
        }
    }
    val current = if (group in groups) group else groups.firstOrNull() ?: ""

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
    }

    Box(Modifier.fillMaxSize()) {
        GlassBackground(Modifier.fillMaxSize())
        Box(Modifier.fillMaxSize().statusBarsPadding()) {
            Crossfade(targetState = tab, label = "tab") { t ->
                when (t) {
                    0 -> TodayTab(lessons, now, hasSchedule(ctx)) { tab = 2 }
                    1 -> WeekTab(lessons, now)
                    2 -> SourceTab(url, { url = it }, status, loading, load, groups, current, pickGroup)
                    else -> WidgetsTab(ctx)
                }
            }
        }
        GlassBar(
            TABS, tab, { tab = it },
            Modifier
                .align(Alignment.BottomCenter)
                .navigationBarsPadding()
                .padding(horizontal = 16.dp, vertical = 12.dp)
        )
    }
}

@Composable
private fun Header(text: String) {
    Text(text, fontSize = 32.sp, fontWeight = FontWeight.Bold, modifier = Modifier.padding(top = 8.dp, bottom = 4.dp))
}

private val listPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 120.dp)

// ---------------------------------------------------------------- Сегодня

@Composable
private fun TodayTab(
    lessons: Map<LocalDate, List<Lesson>>,
    now: LocalDateTime,
    hasData: Boolean,
    goSource: () -> Unit
) {
    val upcoming = lessons.values.flatten().filter { it.end.isAfter(now) }.sortedBy { it.start }
    val first = upcoming.firstOrNull()
    val day = first?.start?.toLocalDate()
    val rest = upcoming.filter { it.start.toLocalDate() == day }.drop(1)

    LazyColumn(contentPadding = listPadding, verticalArrangement = Arrangement.spacedBy(14.dp)) {
        item { Header("Сегодня") }
        if (!hasData) {
            item {
                GlassCard(Modifier.fillMaxWidth()) {
                    Text("Расписание не добавлено", fontSize = 18.sp, fontWeight = FontWeight.Bold)
                    Text(
                        "Вставьте ссылку на календарь или таблицу на вкладке «Источник».",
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
    val (c1, c2) = Palettes[paletteIndex(l.title)]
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
    Row(
        Modifier.fillMaxWidth().padding(vertical = 8.dp).alpha(if (dim) 0.45f else 1f),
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
                        "Добавьте расписание на вкладке «Источник».",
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

// ---------------------------------------------------------------- Источник

@Composable
private fun SourceTab(
    url: String,
    onUrl: (String) -> Unit,
    status: String,
    loading: Boolean,
    onLoad: () -> Unit,
    groups: List<String>,
    current: String,
    onPick: (String) -> Unit
) {
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState())
            .padding(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 120.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        Header("Источник")
        GlassCard(Modifier.fillMaxWidth()) {
            OutlinedTextField(
                value = url,
                onValueChange = onUrl,
                label = { Text("Ссылка на расписание") },
                singleLine = true,
                shape = RoundedCornerShape(16.dp),
                colors = OutlinedTextFieldDefaults.colors(
                    focusedTextColor = Color.White,
                    unfocusedTextColor = Color.White,
                    focusedBorderColor = Color(0xCCFFFFFF),
                    unfocusedBorderColor = Color(0x55FFFFFF),
                    focusedLabelColor = Color(0xCCFFFFFF),
                    unfocusedLabelColor = Color(0x99FFFFFF),
                    cursorColor = Color.White
                ),
                modifier = Modifier.fillMaxWidth()
            )
            Row(Modifier.padding(top = 12.dp), verticalAlignment = Alignment.CenterVertically) {
                GlassButton(if (loading) "Загрузка…" else "Загрузить", accent = true) { if (!loading) onLoad() }
            }
            if (status.isNotEmpty()) {
                Text(
                    status, fontSize = 13.sp, color = Color.White.copy(alpha = 0.8f),
                    modifier = Modifier.padding(top = 10.dp)
                )
            }
        }
        if (groups.isNotEmpty()) {
            GlassCard(Modifier.fillMaxWidth()) {
                Text("Ваша группа", fontSize = 17.sp, fontWeight = FontWeight.Bold)
                groups.forEach { g ->
                    val sel = g == current
                    Row(
                        Modifier
                            .padding(top = 8.dp)
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(14.dp))
                            .background(if (sel) Color(0x33FFFFFF) else Color.Transparent)
                            .clickable { onPick(g) }
                            .padding(12.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(if (sel) "✓" else "○", fontWeight = FontWeight.Bold)
                        Text(g, Modifier.padding(start = 10.dp))
                    }
                }
            }
        }
        GlassCard(Modifier.fillMaxWidth()) {
            Text("Что можно вставить", fontSize = 17.sp, fontWeight = FontWeight.Bold)
            Text(
                "• Ссылку на календарь .ics (в том числе webcal://)\n" +
                    "• Ссылку на Google Таблицу: Файл → Поделиться → Опубликовать в интернете → скопировать ссылку",
                Modifier.padding(top = 6.dp),
                fontSize = 13.sp,
                color = Color.White.copy(alpha = 0.75f)
            )
        }
    }
}

// ---------------------------------------------------------------- Виджеты

private class WInfo(val name: String, val size: String, val desc: String, val cls: Class<*>)

@Composable
private fun WidgetsTab(ctx: Context) {
    val infos = listOf(
        WInfo("Маленький", "2×2", "Следующий урок: предмет, время и кабинет", SmallWidget::class.java),
        WInfo("Широкий", "4×2", "Следующий урок и три ближайших после него", WideWidget::class.java),
        WInfo("Список", "4×3", "Все пары ближайшего дня", ListWidget::class.java)
    )
    Column(
        Modifier.fillMaxSize().verticalScroll(rememberScrollState())
            .padding(start = 16.dp, end = 16.dp, top = 12.dp, bottom = 120.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        Header("Виджеты")
        infos.forEach { w ->
            GlassCard(Modifier.fillMaxWidth()) {
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Column(Modifier.weight(1f)) {
                        Text("${w.name} · ${w.size}", fontSize = 18.sp, fontWeight = FontWeight.Bold)
                        Text(
                            w.desc, fontSize = 13.sp,
                            color = Color.White.copy(alpha = 0.75f),
                            modifier = Modifier.padding(top = 4.dp)
                        )
                    }
                    GlassButton("Добавить", accent = true) { pinWidget(ctx, w.cls) }
                }
            }
        }
        Text(
            "Цвет виджета зависит от предмета. Размер можно менять после установки на рабочий стол.",
            fontSize = 12.sp, color = Color.White.copy(alpha = 0.6f)
        )
    }
}

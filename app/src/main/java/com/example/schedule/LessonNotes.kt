package com.example.schedule

import android.content.Context
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Checkbox
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.LocalDate
import org.json.JSONArray
import org.json.JSONObject
import java.time.OffsetDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale

/** Заметка или домашнее задание к паре. kind — «note» или «homework». */
data class LessonNote(
    val id: Long,
    val lessonKey: String,
    val kind: String,
    val body: String,
    val author: String,
    val userId: String,
    val createdAt: String,
    val dueDate: String = ""
)

/**
 * Заметки и ДЗ к парам. Общие для всей группы (группа берётся из настроек расписания),
 * а отметка «сделано» хранится только на этом телефоне.
 */
object LessonNotes {
    /** Пара, для которой открыто окно заметок (его показывает App). */
    var sheet by mutableStateOf<Lesson?>(null)

    var byKey by mutableStateOf<Map<String, List<LessonNote>>>(emptyMap())
    var done by mutableStateOf<Set<Long>>(emptySet())
    private var doneLoaded = false

    fun groupKey(c: Context): String = Store.group(c).ifBlank { "all" }

    /** Одна и та же пара у всех участников даёт один и тот же ключ. */
    fun keyFor(l: Lesson): String = "${l.start}|${l.title}"

    fun forLesson(l: Lesson): List<LessonNote> = byKey[keyFor(l)].orEmpty()

    private fun sp(c: Context) = c.applicationContext.getSharedPreferences("lesson_notes", Context.MODE_PRIVATE)

    private fun loadDone(c: Context) {
        if (doneLoaded) return
        doneLoaded = true
        done = (sp(c).getString("done", "") ?: "").split(',').mapNotNull { it.toLongOrNull() }.toSet()
    }

    fun toggleDone(c: Context, id: Long) {
        loadDone(c)
        done = if (id in done) done - id else done + id
        sp(c).edit().putString("done", done.joinToString(",")).apply()
        Notify.scheduleHomework(c)
    }

    fun isDone(c: Context, id: Long): Boolean {
        loadDone(c)
        return id in done
    }

    /** ДЗ со сроком, сохранённое на телефоне: по нему приходят напоминания, даже когда приложение закрыто. */
    data class HwItem(val id: Long, val due: LocalDate, val title: String, val body: String)

    fun persistHomework(c: Context) {
        val today = LocalDate.now()
        val arr = JSONArray()
        byKey.values.flatten().filter { it.kind == "homework" && it.dueDate.isNotBlank() }.forEach { n ->
            val due = runCatching { LocalDate.parse(n.dueDate) }.getOrNull() ?: return@forEach
            if (due.isBefore(today)) return@forEach
            arr.put(
                JSONObject().put("id", n.id).put("due", n.dueDate)
                    .put("title", n.lessonKey.substringAfter('|')).put("body", n.body)
            )
        }
        sp(c).edit().putString("hw", arr.toString()).apply()
    }

    fun savedHomework(c: Context): List<HwItem> = runCatching {
        val arr = JSONArray(sp(c).getString("hw", "[]") ?: "[]")
        (0 until arr.length()).mapNotNull { i ->
            val o = arr.getJSONObject(i)
            val d = runCatching { LocalDate.parse(o.getString("due")) }.getOrNull() ?: return@mapNotNull null
            HwItem(o.getLong("id"), d, o.optString("title"), o.optString("body"))
        }
    }.getOrDefault(emptyList())

    /** Заметки на ближайшие недели (для строк расписания). Вызывать не из главного потока не нужно: внутри свой поток. */
    suspend fun refresh(c: Context) {
        loadDone(c)
        val today = LocalDate.now()
        val from = today.minusDays(7)
        val to = today.plusDays(28)
        withContext(Dispatchers.IO) { Api.Notes.fetchRange(c, groupKey(c), from, to) }.onSuccess { list ->
            val fresh = list.groupBy { it.lessonKey }
            // ключи вне окна (например, подгруженные вручную) оставляем как есть
            val outside = byKey.filterKeys { k ->
                val d = runCatching { LocalDate.parse(k.take(10)) }.getOrNull()
                d != null && (d.isBefore(from) || d.isAfter(to))
            }
            byKey = outside + fresh
            persistHomework(c)
            Notify.scheduleHomework(c)
        }
    }

    /** Подгружает заметки к конкретной паре (на случай, если она вне ближайших недель). */
    suspend fun loadLesson(c: Context, l: Lesson) {
        loadDone(c)
        val key = keyFor(l)
        withContext(Dispatchers.IO) { Api.Notes.fetchLesson(c, groupKey(c), key) }.onSuccess { list ->
            byKey = if (list.isEmpty()) byKey - key else byKey + (key to list)
            persistHomework(c)
            Notify.scheduleHomework(c)
        }
    }
}

private val noteTimeFmt: DateTimeFormatter = DateTimeFormatter.ofPattern("d MMM, HH:mm", Locale("ru"))
private val dueFmt: DateTimeFormatter = DateTimeFormatter.ofPattern("d MMMM", Locale("ru"))

private fun noteTime(iso: String): String = runCatching {
    OffsetDateTime.parse(iso).atZoneSameInstant(ZoneId.systemDefault()).format(noteTimeFmt)
}.getOrDefault("")

@Composable
private fun NoteRow(n: LessonNote, mine: Boolean, onDelete: () -> Unit) {
    val ctx = LocalContext.current
    val homework = n.kind == "homework"
    val isDone = homework && n.id in LessonNotes.done
    Row(Modifier.fillMaxWidth().padding(vertical = 4.dp), verticalAlignment = Alignment.Top) {
        if (homework) {
            Checkbox(checked = isDone, onCheckedChange = { LessonNotes.toggleDone(ctx, n.id) })
        } else {
            Text("📝", fontSize = 18.sp, modifier = Modifier.padding(start = 12.dp, end = 12.dp, top = 8.dp))
        }
        Column(Modifier.weight(1f).padding(top = 6.dp)) {
            Text(
                if (homework) "🏠 Домашнее задание" else "📝 Заметка",
                fontSize = 11.sp, fontWeight = FontWeight.Bold,
                color = if (homework) Color(0xFFE08A00) else Color.Gray
            )
            Text(
                n.body, fontSize = 15.sp,
                textDecoration = if (isDone) TextDecoration.LineThrough else TextDecoration.None,
                color = if (isDone) Color.Gray else Color.Unspecified
            )
            if (homework && n.dueDate.isNotBlank()) {
                val d = runCatching { LocalDate.parse(n.dueDate) }.getOrNull()
                if (d != null) {
                    val days = java.time.temporal.ChronoUnit.DAYS.between(LocalDate.now(), d)
                    val label = when {
                        days < 0 -> "просрочено · " + d.format(dueFmt)
                        days == 0L -> "сдать сегодня"
                        days == 1L -> "сдать завтра"
                        else -> "срок: " + d.format(dueFmt)
                    }
                    Text(
                        "⏰ $label", fontSize = 12.sp, fontWeight = FontWeight.SemiBold,
                        color = when {
                            isDone -> Color.Gray
                            days <= 0 -> Color(0xFFD32F2F)
                            days == 1L -> Color(0xFFE08A00)
                            else -> Color.Gray
                        }
                    )
                }
            }
            Text(
                n.author.ifBlank { "Кто-то" } + " · " + noteTime(n.createdAt),
                fontSize = 11.sp, color = Color.Gray
            )
        }
        if (mine) {
            Text(
                "✕", fontSize = 16.sp, color = Color.Gray,
                modifier = Modifier.clickable(onClick = onDelete).padding(horizontal = 10.dp, vertical = 6.dp)
            )
        }
    }
}

/** Окно заметок и ДЗ к паре: список, переключатель «ДЗ / заметка» и поле ввода. */
@Composable
internal fun LessonNotesDialog(lesson: Lesson, onDismiss: () -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    val me = Session.user(ctx)
    val notes = LessonNotes.forLesson(lesson)
    var text by remember { mutableStateOf("") }
    var kind by remember { mutableStateOf("homework") }
    var busy by remember { mutableStateOf(false) }
    var error by remember { mutableStateOf("") }
    var dueMode by remember { mutableStateOf(0) } // 0 без срока, 1 к следующей паре, 2 своя дата
    var customDue by remember { mutableStateOf<LocalDate?>(null) }
    val nextDate = remember(lesson) {
        runCatching {
            val from = lesson.start.toLocalDate().plusDays(1)
            lessonsBetween(ctx, from, from.plusDays(60)).firstOrNull { it.title == lesson.title }?.start?.toLocalDate()
        }.getOrNull()
    }

    LaunchedEffect(lesson) { LessonNotes.loadLesson(ctx, lesson) }

    fun add() {
        val body = text.trim()
        if (body.isEmpty() || busy) return
        busy = true
        error = ""
        scope.launch {
            val res = withContext(Dispatchers.IO) {
                Api.Notes.add(
                    ctx, LessonNotes.groupKey(ctx), LessonNotes.keyFor(lesson),
                    lesson.start.toLocalDate(), kind, body, me?.name.orEmpty(),
                    due = if (kind == "homework") when (dueMode) { 1 -> nextDate; 2 -> customDue; else -> null } else null
                )
            }
            res.onSuccess {
                text = ""
                dueMode = 0
                customDue = null
                LessonNotes.loadLesson(ctx, lesson)
            }.onFailure { error = it.message ?: "Не удалось сохранить" }
            busy = false
        }
    }

    fun remove(n: LessonNote) {
        scope.launch {
            withContext(Dispatchers.IO) { Api.Notes.delete(ctx, n.id) }
                .onFailure { error = it.message ?: "Не удалось удалить" }
            LessonNotes.loadLesson(ctx, lesson)
        }
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Column {
                Text(emojiFor(lesson.title) + " " + lesson.title, fontWeight = FontWeight.Bold)
                Text(
                    dayLabel(lesson.start.toLocalDate()) + " · " + lesson.range(),
                    fontSize = 12.sp, color = Color.Gray
                )
            }
        },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                if (notes.isEmpty()) {
                    Text(
                        "Пока ничего нет. Добавьте домашнее задание или заметку: её увидит вся группа.",
                        fontSize = 14.sp, color = Color.Gray, modifier = Modifier.padding(bottom = 8.dp)
                    )
                }
                notes.forEach { n -> NoteRow(n, mine = n.userId == me?.id) { remove(n) } }
                Row(Modifier.padding(top = 10.dp), verticalAlignment = Alignment.CenterVertically) {
                    KindPill("🏠 ДЗ", kind == "homework") { kind = "homework" }
                    Spacer(Modifier.width(8.dp))
                    KindPill("📝 Заметка", kind == "note") { kind = "note" }
                }
                if (kind == "homework") {
                    Text("Срок сдачи", fontSize = 12.sp, color = Color.Gray, modifier = Modifier.padding(top = 10.dp, bottom = 4.dp))
                    Row(
                        Modifier.horizontalScroll(rememberScrollState()),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        KindPill("Без срока", dueMode == 0) { dueMode = 0 }
                        if (nextDate != null) {
                            Spacer(Modifier.width(8.dp))
                            KindPill("К следующей паре", dueMode == 1) { dueMode = 1 }
                        }
                        Spacer(Modifier.width(8.dp))
                        KindPill(
                            if (dueMode == 2 && customDue != null) "📅 " + customDue!!.format(dueFmt) else "📅 Дата…",
                            dueMode == 2
                        ) {
                            val init = customDue ?: lesson.start.toLocalDate().plusDays(1)
                            android.app.DatePickerDialog(
                                ctx,
                                { _, y, m, d ->
                                    customDue = LocalDate.of(y, m + 1, d)
                                    dueMode = 2
                                },
                                init.year, init.monthValue - 1, init.dayOfMonth
                            ).show()
                        }
                    }
                    if (dueMode == 1 && nextDate != null) {
                        Text(
                            "Срок: " + nextDate.format(dueFmt), fontSize = 12.sp, color = Color.Gray,
                            modifier = Modifier.padding(top = 4.dp)
                        )
                    }
                }
                OutlinedTextField(
                    value = text,
                    onValueChange = { if (it.length <= 1000) text = it },
                    label = { Text(if (kind == "homework") "Что задали" else "Заметка") },
                    minLines = 2,
                    maxLines = 5,
                    modifier = Modifier.fillMaxWidth().padding(top = 8.dp)
                )
                if (error.isNotEmpty()) {
                    Text(error, fontSize = 13.sp, color = Color(0xFFD32F2F), modifier = Modifier.padding(top = 6.dp))
                }
            }
        },
        confirmButton = {
            TextButton(enabled = text.isNotBlank() && !busy, onClick = { add() }) { Text("Добавить") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Закрыть") } }
    )
}

@Composable
private fun KindPill(label: String, selected: Boolean, onClick: () -> Unit) {
    Text(
        label,
        fontSize = 13.sp,
        fontWeight = if (selected) FontWeight.Bold else FontWeight.Normal,
        color = if (selected) Color.White else Color.Gray,
        modifier = Modifier
            .clip(RoundedCornerShape(50))
            .background(if (selected) Color(0xFF6A5CF0) else Color(0x22888888))
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 6.dp)
    )
}

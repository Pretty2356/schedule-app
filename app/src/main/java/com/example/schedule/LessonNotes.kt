package com.example.schedule

import android.content.Context
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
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
    val createdAt: String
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
    }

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
        }
    }

    /** Подгружает заметки к конкретной паре (на случай, если она вне ближайших недель). */
    suspend fun loadLesson(c: Context, l: Lesson) {
        loadDone(c)
        val key = keyFor(l)
        withContext(Dispatchers.IO) { Api.Notes.fetchLesson(c, groupKey(c), key) }.onSuccess { list ->
            byKey = if (list.isEmpty()) byKey - key else byKey + (key to list)
        }
    }
}

private val noteTimeFmt: DateTimeFormatter = DateTimeFormatter.ofPattern("d MMM, HH:mm", Locale("ru"))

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
                    lesson.start.toLocalDate(), kind, body, me?.name.orEmpty()
                )
            }
            res.onSuccess {
                text = ""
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

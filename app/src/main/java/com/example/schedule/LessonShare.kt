package com.example.schedule

import android.widget.Toast
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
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
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale

/** Запрос «отправить эту пару в чат» из расписания (его показывает App). */
object LessonShare {
    var request by mutableStateOf<Lesson?>(null)
}

private val longDay: DateTimeFormatter = DateTimeFormatter.ofPattern("EEEE, d MMMM", Locale("ru"))

/** Текст карточки пары. Читается и без оформления: в уведомлениях, при копировании и пересылке. */
fun lessonCardText(l: Lesson): String {
    val d = l.details()
    val day = l.start.toLocalDate().format(longDay).replaceFirstChar { it.uppercase() }
    val lines = mutableListOf(
        emojiFor(l.title) + " " + l.title,
        "🕒 $day · ${l.range()}"
    )
    if (d.room.isNotBlank()) lines += "📍 каб. ${d.room}"
    if (d.teacher.isNotBlank()) lines += "👤 ${d.teacher}"
    return lines.joinToString("\n")
}

/** Карточка пары внутри пузырька сообщения. Строки «↪ Переслано…» показываются над карточкой. */
@Composable
internal fun LessonCardBubble(body: String) {
    val accent = Settings.accentPair()
    val lines = body.split("\n")
    val head = lines.takeWhile { it.startsWith("↪") }
    val rest = lines.drop(head.size)
    val title = rest.firstOrNull().orEmpty()
    val details = rest.drop(1)
    Column(Modifier.width(230.dp)) {
        head.forEach {
            Text(
                it, fontSize = 11.sp, color = Color.White.copy(alpha = 0.65f),
                modifier = Modifier.padding(bottom = 4.dp)
            )
        }
        Row(
            Modifier
                .fillMaxWidth()
                .height(IntrinsicSize.Min)
                .clip(RoundedCornerShape(14.dp))
                .background(Color.Black.copy(alpha = 0.22f))
        ) {
            Box(Modifier.width(4.dp).fillMaxHeight().background(accent.a))
            Column(Modifier.padding(10.dp)) {
                Text(title, fontSize = 15.sp, fontWeight = FontWeight.Bold)
                details.forEach {
                    Text(
                        it, fontSize = 13.sp, color = Color.White.copy(alpha = 0.88f),
                        modifier = Modifier.padding(top = 3.dp)
                    )
                }
            }
        }
    }
}

@Composable
private fun PickRow(onClick: () -> Unit, content: @Composable RowScope.() -> Unit) {
    Row(
        Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 6.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) { content() }
}

/** Выбор пары из расписания (ближайшие две недели) — для отправки из чата. */
@Composable
internal fun LessonPickerDialog(onPick: (Lesson) -> Unit, onDismiss: () -> Unit) {
    val ctx = LocalContext.current
    val byDay = remember {
        val today = LocalDate.now()
        lessonsBetween(ctx, today, today.plusDays(13)).groupBy { it.start.toLocalDate() }
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Пара из расписания") },
        text = {
            if (byDay.isEmpty()) {
                Text(
                    if (!hasSchedule(ctx)) "Сначала добавьте расписание: «Ещё → Источник»."
                    else "В ближайшие две недели пар нет."
                )
            } else {
                Column(Modifier.verticalScroll(rememberScrollState())) {
                    byDay.forEach { (day, list) ->
                        Text(
                            dayLabel(day), fontSize = 13.sp, fontWeight = FontWeight.Bold,
                            color = Color.Gray, modifier = Modifier.padding(top = 8.dp, bottom = 2.dp)
                        )
                        list.forEach { l ->
                            PickRow(onClick = { onPick(l) }) {
                                Text(
                                    l.start.format(timeFmt), fontWeight = FontWeight.Bold,
                                    fontSize = 14.sp, modifier = Modifier.width(52.dp)
                                )
                                Text(emojiFor(l.title), fontSize = 18.sp, modifier = Modifier.padding(end = 8.dp))
                                Text(l.title, fontSize = 15.sp, modifier = Modifier.weight(1f))
                            }
                        }
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Отмена") } }
    )
}

/** Выбор комнаты для отправки пары из расписания. */
@Composable
internal fun LessonSendDialog(lesson: Lesson, onDismiss: () -> Unit) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var sending by remember { mutableStateOf(false) }
    val rooms = Rooms.list(ctx)
    AlertDialog(
        onDismissRequest = { if (!sending) onDismiss() },
        title = { Text("Отправить в чат") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                Text(
                    lessonCardText(lesson), fontSize = 13.sp, color = Color.Gray,
                    modifier = Modifier.padding(bottom = 8.dp)
                )
                rooms.forEach { r ->
                    PickRow(onClick = {
                        if (!sending) {
                            sending = true
                            scope.launch {
                                val me = Session.user(ctx)
                                val res = withContext(Dispatchers.IO) {
                                    Api.sendMessage(
                                        ctx, r, me?.name ?: "", lessonCardText(lesson),
                                        mediaType = "lesson"
                                    )
                                }
                                Toast.makeText(
                                    ctx,
                                    if (res.isSuccess) "Отправлено: " + Rooms.title(r)
                                    else (res.exceptionOrNull()?.message ?: "Не удалось отправить"),
                                    Toast.LENGTH_SHORT
                                ).show()
                                onDismiss()
                            }
                        }
                    }) {
                        Text(Rooms.title(r), fontSize = 16.sp)
                    }
                }
            }
        },
        confirmButton = { TextButton(onClick = { if (!sending) onDismiss() }) { Text("Отмена") } }
    )
}

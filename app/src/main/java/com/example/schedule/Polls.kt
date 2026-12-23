package com.example.schedule

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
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
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** Опрос с результатами. counts[i] — сколько человек выбрали вариант i, voters — сколько всего проголосовало. */
data class PollData(
    val id: Long,
    val question: String,
    val options: List<String>,
    val multi: Boolean,
    val counts: List<Int>,
    val voters: Int,
    val mine: Set<Int>
)

/** Опрос внутри пузырька сообщения: варианты как кнопки с полосой результата. */
@Composable
internal fun PollBubble(m: Msg, poll: PollData?, onVote: (Int) -> Unit) {
    val accent = Settings.accentPair()
    Column(Modifier.width(240.dp).padding(vertical = 4.dp)) {
        Text(
            "📊 " + (poll?.question ?: m.body.removePrefix("📊 ")),
            fontSize = 15.sp,
            fontWeight = FontWeight.Bold
        )
        Text(
            if (poll?.multi == true) "Можно выбрать несколько вариантов" else "Один вариант ответа",
            fontSize = 11.sp,
            color = Color.White.copy(alpha = 0.65f),
            modifier = Modifier.padding(top = 2.dp)
        )
        if (poll == null) {
            Text(
                "Загрузка…",
                fontSize = 13.sp,
                color = Color.White.copy(alpha = 0.65f),
                modifier = Modifier.padding(top = 8.dp)
            )
        } else {
            poll.options.forEachIndexed { i, option ->
                val count = poll.counts.getOrElse(i) { 0 }
                val fraction = if (poll.voters > 0) count.toFloat() / poll.voters else 0f
                val selected = i in poll.mine
                val shape = RoundedCornerShape(12.dp)
                Box(
                    Modifier
                        .padding(top = 6.dp)
                        .fillMaxWidth()
                        .clip(shape)
                        .background(Color.White.copy(alpha = 0.10f))
                        .border(
                            if (selected) 2.dp else 1.dp,
                            if (selected) Color.White else Color.White.copy(alpha = 0.25f),
                            shape
                        )
                        .clickable { onVote(i) }
                ) {
                    Box(Modifier.matchParentSize()) {
                        Box(
                            Modifier
                                .fillMaxWidth(fraction)
                                .fillMaxHeight()
                                .background(accent.a.copy(alpha = 0.45f))
                        )
                    }
                    Row(
                        Modifier.fillMaxWidth().padding(horizontal = 10.dp, vertical = 8.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        Text(
                            (if (selected) "✓ " else "") + option,
                            fontSize = 14.sp,
                            modifier = Modifier.weight(1f)
                        )
                        Text(
                            count.toString(),
                            fontSize = 13.sp,
                            fontWeight = FontWeight.Bold,
                            modifier = Modifier.padding(start = 8.dp)
                        )
                    }
                }
            }
            Text(
                "Проголосовало: ${poll.voters}",
                fontSize = 11.sp,
                color = Color.White.copy(alpha = 0.65f),
                modifier = Modifier.padding(top = 6.dp)
            )
        }
    }
}

/** Диалог создания опроса: вопрос, от 2 до 6 вариантов, «несколько ответов». */
@Composable
internal fun PollCreateDialog(
    onDismiss: () -> Unit,
    onCreate: (String, List<String>, Boolean) -> Unit
) {
    var question by remember { mutableStateOf("") }
    val options = remember { mutableStateListOf("", "") }
    var multi by remember { mutableStateOf(false) }
    val clean = options.map { it.trim() }.filter { it.isNotEmpty() }
    val valid = question.isNotBlank() && clean.size >= 2

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Новый опрос") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState())) {
                OutlinedTextField(
                    value = question,
                    onValueChange = { if (it.length <= 200) question = it },
                    label = { Text("Вопрос") },
                    modifier = Modifier.fillMaxWidth()
                )
                options.forEachIndexed { i, value ->
                    OutlinedTextField(
                        value = value,
                        onValueChange = { if (it.length <= 80) options[i] = it },
                        label = { Text("Вариант ${i + 1}") },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth().padding(top = 8.dp)
                    )
                }
                if (options.size < 6) {
                    TextButton(onClick = { options.add("") }) { Text("＋ Добавить вариант") }
                }
                Row(
                    Modifier.fillMaxWidth().clickable { multi = !multi },
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Checkbox(checked = multi, onCheckedChange = { multi = it })
                    Text("Можно выбрать несколько")
                }
            }
        },
        confirmButton = {
            TextButton(enabled = valid, onClick = { onCreate(question.trim(), clean, multi) }) {
                Text("Создать")
            }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Отмена") } }
    )
}

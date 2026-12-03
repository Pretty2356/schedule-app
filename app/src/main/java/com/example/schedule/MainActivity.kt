package com.example.schedule

import android.appwidget.AppWidgetManager
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.time.format.DateTimeFormatter

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        val shared = if (intent?.action == Intent.ACTION_SEND)
            intent.getStringExtra(Intent.EXTRA_TEXT)?.trim() else null
        setContent {
            MaterialTheme {
                Surface(Modifier.fillMaxSize()) { Screen(shared) }
            }
        }
    }
}

private fun loadLessons(c: Context): Map<LocalDate, List<Lesson>> {
    if (!hasSchedule(c)) return emptyMap()
    val today = LocalDate.now()
    return lessonsBetween(c, today, today.plusDays(13)).groupBy { it.start.toLocalDate() }
}

private fun pinWidget(c: Context): Boolean {
    val m = AppWidgetManager.getInstance(c)
    if (!m.isRequestPinAppWidgetSupported) return false
    m.requestPinAppWidget(ComponentName(c, ScheduleWidget::class.java), null, null)
    return true
}

@Composable
private fun Screen(shared: String?) {
    val ctx = LocalContext.current
    val scope = rememberCoroutineScope()
    var url by remember { mutableStateOf(shared ?: Store.url(ctx)) }
    var status by remember { mutableStateOf("") }
    var lessons by remember { mutableStateOf(loadLessons(ctx)) }
    var groups by remember { mutableStateOf(availableGroups(ctx)) }
    var group by remember { mutableStateOf(Store.group(ctx)) }
    val current = if (group in groups) group else groups.firstOrNull() ?: ""
    val tf = remember { DateTimeFormatter.ofPattern("HH:mm") }

    Column(Modifier.fillMaxSize().safeDrawingPadding().padding(16.dp)) {
        Text("Расписание", style = MaterialTheme.typography.headlineMedium)

        OutlinedTextField(
            value = url,
            onValueChange = { url = it },
            label = { Text("Ссылка: календарь .ics или таблица Google") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth().padding(top = 12.dp)
        )

        Row(Modifier.padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            Button(onClick = {
                scope.launch {
                    status = "Загрузка…"
                    val r = refreshSchedule(ctx, url)
                    r.onSuccess { n ->
                        status = "Готово. Занятий на ближайшие 30 дней: $n"
                        groups = availableGroups(ctx)
                        lessons = loadLessons(ctx)
                        schedulePeriodicRefresh(ctx)
                    }.onFailure { status = "Ошибка: ${it.message}" }
                }
            }) { Text("Загрузить") }

            OutlinedButton(onClick = {
                status = if (pinWidget(ctx)) "Подтвердите добавление виджета"
                else "Долгое нажатие на рабочем столе → Виджеты → Расписание"
            }) { Text("Добавить виджет") }
        }

        if (status.isNotEmpty()) Text(status, Modifier.padding(top = 8.dp), style = MaterialTheme.typography.bodySmall)

        LazyColumn(Modifier.padding(top = 12.dp)) {
            if (groups.isNotEmpty()) {
                item {
                    Text("Ваша группа", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
                }
                items(groups) { g ->
                    Row(
                        Modifier.fillMaxWidth().clickable {
                            Store.setGroup(ctx, g)
                            group = g
                            lessons = loadLessons(ctx)
                            updateWidgets(ctx)
                        }.padding(vertical = 6.dp),
                        verticalAlignment = Alignment.CenterVertically
                    ) {
                        RadioButton(selected = g == current, onClick = null)
                        Text(g, Modifier.padding(start = 8.dp))
                    }
                }
            }
            lessons.forEach { (day, list) ->
                item {
                    Text(
                        dayLabel(day),
                        Modifier.padding(top = 12.dp, bottom = 4.dp),
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold
                    )
                }
                items(list) { l ->
                    Column(Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
                        Text("${l.start.format(tf)}–${l.end.format(tf)}  ${l.title}")
                        if (l.place.isNotBlank())
                            Text(l.place, style = MaterialTheme.typography.bodySmall)
                    }
                }
            }
        }
    }
}

package com.example.schedule

import android.appwidget.AppWidgetManager
import android.content.ComponentName
import android.content.Context
import androidx.work.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.net.HttpURLConnection
import java.net.URL
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale
import java.util.concurrent.TimeUnit

object Store {
    private fun p(c: Context) = c.getSharedPreferences("schedule", Context.MODE_PRIVATE)
    fun url(c: Context): String = p(c).getString("url", "") ?: ""
    fun ics(c: Context): String = p(c).getString("ics", "") ?: ""
    fun save(c: Context, url: String, ics: String) {
        p(c).edit().putString("url", url).putString("ics", ics).apply()
    }
}

/** Скачивает .ics по ссылке (webcal:// тоже поддерживается), сохраняет и обновляет виджеты. */
suspend fun refreshSchedule(c: Context, rawUrl: String): Result<Int> = withContext(Dispatchers.IO) {
    runCatching {
        val link = rawUrl.trim().replace(Regex("^webcals?", RegexOption.IGNORE_CASE), "https")
        val conn = URL(link).openConnection() as HttpURLConnection
        conn.connectTimeout = 15000
        conn.readTimeout = 20000
        conn.instanceFollowRedirects = true
        val text = conn.inputStream.bufferedReader().use { it.readText() }
        require(text.contains("BEGIN:VCALENDAR")) { "По ссылке не найден календарь (.ics)" }
        Store.save(c, rawUrl.trim(), text)
        updateWidgets(c)
        val today = LocalDate.now()
        parseIcs(text, today, today.plusDays(30)).size
    }
}

fun updateWidgets(c: Context) {
    val m = AppWidgetManager.getInstance(c)
    val ids = m.getAppWidgetIds(ComponentName(c, ScheduleWidget::class.java))
    if (ids.isNotEmpty()) ScheduleWidget.render(c, m, ids)
}

/** Ближайший день с ещё не закончившимися занятиями и список этих занятий. */
fun nextLessons(c: Context): Pair<LocalDate?, List<Lesson>> {
    val ics = Store.ics(c)
    if (ics.isEmpty()) return null to emptyList()
    val now = LocalDateTime.now()
    val all = parseIcs(ics, now.toLocalDate(), now.toLocalDate().plusDays(14))
        .filter { it.end.isAfter(now) }
    val day = all.firstOrNull()?.start?.toLocalDate() ?: return null to emptyList()
    return day to all.filter { it.start.toLocalDate() == day }
}

fun dayLabel(d: LocalDate): String {
    val t = LocalDate.now()
    val full = d.format(DateTimeFormatter.ofPattern("EEEE, d MMMM", Locale("ru")))
    return when (d) {
        t -> "Сегодня, $full"
        t.plusDays(1) -> "Завтра, $full"
        else -> full.replaceFirstChar { it.uppercase() }
    }
}

fun schedulePeriodicRefresh(c: Context) {
    val req = PeriodicWorkRequestBuilder<RefreshWorker>(6, TimeUnit.HOURS)
        .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
        .build()
    WorkManager.getInstance(c)
        .enqueueUniquePeriodicWork("refresh", ExistingPeriodicWorkPolicy.UPDATE, req)
}

class RefreshWorker(ctx: Context, params: WorkerParameters) : CoroutineWorker(ctx, params) {
    override suspend fun doWork(): Result {
        val url = Store.url(applicationContext)
        if (url.isEmpty()) return Result.success()
        val r = refreshSchedule(applicationContext, url)
        return if (r.isSuccess) Result.success() else Result.retry()
    }
}

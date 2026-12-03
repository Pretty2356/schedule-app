package com.example.schedule

import android.appwidget.AppWidgetManager
import android.content.ComponentName
import android.content.Context
import androidx.work.*
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.net.HttpURLConnection
import java.net.URL
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.format.DateTimeFormatter
import java.util.Locale
import java.util.concurrent.TimeUnit

object Store {
    private fun p(c: Context) = c.getSharedPreferences("schedule", Context.MODE_PRIVATE)
    private fun f(c: Context) = File(c.filesDir, "schedule.dat")
    fun url(c: Context): String = p(c).getString("url", "") ?: ""
    fun kind(c: Context): String = p(c).getString("kind", "") ?: ""   // "ics" или "sheet"
    fun group(c: Context): String = p(c).getString("group", "") ?: ""
    fun setGroup(c: Context, g: String) { p(c).edit().putString("group", g).apply() }
    fun data(c: Context): String = runCatching { f(c).readText() }.getOrDefault("")
    fun save(c: Context, url: String, kind: String, data: String) {
        f(c).writeText(data)
        p(c).edit().putString("url", url).putString("kind", kind).apply()
    }
}

fun hasSchedule(c: Context): Boolean = Store.kind(c).isNotEmpty() && Store.data(c).isNotBlank()

fun lessonsBetween(c: Context, from: LocalDate, to: LocalDate): List<Lesson> {
    if (!hasSchedule(c)) return emptyList()
    val data = Store.data(c)
    return if (Store.kind(c) == "sheet") parseSheet(data, Store.group(c), from, to)
    else parseIcs(data, from, to)
}

fun availableGroups(c: Context): List<String> =
    if (Store.kind(c) == "sheet") sheetGroups(Store.data(c)) else emptyList()

private fun normalizeUrl(raw: String): String {
    var link = raw.trim().replace(Regex("^webcals?", RegexOption.IGNORE_CASE), "https")
    // Обычная ссылка на таблицу (…/d/ID/edit) -> страница для просмотра
    val m = Regex("docs\\.google\\.com/spreadsheets/d/([A-Za-z0-9_-]{20,})/(?:edit|view|htmlview)").find(link)
    if (m != null && !link.contains("/d/e/")) {
        val gid = Regex("gid=(\\d+)").find(link)?.groupValues?.get(1)
        link = "https://docs.google.com/spreadsheets/d/${m.groupValues[1]}/htmlview" +
            (if (gid != null) "?gid=$gid" else "")
    }
    return link
}

/** Скачивает расписание: .ics-календарь или Google Таблицу (опубликованную как веб-страница). */
suspend fun refreshSchedule(c: Context, rawUrl: String): Result<Int> = withContext(Dispatchers.IO) {
    runCatching {
        val conn = URL(normalizeUrl(rawUrl)).openConnection() as HttpURLConnection
        conn.connectTimeout = 15000
        conn.readTimeout = 30000
        conn.instanceFollowRedirects = true
        conn.setRequestProperty("User-Agent", "Mozilla/5.0 (Linux; Android 13) Schedule/1.0")
        val text = conn.inputStream.bufferedReader().use { it.readText() }
        if (text.contains("BEGIN:VCALENDAR")) {
            Store.save(c, rawUrl.trim(), "ics", text)
        } else {
            val table = extractSheetTable(text)
                ?: error("Не нашёл расписание по ссылке. Для Google Таблицы: Файл → Поделиться → Опубликовать в интернете → «Веб-страница»")
            Store.save(c, rawUrl.trim(), "sheet", table)
        }
        updateWidgets(c)
        val today = LocalDate.now()
        lessonsBetween(c, today, today.plusDays(30)).size
    }
}

fun updateWidgets(c: Context) {
    val m = AppWidgetManager.getInstance(c)
    val ids = m.getAppWidgetIds(ComponentName(c, ScheduleWidget::class.java))
    if (ids.isNotEmpty()) ScheduleWidget.render(c, m, ids)
}

/** Ближайший день с ещё не закончившимися занятиями и список этих занятий. */
fun nextLessons(c: Context): Pair<LocalDate?, List<Lesson>> {
    if (!hasSchedule(c)) return null to emptyList()
    val now = LocalDateTime.now()
    val all = lessonsBetween(c, now.toLocalDate(), now.toLocalDate().plusDays(14))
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

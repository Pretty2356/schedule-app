package com.example.schedule

import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.Context
import android.content.Intent
import android.view.View
import android.widget.RemoteViews
import java.time.format.DateTimeFormatter

class ScheduleWidget : AppWidgetProvider() {

    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) {
        render(context, manager, ids)
    }

    companion object {
        private val lineIds = intArrayOf(R.id.line1, R.id.line2, R.id.line3, R.id.line4, R.id.line5)
        private val tf = DateTimeFormatter.ofPattern("HH:mm")

        fun render(c: Context, m: AppWidgetManager, ids: IntArray) {
            val noSchedule = Store.ics(c).isEmpty()
            val (day, list) = nextLessons(c)
            val pi = PendingIntent.getActivity(
                c, 0, Intent(c, MainActivity::class.java),
                PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
            )
            val lines: List<String> = when {
                noSchedule -> listOf("Откройте приложение и вставьте ссылку")
                day == null -> listOf("Ближайшие 2 недели занятий нет")
                else -> {
                    val shown = if (list.size > 5) list.take(4) else list
                    val rows = shown.map {
                        "${it.start.format(tf)}–${it.end.format(tf)}  ${it.title}" +
                            if (it.place.isNotBlank()) " · ${it.place}" else ""
                    }
                    if (list.size > 5) rows + "…и ещё ${list.size - 4}" else rows
                }
            }
            val title = when {
                noSchedule -> "Расписание не загружено"
                day == null -> "Расписание"
                else -> dayLabel(day)
            }
            for (id in ids) {
                val v = RemoteViews(c.packageName, R.layout.widget_schedule)
                v.setTextViewText(R.id.title, title)
                lineIds.forEachIndexed { i, lid ->
                    val t = lines.getOrNull(i)
                    if (t == null) {
                        v.setViewVisibility(lid, View.GONE)
                    } else {
                        v.setViewVisibility(lid, View.VISIBLE)
                        v.setTextViewText(lid, t)
                    }
                }
                v.setOnClickPendingIntent(R.id.root, pi)
                m.updateAppWidget(id, v)
            }
        }
    }
}

package com.example.schedule

import android.app.AlarmManager
import android.app.PendingIntent
import android.appwidget.AppWidgetManager
import android.appwidget.AppWidgetProvider
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.view.View
import android.widget.RemoteViews
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId

open class BaseWidget : AppWidgetProvider() {
    override fun onUpdate(context: Context, manager: AppWidgetManager, ids: IntArray) {
        Widgets.updateAll(context)
    }

    override fun onEnabled(context: Context) {
        Widgets.updateAll(context)
    }
}

class SmallWidget : BaseWidget()
class WideWidget : BaseWidget()
class ListWidget : BaseWidget()

/** Срабатывает в момент начала/конца пары, чтобы виджет переключился на следующий урок. */
class TickReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        Widgets.updateAll(context)
    }
}

object Widgets {
    private val bg = intArrayOf(
        R.drawable.widget_bg_0, R.drawable.widget_bg_1, R.drawable.widget_bg_2,
        R.drawable.widget_bg_3, R.drawable.widget_bg_4, R.drawable.widget_bg_5
    )

    private class State(val has: Boolean, val day: LocalDate?, val list: List<Lesson>, val now: LocalDateTime)

    fun updateAll(c: Context) {
        val (day, list) = nextLessons(c)
        val s = State(hasSchedule(c), day, list, LocalDateTime.now())
        val m = AppWidgetManager.getInstance(c)
        val open = PendingIntent.getActivity(
            c, 0, Intent(c, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        push(c, m, SmallWidget::class.java) { small(c, s, open) }
        push(c, m, WideWidget::class.java) { wide(c, s, open) }
        push(c, m, ListWidget::class.java) { list(c, s, open) }
        scheduleTick(c, s)
    }

    private fun push(c: Context, m: AppWidgetManager, cls: Class<*>, build: () -> RemoteViews) {
        val ids = m.getAppWidgetIds(ComponentName(c, cls))
        if (ids.isNotEmpty()) m.updateAppWidget(ids, build())
    }

    private fun scheduleTick(c: Context, s: State) {
        val first = s.list.firstOrNull() ?: return
        val at = if (first.start.isAfter(s.now)) first.start else first.end
        val ms = at.atZone(ZoneId.systemDefault()).toInstant().toEpochMilli() + 1000
        val am = c.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        val pi = PendingIntent.getBroadcast(
            c, 1, Intent(c, TickReceiver::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        am.setAndAllowWhileIdle(AlarmManager.RTC, ms, pi)
    }

    /** Общая часть малого и широкого виджета: «следующий урок». */
    private fun fillNext(v: RemoteViews, s: State, inlineEmoji: Boolean) {
        val f = s.list.firstOrNull()
        val label: String
        val emoji: String
        val title: String
        val room: String
        val time: String
        val day: String
        val bgIdx: Int
        when {
            !s.has -> {
                label = "РАСПИСАНИЕ"; emoji = "🗓"; title = "Не загружено"
                room = ""; time = "—"; day = "Откройте приложение"; bgIdx = 1
            }
            f == null -> {
                label = "РАСПИСАНИЕ"; emoji = "🎉"; title = "Занятий нет"
                room = ""; time = "—"; day = "Ближайшие 2 недели"; bgIdx = 2
            }
            else -> {
                val d = f.details()
                val ongoing = !f.start.isAfter(s.now)
                label = if (ongoing) "СЕЙЧАС" else "СЛЕДУЮЩИЙ УРОК"
                emoji = emojiFor(f.title)
                title = f.title
                room = if (d.room.isNotEmpty()) "каб. ${d.room}" else ""
                time = f.range()
                day = if (ongoing) "Идёт сейчас" else shortDay(f.start.toLocalDate())
                bgIdx = paletteIndex(f.title)
            }
        }
        v.setInt(R.id.root, "setBackgroundResource", bg[bgIdx])
        v.setTextViewText(R.id.label, label)
        if (!inlineEmoji) v.setTextViewText(R.id.icon, emoji)
        v.setTextViewText(R.id.title, if (inlineEmoji) "$emoji $title" else title)
        v.setTextViewText(R.id.room, room)
        v.setViewVisibility(R.id.room, if (room.isEmpty()) View.GONE else View.VISIBLE)
        v.setTextViewText(R.id.time, time)
        v.setTextViewText(R.id.day, day)
    }

    private fun small(c: Context, s: State, open: PendingIntent): RemoteViews {
        val v = RemoteViews(c.packageName, R.layout.widget_small)
        fillNext(v, s, inlineEmoji = true)
        v.setOnClickPendingIntent(R.id.root, open)
        return v
    }

    private fun wide(c: Context, s: State, open: PendingIntent): RemoteViews {
        val v = RemoteViews(c.packageName, R.layout.widget_wide)
        fillNext(v, s, inlineEmoji = false)
        val items = intArrayOf(R.id.item1, R.id.item2, R.id.item3)
        val titles = intArrayOf(R.id.rt1, R.id.rt2, R.id.rt3)
        val subs = intArrayOf(R.id.rs1, R.id.rs2, R.id.rs3)
        val rest = s.list.drop(1)
        for (i in 0..2) {
            val l = rest.getOrNull(i)
            if (l != null) {
                v.setViewVisibility(items[i], View.VISIBLE)
                v.setTextViewText(titles[i], "${emojiFor(l.title)} ${l.title}")
                v.setTextViewText(subs[i], l.subtitle())
                v.setViewVisibility(subs[i], View.VISIBLE)
            } else if (i == 0) {
                v.setViewVisibility(items[i], View.VISIBLE)
                v.setTextViewText(titles[i], if (s.list.isEmpty()) "—" else "Больше пар нет")
                v.setViewVisibility(subs[i], View.GONE)
            } else {
                v.setViewVisibility(items[i], View.GONE)
            }
        }
        v.setOnClickPendingIntent(R.id.root, open)
        return v
    }

    private fun list(c: Context, s: State, open: PendingIntent): RemoteViews {
        val v = RemoteViews(c.packageName, R.layout.widget_list)
        val day = s.day
        v.setTextViewText(
            R.id.title,
            when {
                !s.has -> "Расписание не загружено"
                day == null -> "Ближайшие 2 недели занятий нет"
                else -> shortDay(day)
            }
        )
        val rows = intArrayOf(R.id.row1, R.id.row2, R.id.row3, R.id.row4, R.id.row5, R.id.row6)
        val times = intArrayOf(R.id.lt1, R.id.lt2, R.id.lt3, R.id.lt4, R.id.lt5, R.id.lt6)
        val names = intArrayOf(R.id.ln1, R.id.ln2, R.id.ln3, R.id.ln4, R.id.ln5, R.id.ln6)
        val rooms = intArrayOf(R.id.lr1, R.id.lr2, R.id.lr3, R.id.lr4, R.id.lr5, R.id.lr6)
        val show = if (s.list.size > 6) s.list.take(5) else s.list
        for (i in 0 until 6) {
            val l = show.getOrNull(i)
            when {
                l != null -> {
                    val room = l.details().room
                    v.setViewVisibility(rows[i], View.VISIBLE)
                    v.setTextViewText(times[i], l.range(compact = true))
                    v.setTextViewText(names[i], "${emojiFor(l.title)} ${l.title}")
                    v.setTextViewText(rooms[i], if (room.isNotEmpty()) "каб. $room" else "")
                }
                i == 0 && !s.has -> {
                    v.setViewVisibility(rows[i], View.VISIBLE)
                    v.setTextViewText(times[i], "")
                    v.setTextViewText(names[i], "Откройте приложение и вставьте ссылку")
                    v.setTextViewText(rooms[i], "")
                }
                i == 5 && s.list.size > 6 -> {
                    v.setViewVisibility(rows[i], View.VISIBLE)
                    v.setTextViewText(times[i], "")
                    v.setTextViewText(names[i], "…и ещё ${s.list.size - 5}")
                    v.setTextViewText(rooms[i], "")
                }
                else -> v.setViewVisibility(rows[i], View.GONE)
            }
        }
        v.setOnClickPendingIntent(R.id.root, open)
        return v
    }
}

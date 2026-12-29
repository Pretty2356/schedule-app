package com.example.schedule

import android.Manifest
import android.app.AlarmManager
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.NetworkType
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import java.time.Duration
import java.time.LocalDateTime
import java.time.ZoneId
import java.util.concurrent.TimeUnit

object Notify {
    const val CH_LESSON = "lessons"
    const val CH_CHAT = "chat"
    const val CH_HOMEWORK = "homework"

    fun channels(c: Context) {
        val nm = c.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
        nm.createNotificationChannel(
            NotificationChannel(CH_LESSON, "Напоминания о парах", NotificationManager.IMPORTANCE_HIGH)
        )
        nm.createNotificationChannel(
            NotificationChannel(CH_CHAT, "Сообщения чатов", NotificationManager.IMPORTANCE_DEFAULT)
        )
        nm.createNotificationChannel(
            NotificationChannel(CH_HOMEWORK, "Домашние задания", NotificationManager.IMPORTANCE_DEFAULT)
        )
    }

    /** Один и тот же id на комнату — новое сообщение заменяет предыдущее уведомление. */
    fun chatId(room: String): Int = 2000 + Math.floorMod(room.hashCode(), 900)

    fun cancelChat(c: Context, room: String) {
        NotificationManagerCompat.from(c).cancel(chatId(room))
    }

    fun canPost(c: Context): Boolean =
        Build.VERSION.SDK_INT < 33 ||
            ContextCompat.checkSelfPermission(c, Manifest.permission.POST_NOTIFICATIONS) == PackageManager.PERMISSION_GRANTED

    fun post(c: Context, id: Int, channel: String, title: String, text: String) {
        if (!canPost(c)) return
        channels(c)
        val open = PendingIntent.getActivity(
            c, 0, Intent(c, MainActivity::class.java),
            PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
        )
        val n = NotificationCompat.Builder(c, channel)
            .setSmallIcon(R.drawable.ic_notify)
            .setContentTitle(title)
            .setContentText(text)
            .setStyle(NotificationCompat.BigTextStyle().bigText(text))
            .setContentIntent(open)
            .setAutoCancel(true)
            .build()
        try {
            NotificationManagerCompat.from(c).notify(id, n)
        } catch (e: SecurityException) {
            // нет разрешения на уведомления
        }
    }

    private fun lessonPi(c: Context): PendingIntent = PendingIntent.getBroadcast(
        c, 2, Intent(c, LessonReceiver::class.java),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
    )

    /** Ставит будильник на ближайшее напоминание о паре. */
    fun scheduleLesson(c: Context) {
        Settings.init(c)
        val am = c.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        val pi = lessonPi(c)
        am.cancel(pi)
        val lead = Settings.remind
        if (lead <= 0 || !hasSchedule(c)) return
        val now = LocalDateTime.now()
        val next = lessonsBetween(c, now.toLocalDate(), now.toLocalDate().plusDays(14))
            .firstOrNull { it.start.minusMinutes(lead.toLong()).isAfter(now) } ?: return
        val ms = next.start.minusMinutes(lead.toLong())
            .atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
        am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, ms, pi)
    }

    fun fireLesson(c: Context) {
        Settings.init(c)
        val lead = Settings.remind
        if (lead > 0 && hasSchedule(c)) {
            val now = LocalDateTime.now()
            val prefs = c.getSharedPreferences("notify", Context.MODE_PRIVATE)
            val due = lessonsBetween(c, now.toLocalDate(), now.toLocalDate().plusDays(1)).filter {
                !it.start.minusMinutes(lead.toLong()).isAfter(now.plusMinutes(1)) &&
                    it.start.isAfter(now.minusMinutes(2))
            }
            val l = due.firstOrNull {
                it.start.atZone(ZoneId.systemDefault()).toEpochSecond() != prefs.getLong("last", 0L)
            }
            if (l != null) {
                prefs.edit().putLong("last", l.start.atZone(ZoneId.systemDefault()).toEpochSecond()).apply()
                val mins = Duration.between(now, l.start).toMinutes()
                val d = l.details()
                val whenText = if (mins > 0) "через $mins мин" else "уже идёт"
                post(
                    c, 1001, CH_LESSON,
                    "${emojiFor(l.title)} ${l.title}",
                    "Начало $whenText · ${l.range()}" + if (d.room.isNotEmpty()) " · каб. ${d.room}" else ""
                )
            }
        }
        scheduleLesson(c)
    }

    private fun homeworkPi(c: Context): PendingIntent = PendingIntent.getBroadcast(
        c, 3, Intent(c, HomeworkReceiver::class.java),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT
    )

    /** Ближайшее напоминание о ДЗ: вечером накануне срока (18:00) и утром в день сдачи (08:00). */
    fun scheduleHomework(c: Context) {
        Settings.init(c)
        val am = c.getSystemService(Context.ALARM_SERVICE) as AlarmManager
        val pi = homeworkPi(c)
        am.cancel(pi)
        if (!Settings.homeworkRemind) return
        val now = LocalDateTime.now()
        val next = LessonNotes.savedHomework(c)
            .filter { !LessonNotes.isDone(c, it.id) }
            .flatMap { listOf(it.due.minusDays(1).atTime(18, 0), it.due.atTime(8, 0)) }
            .filter { it.isAfter(now.plusSeconds(30)) }
            .minOrNull() ?: return
        val ms = next.atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
        am.setAndAllowWhileIdle(AlarmManager.RTC_WAKEUP, ms, pi)
    }

    fun fireHomework(c: Context) {
        Settings.init(c)
        if (Settings.homeworkRemind) {
            val now = LocalDateTime.now()
            val today = now.toLocalDate()
            val evening = now.hour >= 12
            val day = if (evening) today.plusDays(1) else today
            val list = LessonNotes.savedHomework(c).filter { it.due == day && !LessonNotes.isDone(c, it.id) }
            if (list.isNotEmpty()) {
                post(
                    c, 1002, CH_HOMEWORK,
                    if (evening) "🏠 ДЗ на завтра: ${list.size}" else "🏠 ДЗ на сегодня: ${list.size}",
                    list.joinToString("\n") { "${it.title}: ${it.body.replace("\n", " ").take(120)}" }
                )
            }
        }
        scheduleHomework(c)
    }

    /** Фоновая проверка новых сообщений (раз в ~15 минут) — только если вошли в аккаунт. */
    fun scheduleChat(c: Context) {
        Settings.init(c)
        val wm = WorkManager.getInstance(c)
        if (Settings.chatNotify && Api.configured() && Session.user(c) != null) {
            val req = PeriodicWorkRequestBuilder<ChatWorker>(15, TimeUnit.MINUTES)
                .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build())
                .build()
            wm.enqueueUniquePeriodicWork("chat", ExistingPeriodicWorkPolicy.UPDATE, req)
        } else {
            wm.cancelUniqueWork("chat")
        }
    }
}

class LessonReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        Notify.fireLesson(context)
    }
}

class HomeworkReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        Notify.fireHomework(context)
    }
}

class BootReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        Notify.scheduleLesson(context)
        Notify.scheduleHomework(context)
        Notify.scheduleChat(context)
        Widgets.updateAll(context)
    }
}

class ChatWorker(ctx: Context, params: WorkerParameters) : CoroutineWorker(ctx, params) {
    override suspend fun doWork(): Result {
        val c = applicationContext
        Settings.init(c)
        if (!Settings.chatNotify || !Api.configured()) return Result.success()
        val me = Session.user(c) ?: return Result.success()
        // сообщения, написанные без сети, уходят в фоне
        Outbox.rooms(c).forEach { runCatching { Outbox.flush(c, it) } }
        for (room in Rooms.list(c)) {
            val seen = Rooms.seen(c, room)
            val list = Api.fetchMessages(c, room, seen).getOrNull() ?: continue
            if (list.isEmpty()) continue
            Rooms.setSeen(c, room, list.last().id)
            if (seen == 0L) continue
            val others = list.filter { it.userId != me.id }
            if (others.isEmpty()) continue
            val last = others.last()
            val prefix = if (others.size > 1) "${others.size} новых · " else ""
            Notify.post(
                c, 2000 + Math.floorMod(room.hashCode(), 900), Notify.CH_CHAT,
                Rooms.title(room), "$prefix${last.name}: ${last.body}"
            )
        }
        return Result.success()
    }
}

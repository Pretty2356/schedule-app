package com.example.schedule

import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.util.Locale

val timeFmt: DateTimeFormatter = DateTimeFormatter.ofPattern("H:mm")

private val roomRe = Regex("(?i)^(?:ауд\\.?|каб\\.?|аудитория|кабинет)?\\s*(\\d{1,4}[A-Za-zА-Яа-я/-]?)$")

class Details(val room: String, val teacher: String, val extra: String)

/** Разбирает «Казачук Т.В., 419, 2 гр.» на преподавателя, кабинет и остальное. */
fun Lesson.details(): Details {
    val tokens = place.split(Regex(",\\s*")).map { it.trim() }.filter { it.isNotEmpty() }
    val idx = tokens.indexOfFirst { roomRe.matches(it) }
    if (idx >= 0) {
        val room = roomRe.find(tokens[idx])!!.groupValues[1]
        return Details(room, tokens.take(idx).joinToString(", "), tokens.drop(idx + 1).joinToString(", "))
    }
    return Details("", tokens.joinToString(", "), "")
}

fun Lesson.range(compact: Boolean = false): String {
    val sep = if (compact) "–" else " – "
    return start.format(timeFmt) + sep + end.format(timeFmt)
}

/** «9:20 · каб. 3» */
fun Lesson.subtitle(): String {
    val d = details()
    return listOfNotNull(
        start.format(timeFmt),
        d.room.ifBlank { null }?.let { "каб. $it" },
        d.extra.ifBlank { null }
    ).joinToString(" · ")
}

fun emojiFor(title: String): String {
    val t = title.lowercase()
    return when {
        "истор" in t -> "🏛"
        "матем" in t || "алгебр" in t || "геометр" in t -> "➗"
        "хим" in t -> "🧪"
        "физкульт" in t || "физическ" in t || "спорт" in t -> "⚽"
        "физик" in t -> "⚛️"
        "информат" in t || "программ" in t -> "💻"
        "литератур" in t -> "📖"
        "русск" in t -> "✍️"
        "англ" in t -> "🇬🇧"
        "иностран" in t || "немец" in t || "француз" in t -> "🌐"
        "общество" in t -> "👥"
        "биолог" in t -> "🧬"
        "географ" in t -> "🌍"
        t == "изо" || "изобраз" in t || "рисов" in t -> "🎨"
        "музык" in t -> "🎵"
        "безопасн" in t || "обж" in t -> "🛡"
        "проект" in t -> "🎯"
        "разговор" in t -> "💬"
        "эконом" in t -> "📈"
        else -> "📚"
    }
}

/** Номер цветовой палитры (0..5) по названию предмета: один предмет — всегда один цвет. */
fun paletteIndex(title: String): Int = Math.floorMod(title.lowercase().hashCode(), 6)

fun shortDay(d: LocalDate): String {
    val t = LocalDate.now()
    return when (d) {
        t -> "Сегодня"
        t.plusDays(1) -> "Завтра"
        else -> d.format(DateTimeFormatter.ofPattern("EEEE, d MMM", Locale("ru")))
            .replaceFirstChar { it.uppercase() }
    }
}

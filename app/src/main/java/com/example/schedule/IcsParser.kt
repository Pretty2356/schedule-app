package com.example.schedule

import java.time.*
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit
import java.time.temporal.TemporalAdjusters

data class Lesson(
    val title: String,
    val start: LocalDateTime,
    val end: LocalDateTime,
    val place: String
)

private class Prop(val params: String, val value: String)

private fun unescape(s: String) =
    s.replace("\\n", " ").replace("\\N", " ").replace("\\,", ",").replace("\\;", ";").replace("\\\\", "\\")

private val dtFmt = DateTimeFormatter.ofPattern("yyyyMMdd'T'HHmmss")

private fun toLocal(p: Prop): LocalDateTime? {
    val v = p.value.trim()
    return try {
        if (v.length == 8) {
            LocalDate.parse(v, DateTimeFormatter.BASIC_ISO_DATE).atStartOfDay()
        } else {
            val ldt = LocalDateTime.parse(v.removeSuffix("Z"), dtFmt)
            val sys = ZoneId.systemDefault()
            when {
                v.endsWith("Z") -> ldt.atZone(ZoneOffset.UTC).withZoneSameInstant(sys).toLocalDateTime()
                p.params.contains("TZID=") -> {
                    val id = p.params.substringAfter("TZID=").substringBefore(';').trim('"')
                    val z = runCatching { ZoneId.of(id) }.getOrDefault(sys)
                    ldt.atZone(z).withZoneSameInstant(sys).toLocalDateTime()
                }
                else -> ldt
            }
        }
    } catch (e: Exception) {
        null
    }
}

private fun dowOf(s: String): DayOfWeek? = when (s.uppercase()) {
    "MO" -> DayOfWeek.MONDAY
    "TU" -> DayOfWeek.TUESDAY
    "WE" -> DayOfWeek.WEDNESDAY
    "TH" -> DayOfWeek.THURSDAY
    "FR" -> DayOfWeek.FRIDAY
    "SA" -> DayOfWeek.SATURDAY
    "SU" -> DayOfWeek.SUNDAY
    else -> null
}

/** Разбирает .ics и возвращает занятия в диапазоне дат [from; to], с раскрытием повторов (DAILY/WEEKLY). */
fun parseIcs(text: String, from: LocalDate, to: LocalDate): List<Lesson> {
    val lines = text.replace("\r\n", "\n").replace("\r", "\n")
        .replace(Regex("\n[ \t]"), "").split("\n")
    val out = mutableListOf<Lesson>()
    var cur: MutableMap<String, MutableList<Prop>>? = null
    for (line in lines) {
        when {
            line.trim() == "BEGIN:VEVENT" -> cur = mutableMapOf()
            line.trim() == "END:VEVENT" -> {
                val c = cur
                if (c != null) expand(c, from, to, out)
                cur = null
            }
            else -> {
                val c = cur
                val i = line.indexOf(':')
                if (c != null && i > 0) {
                    val head = line.substring(0, i)
                    val name = head.substringBefore(';').uppercase()
                    val params = head.substringAfter(';', "")
                    c.getOrPut(name) { mutableListOf() }.add(Prop(params, line.substring(i + 1)))
                }
            }
        }
    }
    return out.sortedBy { it.start }
}

private fun expand(e: Map<String, List<Prop>>, from: LocalDate, to: LocalDate, out: MutableList<Lesson>) {
    val s = e["DTSTART"]?.firstOrNull()?.let { toLocal(it) } ?: return
    val en = e["DTEND"]?.firstOrNull()?.let { toLocal(it) } ?: s.plusHours(1)
    val dur = Duration.between(s, en)
    val title = unescape(e["SUMMARY"]?.firstOrNull()?.value ?: "Без названия")
    val place = unescape(e["LOCATION"]?.firstOrNull()?.value ?: "")
    val ex = e["EXDATE"].orEmpty()
        .flatMap { it.value.split(',') }
        .map { it.trim().take(8) }
        .filter { it.length == 8 }
        .toSet()

    fun add(d: LocalDate) {
        if (d.isBefore(from) || d.isAfter(to)) return
        if (d.format(DateTimeFormatter.BASIC_ISO_DATE) in ex) return
        val st = d.atTime(s.toLocalTime())
        out += Lesson(title, st, st.plus(dur), place)
    }

    val rule = e["RRULE"]?.firstOrNull()?.value
    if (rule == null) {
        add(s.toLocalDate())
        return
    }
    val r = rule.split(';').mapNotNull {
        val kv = it.split('=', limit = 2)
        if (kv.size == 2) kv[0].uppercase() to kv[1] else null
    }.toMap()
    val interval = r["INTERVAL"]?.toIntOrNull() ?: 1
    val until = r["UNTIL"]?.let { toLocal(Prop("", it)) }?.toLocalDate()
    val count = r["COUNT"]?.toIntOrNull()
    val days = r["BYDAY"]?.split(',')?.mapNotNull { dowOf(it.takeLast(2)) } ?: listOf(s.dayOfWeek)

    val startDate = s.toLocalDate()
    val startWeek = startDate.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))
    val last = if (until != null && until.isBefore(to)) until else to
    var n = 0
    var d = startDate
    while (!d.isAfter(last)) {
        val ok = when (r["FREQ"]) {
            "DAILY" -> ChronoUnit.DAYS.between(startDate, d) % interval == 0L
            "WEEKLY" -> d.dayOfWeek in days &&
                ChronoUnit.WEEKS.between(startWeek, d.with(TemporalAdjusters.previousOrSame(DayOfWeek.MONDAY))) % interval == 0L
            else -> d == startDate
        }
        if (ok) {
            n++
            if (count != null && n > count) break
            add(d)
        }
        d = d.plusDays(1)
    }
}

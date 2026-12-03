package com.example.schedule

import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime

/**
 * Разбор Google Таблицы, опубликованной как «Веб-страница» (HTML).
 * Ожидаемый формат: колонка A — день и дата (30.11.2026), B — время (09:00-09:45),
 * C — номер пары, начиная с D — колонки групп (название группы в верхней строке).
 * Объединённые ячейки (colspan/rowspan) учитываются.
 */
class SCell(val text: String, val row: Int, val col: Int, val rs: Int, val cs: Int)

private val OPTS = setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL)
private val tableRe = Regex("<table\\b.*?</table>", OPTS)
private val rowRe = Regex("<tr\\b[^>]*>(.*?)</tr>", OPTS)
private val cellRe = Regex("<t([dh])\\b([^>]*)>(.*?)</t\\1>", OPTS)
private val colSpanRe = Regex("colspan\\s*=\\s*\"?(\\d+)", RegexOption.IGNORE_CASE)
private val rowSpanRe = Regex("rowspan\\s*=\\s*\"?(\\d+)", RegexOption.IGNORE_CASE)
private val dateRe = Regex("(\\d{1,2})\\.(\\d{1,2})\\.(\\d{4})")
private val timeRe = Regex("(\\d{1,2}):(\\d{2})\\s*[-–—]\\s*(\\d{1,2}):(\\d{2})")

private fun clean(inner: String): String {
    var s = inner.replace(Regex("<br\\s*/?>", RegexOption.IGNORE_CASE), " ")
        .replace(Regex("<[^>]+>"), "")
        .replace('\u00A0', ' ')
    s = s.replace("&nbsp;", " ").replace("&lt;", "<").replace("&gt;", ">")
        .replace("&quot;", "\"").replace("&#39;", "'").replace("&amp;", "&")
    s = Regex("&#(\\d+);").replace(s) {
        it.groupValues[1].toIntOrNull()?.let { n -> String(Character.toChars(n)) } ?: ""
    }
    return s.replace(Regex("\\s+"), " ").trim()
}

private fun buildGrid(table: String): List<List<SCell?>> {
    val grid = mutableListOf<MutableList<SCell?>>()
    fun rowAt(r: Int): MutableList<SCell?> {
        while (grid.size <= r) grid.add(mutableListOf())
        return grid[r]
    }
    fun put(r: Int, c: Int, cell: SCell) {
        val row = rowAt(r)
        while (row.size <= c) row.add(null)
        row[c] = cell
    }
    var r = 0
    for (rm in rowRe.findAll(table)) {
        val cells = cellRe.findAll(rm.groupValues[1]).filter {
            it.groupValues[1].equals("d", ignoreCase = true) &&
                !it.groupValues[2].contains("freezebar", ignoreCase = true)
        }.toList()
        if (cells.isEmpty()) continue
        var c = 0
        for (m in cells) {
            while (rowAt(r).getOrNull(c) != null) c++
            val attrs = m.groupValues[2]
            val cs = (colSpanRe.find(attrs)?.groupValues?.get(1)?.toIntOrNull() ?: 1).coerceIn(1, 200)
            val rs = (rowSpanRe.find(attrs)?.groupValues?.get(1)?.toIntOrNull() ?: 1).coerceIn(1, 200)
            val cell = SCell(clean(m.groupValues[3]), r, c, rs, cs)
            for (dr in 0 until rs) for (dc in 0 until cs) put(r + dr, c + dc, cell)
            c += cs
        }
        r++
    }
    return grid
}

private fun dateScore(g: List<List<SCell?>>): Int {
    val seen = HashSet<SCell>()
    for (row in g) {
        val c = row.getOrNull(0) ?: continue
        if (dateRe.containsMatchIn(c.text)) seen.add(c)
    }
    return seen.size
}

/** Находит на странице таблицу с расписанием (ту, где больше всего дат в колонке A). */
fun extractSheetTable(page: String): String? {
    var best: String? = null
    var bestScore = 0
    for (m in tableRe.findAll(page)) {
        val sc = dateScore(buildGrid(m.value))
        if (sc > bestScore) {
            bestScore = sc
            best = m.value
        }
    }
    return best
}

private var cacheKey = 0L
private var cacheGrid: List<List<SCell?>> = emptyList()

@Synchronized
private fun gridOf(table: String): List<List<SCell?>> {
    val key = table.length * 31L + table.hashCode()
    if (key != cacheKey || cacheGrid.isEmpty()) {
        cacheGrid = buildGrid(table)
        cacheKey = key
    }
    return cacheGrid
}

private fun groupCells(g: List<List<SCell?>>): List<SCell> {
    for (r in 0 until minOf(3, g.size)) {
        val seen = HashSet<SCell>()
        val list = mutableListOf<SCell>()
        val row = g[r]
        for (c in 3 until row.size) {
            val cell = row[c] ?: continue
            if (cell.text.isNotBlank() && seen.add(cell)) list += cell
        }
        if (list.isNotEmpty()) return list
    }
    return emptyList()
}

fun sheetGroups(table: String): List<String> = groupCells(gridOf(table)).map { it.text }

fun parseSheet(table: String, group: String, from: LocalDate, to: LocalDate): List<Lesson> {
    val g = gridOf(table)
    val groups = groupCells(g)
    val col = (groups.firstOrNull { it.text == group } ?: groups.firstOrNull())?.col ?: return emptyList()

    val out = mutableListOf<Lesson>()
    for (r in g.indices) {
        val row = g[r]
        val cell = row.getOrNull(col) ?: continue
        if (cell.row != r || cell.text.isBlank()) continue
        if (cell.text.contains("перемен", ignoreCase = true)) continue

        val dm = dateRe.find(row.getOrNull(0)?.text ?: "") ?: continue
        val date = runCatching {
            LocalDate.of(dm.groupValues[3].toInt(), dm.groupValues[2].toInt(), dm.groupValues[1].toInt())
        }.getOrNull() ?: continue
        if (date.isBefore(from) || date.isAfter(to)) continue

        val times = mutableListOf<MatchResult>()
        val seenT = HashSet<SCell>()
        for (rr in r until minOf(g.size, r + cell.rs)) {
            val tc = g[rr].getOrNull(1) ?: continue
            if (!seenT.add(tc)) continue
            times += timeRe.findAll(tc.text)
        }
        if (times.isEmpty()) continue
        val a = times.first()
        val b = times.last()
        val start = runCatching {
            LocalDateTime.of(date, LocalTime.of(a.groupValues[1].toInt(), a.groupValues[2].toInt()))
        }.getOrNull() ?: continue
        val end = runCatching {
            LocalDateTime.of(date, LocalTime.of(b.groupValues[3].toInt(), b.groupValues[4].toInt()))
        }.getOrNull() ?: continue

        val parts = cell.text.split(Regex(",\\s*"))
        out += Lesson(parts[0], start, end, parts.drop(1).joinToString(", "))
    }
    return out.sortedBy { it.start }
}

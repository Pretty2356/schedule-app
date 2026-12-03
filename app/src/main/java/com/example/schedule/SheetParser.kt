package com.example.schedule

import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime

/**
 * Разбор таблицы с расписанием (Google Таблица / Excel).
 * Ожидаемый формат: колонка A — день и дата (30.11.2026), B — время (09:00-09:45),
 * C — номер пары, начиная с D — колонки групп (название группы в верхней строке).
 * Объединённые ячейки учитываются. Листов может быть несколько (например, по неделям).
 *
 * Таблица хранится в «дампе»: строки "#SHEET" и "строка<TAB>колонка<TAB>rowspan<TAB>colspan<TAB>текст".
 */
class SCell(val text: String, val row: Int, val col: Int, val rs: Int, val cs: Int)

typealias Grid = List<List<SCell?>>

private val OPTS = setOf(RegexOption.IGNORE_CASE, RegexOption.DOT_MATCHES_ALL)
private val tableRe = Regex("<table\\b.*?</table>", OPTS)
private val rowRe = Regex("<tr\\b[^>]*>(.*?)</tr>", OPTS)
private val cellRe = Regex("<t([dh])\\b([^>]*)>(.*?)</t\\1>", OPTS)
private val colSpanRe = Regex("colspan\\s*=\\s*\"?(\\d+)", RegexOption.IGNORE_CASE)
private val rowSpanRe = Regex("rowspan\\s*=\\s*\"?(\\d+)", RegexOption.IGNORE_CASE)
private val dateRe = Regex("(\\d{1,2})\\.(\\d{1,2})\\.(\\d{4})")
private val timeRe = Regex("(\\d{1,2}):(\\d{2})\\s*[-–—]\\s*(\\d{1,2}):(\\d{2})")

internal fun norm(s: String): String = s.replace('\u00A0', ' ').replace(Regex("\\s+"), " ").trim()

/** Дата из текста «понедельник 30.11.2026» или из числа-даты Excel. */
internal fun dateOf(text: String): LocalDate? {
    val m = dateRe.find(text)
    if (m != null) {
        return runCatching {
            LocalDate.of(m.groupValues[3].toInt(), m.groupValues[2].toInt(), m.groupValues[1].toInt())
        }.getOrNull()
    }
    val n = text.trim().toDoubleOrNull() ?: return null
    if (n < 30000 || n > 80000) return null
    return LocalDate.of(1899, 12, 30).plusDays(n.toLong())
}

internal fun gridFromCells(cells: List<SCell>): Grid {
    val grid = mutableListOf<MutableList<SCell?>>()
    for (cell in cells) {
        for (dr in 0 until cell.rs) for (dc in 0 until cell.cs) {
            val r = cell.row + dr
            val c = cell.col + dc
            while (grid.size <= r) grid.add(mutableListOf())
            val row = grid[r]
            while (row.size <= c) row.add(null)
            row[c] = cell
        }
    }
    return grid
}

internal fun dateScoreCells(cells: List<SCell>): Int =
    cells.count { it.col == 0 && dateOf(it.text) != null }

internal fun appendSheet(sb: StringBuilder, cells: List<SCell>) {
    sb.append("#SHEET\n")
    for (c in cells) {
        if (c.text.isBlank()) continue
        sb.append(c.row).append('\t').append(c.col).append('\t')
            .append(c.rs).append('\t').append(c.cs).append('\t')
            .append(c.text.replace('\t', ' ').replace('\n', ' ')).append('\n')
    }
}

// ---------- HTML (запасной вариант: опубликованная веб-страница) ----------

private fun clean(inner: String): String {
    var s = inner.replace(Regex("<br\\s*/?>", RegexOption.IGNORE_CASE), " ")
        .replace(Regex("<[^>]+>"), "")
    s = s.replace("&nbsp;", " ").replace("&lt;", "<").replace("&gt;", ">")
        .replace("&quot;", "\"").replace("&#39;", "'").replace("&amp;", "&")
    s = Regex("&#(\\d+);").replace(s) {
        it.groupValues[1].toIntOrNull()?.let { n -> String(Character.toChars(n)) } ?: ""
    }
    return norm(s)
}

private fun htmlGrid(table: String): Grid {
    val grid = mutableListOf<MutableList<SCell?>>()
    fun rowAt(r: Int): MutableList<SCell?> {
        while (grid.size <= r) grid.add(mutableListOf())
        return grid[r]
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
            for (dr in 0 until rs) for (dc in 0 until cs) {
                val row = rowAt(r + dr)
                while (row.size <= c + dc) row.add(null)
                row[c + dc] = cell
            }
            c += cs
        }
        r++
    }
    return grid
}

fun htmlToDump(page: String): String? {
    val sb = StringBuilder()
    var found = false
    for (m in tableRe.findAll(page)) {
        val g = htmlGrid(m.value)
        val seen = HashSet<SCell>()
        val cells = mutableListOf<SCell>()
        for (row in g) for (cell in row) if (cell != null && seen.add(cell)) cells += cell
        if (dateScoreCells(cells) == 0) continue
        found = true
        appendSheet(sb, cells)
    }
    return if (found) sb.toString() else null
}

// ---------- Дамп -> сетки ----------

private var cacheKey = 0L
private var cacheGrids: List<Grid> = emptyList()

@Synchronized
private fun gridsOf(dump: String): List<Grid> {
    val key = dump.length * 31L + dump.hashCode()
    if (key == cacheKey && cacheGrids.isNotEmpty()) return cacheGrids
    val grids = mutableListOf<Grid>()
    var cur: MutableList<SCell>? = null
    for (line in dump.split('\n')) {
        if (line == "#SHEET") {
            cur?.let { grids += gridFromCells(it) }
            cur = mutableListOf()
            continue
        }
        val list = cur ?: continue
        val p = line.split('\t', limit = 5)
        if (p.size < 5) continue
        val r = p[0].toIntOrNull() ?: continue
        val c = p[1].toIntOrNull() ?: continue
        val rs = p[2].toIntOrNull() ?: continue
        val cs = p[3].toIntOrNull() ?: continue
        list.add(SCell(p[4], r, c, rs, cs))
    }
    cur?.let { grids += gridFromCells(it) }
    cacheGrids = grids
    cacheKey = key
    return grids
}

private fun groupCells(g: Grid): List<SCell> {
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

fun sheetGroups(dump: String): List<String> =
    gridsOf(dump).flatMap { g -> groupCells(g).map { it.text } }.distinct()

fun parseSheet(dump: String, group: String, from: LocalDate, to: LocalDate): List<Lesson> {
    val all = mutableListOf<Lesson>()
    val grids = gridsOf(dump)
    // если выбранной группы нет ни на одном листе — берём первую найденную
    val fallback = grids.asSequence().flatMap { groupCells(it).asSequence() }.firstOrNull()?.text ?: return emptyList()
    val wanted = if (grids.any { g -> groupCells(g).any { it.text == group } }) group else fallback
    for (g in grids) all += parseGrid(g, wanted, from, to)
    return all.sortedBy { it.start }
}

private fun parseGrid(g: Grid, group: String, from: LocalDate, to: LocalDate): List<Lesson> {
    val col = groupCells(g).firstOrNull { it.text == group }?.col ?: return emptyList()
    val out = mutableListOf<Lesson>()
    for (r in g.indices) {
        val row = g[r]
        val cell = row.getOrNull(col) ?: continue
        if (cell.row != r || cell.text.isBlank()) continue
        if (cell.text.contains("перемен", ignoreCase = true)) continue

        val date = dateOf(row.getOrNull(0)?.text ?: "") ?: continue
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
    return out
}

package com.example.schedule

import android.util.Xml
import org.xmlpull.v1.XmlPullParser
import java.io.ByteArrayInputStream
import java.util.zip.ZipInputStream

/** Читает .xlsx (Google Таблица, выгруженная как Excel) в «дамп» таблицы. Все листы, с объединёнными ячейками. */
fun xlsxToDump(bytes: ByteArray): String? {
    val entries = LinkedHashMap<String, ByteArray>()
    ZipInputStream(ByteArrayInputStream(bytes)).use { zis ->
        var e = zis.nextEntry
        while (e != null) {
            val n = e.name
            if (n == "xl/sharedStrings.xml" || (n.startsWith("xl/worksheets/sheet") && n.endsWith(".xml"))) {
                entries[n] = zis.readBytes()
            }
            e = zis.nextEntry
        }
    }
    val shared = entries["xl/sharedStrings.xml"]?.let { parseShared(it) } ?: emptyList()
    val sb = StringBuilder()
    var found = false
    for ((name, data) in entries) {
        if (!name.startsWith("xl/worksheets/sheet")) continue
        val cells = parseSheetXml(data, shared)
        if (dateScoreCells(cells) == 0) continue
        found = true
        appendSheet(sb, cells)
    }
    return if (found) sb.toString() else null
}

private fun parseShared(b: ByteArray): List<String> {
    val p = Xml.newPullParser()
    p.setInput(ByteArrayInputStream(b), "UTF-8")
    val out = mutableListOf<String>()
    var sb: StringBuilder? = null
    var ev = p.eventType
    while (ev != XmlPullParser.END_DOCUMENT) {
        if (ev == XmlPullParser.START_TAG) {
            if (p.name == "si") sb = StringBuilder()
            else if (p.name == "t") {
                val t = p.nextText()
                sb?.append(t)
            }
        } else if (ev == XmlPullParser.END_TAG && p.name == "si") {
            out += sb?.toString() ?: ""
            sb = null
        }
        ev = p.next()
    }
    return out
}

private fun key(r: Int, c: Int): Long = r * 100000L + c

/** "AB12" -> (колонка, строка), обе с нуля. */
private fun colRow(ref: String): Pair<Int, Int>? {
    var i = 0
    var col = 0
    while (i < ref.length && ref[i].isLetter()) {
        col = col * 26 + (ref[i].uppercaseChar() - 'A' + 1)
        i++
    }
    val row = ref.substring(i).toIntOrNull() ?: return null
    if (col < 1 || row < 1) return null
    return (col - 1) to (row - 1)
}

private fun parseSheetXml(b: ByteArray, shared: List<String>): List<SCell> {
    val p = Xml.newPullParser()
    p.setInput(ByteArrayInputStream(b), "UTF-8")
    val values = LinkedHashMap<Long, String>()
    val merges = mutableListOf<IntArray>()
    var ev = p.eventType
    while (ev != XmlPullParser.END_DOCUMENT) {
        if (ev == XmlPullParser.START_TAG) {
            if (p.name == "c") {
                val ref = p.getAttributeValue(null, "r")
                val type = p.getAttributeValue(null, "t")
                var v: String? = null
                val inl = StringBuilder()
                while (true) {
                    val e2 = p.next()
                    if (e2 == XmlPullParser.END_DOCUMENT) break
                    if (e2 == XmlPullParser.END_TAG && p.name == "c") break
                    if (e2 == XmlPullParser.START_TAG) {
                        if (p.name == "v") v = p.nextText()
                        else if (p.name == "t") inl.append(p.nextText())
                    }
                }
                val rc = if (ref != null) colRow(ref) else null
                if (rc != null) {
                    val text = when (type) {
                        "s" -> shared.getOrNull(v?.trim()?.toIntOrNull() ?: -1) ?: ""
                        "inlineStr" -> inl.toString()
                        else -> v ?: ""
                    }
                    val t = norm(text)
                    if (t.isNotBlank()) values[key(rc.second, rc.first)] = t
                }
            } else if (p.name == "mergeCell") {
                val parts = p.getAttributeValue(null, "ref")?.split(':')
                if (parts != null && parts.size == 2) {
                    val a = colRow(parts[0])
                    val z = colRow(parts[1])
                    if (a != null && z != null) merges += intArrayOf(a.second, a.first, z.second, z.first)
                }
            }
        }
        ev = p.next()
    }

    val covered = HashSet<Long>()
    val out = mutableListOf<SCell>()
    for (m in merges) {
        val r1 = m[0]; val c1 = m[1]; val r2 = m[2]; val c2 = m[3]
        val rs = r2 - r1 + 1
        val cs = c2 - c1 + 1
        if (rs < 1 || cs < 1 || rs * cs > 5000) continue
        for (r in r1..r2) for (c in c1..c2) covered.add(key(r, c))
        val t = values[key(r1, c1)]
        if (t != null) out += SCell(t, r1, c1, rs, cs)
    }
    for ((k, t) in values) {
        if (k !in covered) out += SCell(t, (k / 100000L).toInt(), (k % 100000L).toInt(), 1, 1)
    }
    return out
}

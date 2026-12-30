package com.simple.player

import java.util.Locale

/** time in ms, or -1 for a line that has no timestamp yet */
data class LrcLine(val time: Long, val text: String)

/** [head] holds tags such as [ar:...] that are kept when saving */
data class Lrc(val head: List<String>, val lines: List<LrcLine>)

private val stampAtStart = Regex("""^\s*\[(\d{1,3}):(\d{1,2}(?:[.:]\d{1,3})?)]""")
private val wordStamp = Regex("""<\d{1,3}:\d{1,2}(?:\.\d{1,3})?>""")
private val headTag = Regex("""^\s*\[(ar|ti|al|au|by|length|re|ve|tool):[^\]]*]\s*$""", RegexOption.IGNORE_CASE)
private val offsetTag = Regex("""^\s*\[offset:\s*([+-]?\d+)\s*]\s*$""", RegexOption.IGNORE_CASE)

fun parseLrc(text: String): Lrc {
    val head = mutableListOf<String>()
    val lines = mutableListOf<LrcLine>()
    var offset = 0L
    text.removePrefix("\uFEFF").lines().forEach { raw ->
        offsetTag.find(raw)?.let { offset = it.groupValues[1].toLong(); return@forEach }
        if (headTag.matches(raw)) { head += raw.trim(); return@forEach }
        var rest = raw
        val times = mutableListOf<Long>()
        while (true) {
            val m = stampAtStart.find(rest) ?: break
            times += m.groupValues[1].toLong() * 60_000 + (m.groupValues[2].replace(':', '.').toDouble() * 1000).toLong()
            rest = rest.substring(m.range.last + 1)
        }
        val words = rest.replace(wordStamp, "").trim()
        if (times.isEmpty()) { if (words.isNotEmpty()) lines += LrcLine(-1, words) }
        else times.forEach { lines += LrcLine(it, words) }
    }
    // a positive offset tag means the words should show earlier
    val moved = if (offset == 0L) lines else shiftLines(lines, -offset)
    return Lrc(head, if (moved.all { it.time >= 0 }) moved.sortedBy { it.time } else moved)
}

fun stampText(ms: Long): String = String.format(Locale.US, "%02d:%02d.%02d", ms / 60_000, ms / 1000 % 60, ms % 1000 / 10)

fun formatLrc(lrc: Lrc): String =
    (lrc.head + lrc.lines.map { if (it.time < 0) it.text else "[${stampText(it.time)}]${it.text}" }).joinToString("") { "$it\n" }

/** moves every stamped line; nothing goes before the start of the song */
fun shiftLines(lines: List<LrcLine>, delta: Long): List<LrcLine> =
    lines.map { if (it.time < 0) it else it.copy(time = maxOf(0, it.time + delta)) }

/** the line being sung at [position], or -1 */
fun lineAt(lines: List<LrcLine>, position: Long): Int {
    var best = -1
    lines.forEachIndexed { i, l -> if (l.time in 0..position && (best < 0 || l.time >= lines[best].time)) best = i }
    return best
}

/** the .lrc that belongs to a song, as a document id */
fun lrcPath(songPath: String): String {
    val dot = songPath.lastIndexOf('.')
    return (if (dot > songPath.lastIndexOf('/') && dot > songPath.lastIndexOf(':')) songPath.substring(0, dot) else songPath) + ".lrc"
}

/** whether access to the folder [tree] includes [document] */
fun treeCovers(tree: String, document: String) = document.startsWith(if (tree.endsWith(':')) tree else "$tree/")

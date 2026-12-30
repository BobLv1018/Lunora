package com.lladlam.melox.core.lyrics

/** Enhanced LRC marks word starts with absolute times. A final empty marker ends the last word. */
internal object EnhancedLrc {
    private val stamp = Regex("""<(\d{1,6}):([0-5]\d)(?:[.:](\d{1,3}))?>""")

    private fun MatchResult.timeMs(): Long = groupValues[1].toLong() * 60_000L +
        groupValues[2].toLong() * 1_000L + groupValues[3].padEnd(3, '0').toLong()

    fun leadingTime(text: String): Long? = stamp.matchAt(text, 0)?.timeMs()

    /** Repair cached line-only imports without touching the original file or rewriting the library. */
    fun restore(line: LyricLine): LyricLine {
        val main = decode(line)
        fun secondary(text: String?): LyricLine? {
            if (text == null || '<' !in text || !stamp.containsMatchIn(text)) return null
            return decode(LyricLine(line.timeMs, line.durationMs, text))
        }
        val translation = secondary(line.translation)
        val romanization = secondary(line.romanization)
        if (translation == null && romanization == null) return main
        return main.copy(
            translation = translation?.text ?: line.translation,
            translationSyllables = translation?.syllables ?: line.translationSyllables,
            romanization = romanization?.text ?: line.romanization,
            romanizationSyllables = romanization?.syllables ?: line.romanizationSyllables,
        )
    }

    fun decode(line: LyricLine, shiftMs: Long = 0L): LyricLine {
        if ('<' !in line.text) return line
        val markers = stamp.findAll(line.text).toList()
        if (markers.isEmpty()) return line
        val clean = stamp.replace(line.text, "").trim()
        val fallback = line.copy(text = clean, syllables = emptyList(), timingKind = LyricTimingKind.LineSynchronized)
        if (clean.isEmpty()) return fallback

        val words = mutableListOf<LyricSyllable>()
        var start = line.timeMs
        var from = 0
        var pendingSpace = ""
        fun append(until: Int, end: Long) {
            val text = pendingSpace + line.text.substring(from, until)
            pendingSpace = ""
            if (text.isBlank()) {
                if (words.isNotEmpty()) pendingSpace = text
                return
            }
            val value = if (words.isEmpty()) text.trimStart() else text
            if (words.lastOrNull()?.startTimeMs == start) {
                val last = words.removeAt(words.lastIndex)
                words += last.copy(text = last.text + value, endTimeMs = maxOf(last.endTimeMs, end))
            } else {
                words += LyricSyllable(value, start, end.coerceAtLeast(start + 1L))
            }
        }
        for ((index, marker) in markers.withIndex()) {
            val time = (marker.timeMs() + shiftMs).coerceAtLeast(0L)
            if (time < start && (index != 0 || line.text.take(marker.range.first).isNotBlank())) return fallback
            append(marker.range.first, time)
            start = time
            from = marker.range.last + 1
        }
        val next = line.durationMs?.let { line.timeMs + it }
        val end = next?.takeIf { it > start }?.coerceAtMost(start + 2_000L) ?: (start + 600L)
        append(line.text.length, end)
        if (words.isEmpty()) return fallback
        val last = words.last()
        words[words.lastIndex] = last.copy(text = last.text.trimEnd())
        val onset = minOf(line.timeMs, words.first().startTimeMs)
        return line.copy(
            timeMs = onset, text = clean, syllables = words,
            durationMs = last.endTimeMs - onset, timingKind = LyricTimingKind.Precise,
        )
    }
}

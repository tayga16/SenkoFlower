package app.zvuk.player.api

import app.zvuk.player.model.LyricLine

private val timestamp = Regex("""\[(\d{1,4}):(\d{2})(?:[.:](\d{1,3}))?]""")
private val metadata = Regex("""^\[[a-zA-Z]+:.*]$""")

internal fun parseLyrics(text: String): List<LyricLine> = text.trim().lineSequence().flatMap { row ->
    val line = row.trim()
    val times = timestamp.findAll(line).toList()
    when {
        times.isNotEmpty() -> {
            val words = timestamp.replace(line, "").trim()
            times.map { time ->
                val (minutes, seconds, fraction) = time.destructured
                val startMs = minutes.toLong() * 60_000 + seconds.toLong() * 1_000 +
                    fraction.padEnd(3, '0').toLong()
                LyricLine(words, startMs)
            }
        }
        metadata.matches(line) -> emptyList()
        else -> listOf(LyricLine(line))
    }
}.toList().takeIf { lines -> lines.any { it.text.isNotBlank() } }.orEmpty()

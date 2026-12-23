package com.jerrey.monoicon.logging

/** A bounded tail for the next authenticated diagnostic report. No I/O on the hook thread. */
internal class HookLogBuffer(private val capacity: Int = MAX_EVENTS) {
    private data class Line(val sequence: Long, val text: String)
    data class Batch(val last: Long, val lines: ArrayList<String>)

    private val queue = ArrayDeque<Line>()
    private var sequence = 0L
    private var acknowledged = 0L

    @Synchronized
    fun add(level: String, tag: String, message: String, failure: Throwable? = null) {
        val cause = failure?.let { " (${it.javaClass.simpleName}: ${it.message})" }.orEmpty()
        val text = "${System.currentTimeMillis()} $level $tag $message$cause".take(MAX_LINE)
        queue.addLast(Line(++sequence, text.replace('\n', ' ').replace('\r', ' ')))
        if (queue.size > capacity) queue.removeFirst()
    }

    /** Prefer recent evidence when a very busy host exceeds the per-transaction budget. */
    @Synchronized
    fun snapshot(): Batch {
        val lines = ArrayList<String>()
        var budget = MAX_CHARS - MAX_LINE
        for (line in queue.asReversed()) {
            if (line.text.length > budget) break
            budget -= line.text.length
            lines.add(line.text)
        }
        val dropped = sequence - acknowledged - lines.size
        if (dropped > 0) lines.add("Omitted $dropped older hook log lines (buffer limit)")
        lines.reverse()
        return Batch(sequence, lines)
    }

    @Synchronized
    fun acknowledge(batch: Batch) {
        acknowledged = maxOf(acknowledged, batch.last)
        while (queue.isNotEmpty() && queue.first().sequence <= acknowledged) queue.removeFirst()
    }

    companion object {
        const val MAX_EVENTS = 256
        const val MAX_LINE = 1024
        const val MAX_CHARS = 48 * 1024
    }
}

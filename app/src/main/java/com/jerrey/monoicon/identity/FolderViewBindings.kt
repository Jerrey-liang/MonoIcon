package com.jerrey.monoicon.identity

/**
 * One-shot handoff between the folder bind and preview hooks. The insertion
 * order is also the expiry order. Only the expired prefix needs inspection,
 * so binds and consumes cost amortized O(1) without a timer or full-map scan.
 */
internal class FolderViewBindings(private val elapsedMillis: () -> Long) {
    private class Binding(val identity: String, val time: Long)

    private val entries = LinkedHashMap<Int, Binding>()

    @Synchronized
    fun bind(viewHash: Int, identity: String) {
        val now = elapsedMillis()
        entries.remove(viewHash) // Rebinding moves a recycled view to the tail.
        entries[viewHash] = Binding(identity, now)
        trim(now)
    }

    @Synchronized
    fun consume(viewHash: Int): String? {
        trim(elapsedMillis())
        return entries.remove(viewHash)?.identity
    }

    @Synchronized
    fun clear() = entries.clear()

    @Synchronized
    fun size(): Int = entries.size

    private fun trim(now: Long) {
        val oldest = entries.values.iterator()
        while (oldest.hasNext()) {
            val entry = oldest.next()
            if (entries.size <= 512 && now - entry.time <= 60_000L) break
            oldest.remove()
        }
    }
}

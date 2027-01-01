package com.jerrey.monoicon.config

/** Snapshot for the lifetime of the launcher process. Hook installation and cache limits change together. */
internal data class DrawerExperiments(
    val prewarm: Boolean = false,
    val suggestions: Boolean = false,
) {
    fun maskSize(edge: Int): Int = if (prewarm) edge.coerceAtMost(512) else edge

    fun cacheBudget(heapBytes: Long): Long = heapBytes / if (prewarm) 6 else 16

    companion object {
        const val PREWARM = "experiment_drawer_prewarm"
        const val SUGGESTIONS = "experiment_drawer_suggestions"

        fun load(hyperOs3Launcher: Boolean, read: (String) -> Boolean): DrawerExperiments {
            if (!hyperOs3Launcher) return DrawerExperiments()
            fun enabled(key: String) = runCatching { read(key) }.getOrDefault(false)
            return DrawerExperiments(enabled(PREWARM), enabled(SUGGESTIONS))
        }
    }
}

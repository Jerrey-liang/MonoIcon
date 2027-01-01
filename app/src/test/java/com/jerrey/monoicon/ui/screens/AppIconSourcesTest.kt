package com.jerrey.monoicon.ui.screens

import com.jerrey.monoicon.config.IconSource
import com.jerrey.monoicon.config.IconSourceChain
import org.junit.Assert.assertEquals
import org.junit.Test

class AppIconSourcesTest {
    private val app = LawniconsApp("com.example", "Example", "com.example/.Main")

    @Test
    fun generatedIsAlwaysAvailableAndOtherSourcesRequireTheirResources() {
        val generated = listOf(IconSource.GENERATED)
        assertEquals(generated, IconSource.entries.filter(app::supportsSource))
        for ((resource, source) in listOf(
            app.copy(hasHyperOsArtwork = true) to IconSource.HYPER_OS,
            app.copy(hasNativeMonochrome = true) to IconSource.NATIVE,
            app.copy(hasLawnicons = true) to IconSource.LAWNICONS,
            app.copy(hasPerfectIcons = true) to IconSource.PERFECT_ICONS,
        )) {
            assertEquals(listOf(source) + generated, IconSource.entries.filter(resource::supportsSource))
        }
    }

    @Test
    fun movingAvailableSourcesPreservesHiddenPositionsAndAllSwitches() {
        for (defaults in listOf(IconSourceChain.DEFAULT, IconSourceChain.MAINLAND_DEFAULT, IconSourceChain.GAME_DEFAULT)) {
            val chain = defaults.withEnabled(IconSource.NATIVE, false)
            val visible = chain.order.filter(app.copy(hasNativeMonochrome = true)::supportsSource)
            val moved = chain.moveVisible(visible, 1, 0)
            assertEquals(listOf(IconSource.GENERATED, IconSource.NATIVE), moved.order.filter { it in visible })
            for ((index, source) in chain.order.withIndex()) {
                if (source !in visible) assertEquals(source, moved.order[index])
            }
            assertEquals(chain.enabled, moved.enabled)
            assertEquals(chain, moved.moveVisible(visible.reversed(), 0, 1))
        }
    }
}

package com.jerrey.monoicon.config

import com.jerrey.monoicon.config.IconSource.GENERATED
import com.jerrey.monoicon.config.IconSource.LAWNICONS
import com.jerrey.monoicon.config.IconSource.NATIVE
import com.jerrey.monoicon.config.IconSource.PERFECT_ICONS
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class IconStylePreferencesTest {
    private val defaults = EffectiveIconStyle(IconSourceChain.DEFAULT, 25, 45, 100)
    private val generated = IconSourceChain(listOf(GENERATED))

    @Test fun freshChainUsesFourSourcesInTheSpecifiedOrder() {
        assertEquals(listOf(NATIVE, PERFECT_ICONS, LAWNICONS, GENERATED), IconSourceChain.DEFAULT.order)
        assertEquals(IconSourceChain.DEFAULT.order, IconSourceChain.DEFAULT.enabledInOrder)
        assertEquals("v1:native,perfect_icons,lawnicons,generated", IconSourceChain.DEFAULT.encode())
        IconSource.entries.forEach { assertEquals(it, IconSource.fromId(it.id)) }
        assertNull(IconSource.fromId("native_generated"))
    }

    @Test fun movingAndDisablingSourcesRetainsEveryPositionAfterReload() {
        val original = IconSourceChain.DEFAULT.withEnabled(LAWNICONS, false).withEnabled(PERFECT_ICONS, false)
        val moved = original.move(LAWNICONS, -1)
        assertEquals(listOf(NATIVE, LAWNICONS, PERFECT_ICONS, GENERATED), moved.order)
        assertEquals(listOf(NATIVE, GENERATED), moved.enabledInOrder)
        assertNotEquals(original.encode(), moved.encode())
        val restored = requireNotNull(IconSourceChain.decode(moved.encode()))
        assertEquals(moved, restored)
        assertEquals(listOf(NATIVE, LAWNICONS, GENERATED), restored.withEnabled(LAWNICONS, true).enabledInOrder)
        assertEquals(restored, restored.move(NATIVE, Int.MIN_VALUE))
        assertEquals(restored, restored.move(GENERATED, Int.MAX_VALUE))
        val none = IconSourceChain(enabled = emptySet())
        assertEquals(emptyList<IconSource>(), none.enabledInOrder)
        assertEquals(none, IconSourceChain.decode(none.encode()))
    }

    @Test fun codecAcceptsFutureIdsAndPreservesTheFirstOccurrenceOfEachKnownSource() {
        val decoded = requireNotNull(IconSourceChain.decode("v1:-lawnicons,new_pack,native,lawnicons"))
        assertEquals(listOf(LAWNICONS, NATIVE, PERFECT_ICONS, GENERATED), decoded.order)
        assertEquals(listOf(NATIVE), decoded.enabledInOrder)
        assertNull(IconSourceChain.decode("v1:unknown"))
        assertNull(IconSourceChain.decode("native"))
        val order = mutableListOf(LAWNICONS, LAWNICONS, GENERATED)
        val enabled = mutableSetOf(LAWNICONS)
        val chain = IconSourceChain(order, enabled)
        order.clear()
        enabled.clear()
        assertEquals(listOf(LAWNICONS, GENERATED, NATIVE, PERFECT_ICONS), chain.order)
        assertEquals(listOf(LAWNICONS), chain.enabledInOrder)
    }

    @Test fun everyLegacyModeKeepsItsExactSourceSequence() {
        val expected = mapOf(
            "native" to listOf(NATIVE, LAWNICONS, GENERATED),
            "native_generated" to listOf(NATIVE, GENERATED),
            "lawnicons" to listOf(LAWNICONS, NATIVE, GENERATED),
            "generated" to listOf(GENERATED),
        )
        for ((id, order) in expected) {
            val chain = requireNotNull(legacyIconSourceChain(id))
            assertEquals(order, chain.enabledInOrder)
            assertEquals(IconSource.entries.toSet(), chain.order.toSet())
            assertEquals(chain, AppIconOverridesCodec.decode("com.example\t$id\t\t\t").getValue("com.example").sourceChain)
        }
    }

    @Test fun individualOverridesKeepOtherSettingsInheritedAcrossDefaultChanges() {
        val override = AppIconOverrides(sizePercent = 0, borderPercent = 0,
            generatedArtworkRoundnessPercent = 100, generatedArtworkFollowIconRoundness = true)
        assertEquals(EffectiveIconStyle(defaults.sourceChain, 25, 0, 0, 100, true), override.resolve(defaults))
        assertEquals(EffectiveIconStyle(generated, 80, 0, 0, 100, true),
            override.resolve(defaults.copy(sourceChain = generated, roundnessPercent = 80)))
        assertTrue(override.hasOverrides)
        assertFalse(AppIconOverrides().hasOverrides)
        val disabled = AppIconOverrides(sourceChain = IconSourceChain(enabled = emptySet()))
        assertTrue(disabled.hasOverrides)
        assertEquals(emptyList<IconSource>(), disabled.resolve(defaults).sourceChain.enabledInOrder)
    }

    @Test fun persistedValuesDistinguishInheritanceFromExplicitDefaultsAndZero() {
        val values = mapOf(
            "com.example.a" to AppIconOverrides(sourceChain = IconSourceChain.DEFAULT, sizePercent = 0),
            "com.example.b" to AppIconOverrides(roundnessPercent = 100, borderPercent = 0,
                generatedArtworkRoundnessPercent = 100, generatedArtworkFollowIconRoundness = false),
            "com.example.c" to AppIconOverrides(generatedArtworkFollowIconRoundness = false),
            "com.example.d" to AppIconOverrides(sourceChain = IconSourceChain(enabled = emptySet())),
        )
        val saved = AppIconOverridesCodec.encode(values)
        assertEquals(values, AppIconOverridesCodec.decode(saved))
        assertEquals(saved, AppIconOverridesCodec.encode(values.entries.reversed().associate { it.toPair() }))
        assertTrue(values.getValue("com.example.c").hasOverrides)
    }

    @Test fun oldRowsAndPackageExclusionsMigrateWithoutReactivatingLawnicons() {
        val legacy = "com.example.g\tgenerated\t20\t30\t40\n" +
            "com.example.n\tnative\t\t\t\t120\ttrue\n" +
            "com.example.l\tlawnicons\t\t\t\t55\tyes\n" +
            "com.example.geometry\t\t60\t\t"
        val excluded = setOf("com.example.g", "com.example.n", "com.example.l", "com.example.geometry", "com.example.only")
        val migrated = AppIconOverridesCodec.decode(legacy, excluded)
        assertEquals(AppIconOverrides(generated, 20, 30, 40), migrated["com.example.g"])
        val direct = requireNotNull(legacyIconSourceChain("native_generated"))
        assertEquals(AppIconOverrides(direct, generatedArtworkRoundnessPercent = 100,
            generatedArtworkFollowIconRoundness = true), migrated["com.example.n"])
        assertEquals(AppIconOverrides(direct, generatedArtworkRoundnessPercent = 55), migrated["com.example.l"])
        assertEquals(AppIconOverrides(direct, roundnessPercent = 60), migrated["com.example.geometry"])
        assertEquals(AppIconOverrides(direct), migrated["com.example.only"])
        val changed = migrated.toMutableMap().apply {
            remove("com.example.only")
            put("com.example.n", AppIconOverrides(sizePercent = 9))
            put("com.example.g", AppIconOverrides(IconSourceChain.DEFAULT))
        }
        assertEquals(changed, AppIconOverridesCodec.decode(AppIconOverridesCodec.encode(changed), excluded))
    }

    @Test fun generatedArtworkRadiusUsesIndependentOrFollowedIconRoundness() {
        assertEquals(0f, defaults.generatedArtworkRadiusFraction, 0f)
        assertEquals(0.5f, defaults.copy(generatedArtworkRoundnessPercent = 100).generatedArtworkRadiusFraction, 0f)
        assertEquals(0.3125f, defaults.copy(generatedArtworkFollowIconRoundness = true).generatedArtworkRadiusFraction, 0f)
        assertEquals(0.5f, defaults.copy(roundnessPercent = 100,
            generatedArtworkFollowIconRoundness = true).generatedArtworkRadiusFraction, 0f)
    }

    @Test fun malformedRecordsCannotOverrideAnotherPackageOrEscapeTheAllowedRange() {
        val decoded = AppIconOverridesCodec.decode(
            "broken\ncom.example.a\tgenerated\t-3\t105\t0\ncom.example.b\tfuture\tbad\t\t\ninvalid/package\tnative\t0\t0\t0",
        )
        assertEquals(mapOf("com.example.a" to AppIconOverrides(generated, 0, 100, 0)), decoded)
        val empty = AppIconOverridesCodec.encode(mapOf("com.example.a" to AppIconOverrides()))
        assertTrue(AppIconOverridesCodec.decode(empty, setOf("com.example.a")).isEmpty())
    }
}

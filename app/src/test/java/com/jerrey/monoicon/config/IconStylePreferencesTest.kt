package com.jerrey.monoicon.config

import com.jerrey.monoicon.config.IconSource.GENERATED
import com.jerrey.monoicon.config.IconSource.HYPER_OS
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
    private val generated = IconSourceChain(listOf(GENERATED, NATIVE, PERFECT_ICONS, LAWNICONS), setOf(GENERATED))

    @Test fun freshNonGameChainsHaveIndependentFirstSourcesAndLeaveLawniconsOffAndLast() {
        assertEquals(IconSourceChain.DEFAULT, IconSourceChain())
        assertEquals(listOf(HYPER_OS, NATIVE, PERFECT_ICONS, GENERATED, LAWNICONS), IconSourceChain.DEFAULT.order)
        assertEquals(listOf(PERFECT_ICONS, HYPER_OS, NATIVE, GENERATED, LAWNICONS), IconSourceChain.MAINLAND_DEFAULT.order)
        for (chain in listOf(IconSourceChain.DEFAULT, IconSourceChain.MAINLAND_DEFAULT)) {
            assertEquals(chain.order.dropLast(1), chain.enabledInOrder)
            assertEquals(chain, IconSourceChain.decode(chain.encode()))
            assertEquals(chain.order, chain.withEnabled(LAWNICONS, true).enabledInOrder)
        }
        assertEquals("v1:hyper_os,native,perfect_icons,generated,-lawnicons", IconSourceChain.DEFAULT.encode())
        val previous = "v1:hyper_os,native,perfect_icons,lawnicons,generated"
        assertEquals(previous, IconSourceChain.decode(previous)?.encode())
        IconSource.entries.forEach { assertEquals(it, IconSource.fromId(it.id)) }
        assertNull(IconSource.fromId("native_generated"))
    }

    @Test fun gamesPreferLawniconsAndKeepTheirOwnOrderAndSwitchesAcrossReloads() {
        val games = IconSourceChain.GAME_DEFAULT
        assertEquals(listOf(LAWNICONS, PERFECT_ICONS, HYPER_OS, NATIVE, GENERATED), games.enabledInOrder)
        val edited = games.move(NATIVE, -3).withEnabled(LAWNICONS, false)
        assertEquals(listOf(NATIVE, PERFECT_ICONS, HYPER_OS, GENERATED), edited.enabledInOrder)
        assertEquals(edited, IconSourceChain.decode(edited.encode()))
        assertEquals(games, IconSourceChain.decode(games.encode()))
        assertEquals(LAWNICONS, games.enabledInOrder.first())
    }

    @Test fun eachBundledSourceCanRecoverFromMissingOriginalArtworkIndependently() {
        for (source in IconSource.entries) {
            val chain = IconSourceChain(listOf(source))
            assertEquals(source in setOf(LAWNICONS, PERFECT_ICONS, HYPER_OS), chain.hasBundledSource)
            assertFalse(chain.withEnabled(source, false).hasBundledSource)
        }
    }

    @Test fun oldChainsAppendStockIconsDisabledWithoutReorderingOrReactivatingSources() {
        val old = "v1:lawnicons,-native,generated,-perfect_icons"
        val chain = requireNotNull(IconSourceChain.decode(old))
        assertEquals("$old,-hyper_os", chain.encode())
        assertEquals(listOf(LAWNICONS, GENERATED), chain.enabledInOrder)
        val custom = chain.withEnabled(HYPER_OS, true).move(HYPER_OS, -4)
        assertEquals(listOf(HYPER_OS, LAWNICONS, GENERATED), custom.enabledInOrder)
        assertEquals(custom, IconSourceChain.decode(custom.encode()))
        val overrides = AppIconOverridesCodec.decode("v2\ncom.example\t$old\t\t\t")
        assertEquals(chain, overrides.getValue("com.example").sourceChain)
    }

    @Test fun movingAndDisablingSourcesRetainsEveryPositionAfterReload() {
        val original = IconSourceChain.DEFAULT.withEnabled(LAWNICONS, false).withEnabled(PERFECT_ICONS, false)
        val moved = original.move(LAWNICONS, -2)
        assertEquals(listOf(HYPER_OS, NATIVE, LAWNICONS, PERFECT_ICONS, GENERATED), moved.order)
        assertEquals(listOf(HYPER_OS, NATIVE, GENERATED), moved.enabledInOrder)
        assertNotEquals(original.encode(), moved.encode())
        val restored = requireNotNull(IconSourceChain.decode(moved.encode()))
        assertEquals(moved, restored)
        assertEquals(listOf(HYPER_OS, NATIVE, LAWNICONS, GENERATED), restored.withEnabled(LAWNICONS, true).enabledInOrder)
        assertEquals(restored, restored.move(HYPER_OS, Int.MIN_VALUE))
        assertEquals(restored, restored.move(GENERATED, Int.MAX_VALUE))
        val none = IconSourceChain(enabled = emptySet())
        assertEquals(emptyList<IconSource>(), none.enabledInOrder)
        assertEquals(none, IconSourceChain.decode(none.encode()))
    }

    @Test fun codecAcceptsFutureIdsAndPreservesTheFirstOccurrenceOfEachKnownSource() {
        val decoded = requireNotNull(IconSourceChain.decode("v1:-lawnicons,new_pack,native,lawnicons"))
        assertEquals(listOf(LAWNICONS, NATIVE, HYPER_OS, PERFECT_ICONS, GENERATED), decoded.order)
        assertEquals(listOf(NATIVE), decoded.enabledInOrder)
        assertNull(IconSourceChain.decode("v1:unknown"))
        assertNull(IconSourceChain.decode("native"))
        val order = mutableListOf(LAWNICONS, LAWNICONS, GENERATED)
        val enabled = mutableSetOf(LAWNICONS)
        val chain = IconSourceChain(order, enabled)
        order.clear()
        enabled.clear()
        assertEquals(listOf(LAWNICONS, GENERATED, HYPER_OS, NATIVE, PERFECT_ICONS), chain.order)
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
            assertEquals(HYPER_OS, chain.order.last())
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

    @Test fun cutoutInheritsOnlyWhenUnsetAndRoundTripsWithEitherArtworkChoice() {
        assertFalse(defaults.artworkCutout)
        val enabled = defaults.copy(artworkCutout = true)
        val off = AppIconOverrides(artworkCutout = false)
        assertTrue(off.hasOverrides)
        assertFalse(off.resolve(enabled).artworkCutout)
        assertTrue(off.copy(artworkCutout = null).resolve(enabled).artworkCutout)
        val rows = mapOf(
            "a" to off,
            "b" to AppIconOverrides(artwork = IconArtwork.HYPER_OS, artworkCutout = true),
            "c" to AppIconOverrides(artwork = IconArtwork.APK, artworkCutout = false),
        )
        val encoded = AppIconOverridesCodec.encode(rows)
        assertEquals(rows, AppIconOverridesCodec.decode(encoded))
        val malformed = AppIconOverridesCodec.decode(encoded.replace("hyper_os\ttrue", "hyper_os\tinvalid"))
        assertEquals(AppIconOverrides(artwork = IconArtwork.HYPER_OS), malformed["b"])
    }

    @Test fun cutoutTargetAndSwitchInheritIndependently() {
        val solid = ArtworkCutoutTarget.ICON_BACKGROUND_SOLID
        val background = ArtworkCutoutTarget.ICON_BACKGROUND
        val targetOnly = AppIconOverrides(artworkCutoutTarget = background)
        assertTrue(targetOnly.hasOverrides)
        assertTrue(targetOnly.hasCutoutOverride)
        assertNull(targetOnly.resolve(defaults).activeCutout)
        assertEquals(background, targetOnly.resolve(defaults).artworkCutoutTarget)
        val enabled = defaults.copy(artworkCutout = true)
        assertEquals(solid, enabled.activeCutout)
        assertEquals(background, targetOnly.resolve(enabled).activeCutout)
        assertNull(targetOnly.copy(artworkCutout = false).resolve(enabled).activeCutout)
        val inherited = targetOnly.copy(artworkCutoutTarget = null)
        assertFalse(inherited.hasOverrides)
        assertEquals(solid, inherited.resolve(enabled).activeCutout)
        assertEquals(background, inherited.copy(artworkCutout = true)
            .resolve(defaults.copy(artworkCutoutTarget = background)).activeCutout)
    }

    @Test fun cutoutTargetAppendsOneOptionalColumnAndPreservesLegacyV2Rows() {
        val legacy = "v2\napp.old\t\t\t\t\t\t\tapk\ttrue"
        val old = AppIconOverrides(artwork = IconArtwork.APK, artworkCutout = true)
        val rows = mapOf("app.old" to old)
        assertEquals(rows, AppIconOverridesCodec.decode(legacy))
        assertEquals(legacy, AppIconOverridesCodec.encode(rows))
        assertEquals(rows, AppIconOverridesCodec.decode("$legacy\tunknown"))
        for (target in ArtworkCutoutTarget.entries) {
            val updated = rows + ("app.old" to old.copy(artworkCutoutTarget = target))
            assertEquals("$legacy\t${target.id}", AppIconOverridesCodec.encode(updated))
            assertEquals(updated, AppIconOverridesCodec.decode("$legacy\t${target.id}"))
            val separate = mapOf("app.only" to AppIconOverrides(artworkCutoutTarget = target),
                "app.off" to AppIconOverrides(artworkCutout = false, artworkCutoutTarget = target))
            assertEquals(separate, AppIconOverridesCodec.decode(AppIconOverridesCodec.encode(separate)))
        }
    }

    @Test fun cutoutTransparencyAloneCanOverrideAndResetWithoutPinningTheTargetOrSwitch() {
        assertEquals(50, defaults.artworkCutoutTransparency)
        val global = defaults.copy(artworkCutout = true,
            artworkCutoutTarget = ArtworkCutoutTarget.ICON_BACKGROUND_TRANSLUCENT, artworkCutoutTransparency = 37)
        for (percent in listOf(0, 50, 100)) {
            val custom = AppIconOverrides(artworkCutoutTransparency = percent)
            assertTrue(custom.hasCutoutOverride)
            assertTrue(custom.hasOverrides)
            assertEquals(global.copy(artworkCutoutTransparency = percent), custom.resolve(global))
            assertNull(custom.resolve(defaults).activeCutout)
            val encoded = AppIconOverridesCodec.encode(mapOf("app" to custom))
            assertEquals(custom, AppIconOverridesCodec.decode(encoded).getValue("app"))
            val reset = custom.copy(artworkCutoutTransparency = null)
            assertFalse(reset.hasCutoutOverride)
            assertEquals(global, reset.resolve(global))
            assertEquals("v2", AppIconOverridesCodec.encode(mapOf("app" to reset)))
        }
    }

    @Test fun cutoutTransparencyAppendsAnOptionalBoundedColumnAndIgnoresMalformedValues() {
        val row = "v2\napp\t\t\t\t\t\t\tapk\ttrue\ticon_background_translucent"
        fun decode(text: String) = AppIconOverridesCodec.decode(text).getValue("app")
        val legacy = AppIconOverrides(artwork = IconArtwork.APK, artworkCutout = true,
            artworkCutoutTarget = ArtworkCutoutTarget.ICON_BACKGROUND_TRANSLUCENT)
        assertEquals(legacy, decode(row))
        assertEquals(50, decode(row).resolve(defaults).artworkCutoutTransparency)
        assertEquals(legacy, decode("$row\tbad"))
        assertEquals(legacy.copy(artworkCutoutTransparency = 0), decode("$row\t-1"))
        assertEquals(legacy.copy(artworkCutoutTransparency = 100), decode("$row\t101"))
        val custom = legacy.copy(artworkCutoutTransparency = 69)
        assertEquals("$row\t69", AppIconOverridesCodec.encode(mapOf("app" to custom)))
        assertEquals(custom, decode("$row\t69"))
        val solid = custom.copy(artworkCutoutTarget = ArtworkCutoutTarget.ICON_BACKGROUND_SOLID)
        val solidRow = "v2\napp\t\t\t\t\t\t\tapk\ttrue\ticon_background_solid\t69"
        assertEquals(solidRow, AppIconOverridesCodec.encode(mapOf("app" to solid)))
        assertEquals(solid, decode(solidRow))
    }

    @Test fun artworkAloneChangesThePackageSignatureAndCanBeResetToAutomatic() {
        val pkg = "com.example"
        val apk = AppIconOverrides(artwork = IconArtwork.APK)
        val hyperOs = apk.copy(artwork = IconArtwork.HYPER_OS)
        fun encode(value: AppIconOverrides) = AppIconOverridesCodec.encode(mapOf(pkg to value))

        assertTrue(apk.hasOverrides)
        assertEquals(defaults.copy(artwork = IconArtwork.APK), apk.resolve(defaults))
        assertEquals("v2\ncom.example\t\t\t\t\t\t\tapk", encode(apk))
        assertEquals("v2\ncom.example\t\t\t\t\t\t\thyper_os", encode(hyperOs))
        for (value in listOf(apk, hyperOs)) {
            assertEquals(value, AppIconOverridesCodec.decode(encode(value)).getValue(pkg))
        }

        val reset = hyperOs.copy(artwork = null)
        assertFalse(reset.hasOverrides)
        assertEquals(defaults, reset.resolve(defaults))
        assertEquals("v2", encode(reset))
        assertTrue(AppIconOverridesCodec.decode(encode(reset), setOf(pkg)).isEmpty())
    }

    @Test fun artworkPreservesCustomPriorityAndExistingV2Rows() {
        val original = "v2\ncom.example.a\t\t20\t30\t40\ncom.example.b\t${generated.encode()}\t\t\t\t55\tfalse"
        val saved = AppIconOverridesCodec.decode(original)
        assertEquals(original, AppIconOverridesCodec.encode(saved))
        val custom = saved.getValue("com.example.b").copy(artwork = IconArtwork.HYPER_OS)
        val updated = saved + ("com.example.b" to custom)
        val encoded = AppIconOverridesCodec.encode(updated)
        assertEquals("$original\thyper_os", encoded)
        assertEquals(updated, AppIconOverridesCodec.decode(encoded))
        assertEquals(defaults.copy(sourceChain = generated, generatedArtworkRoundnessPercent = 55,
            artwork = IconArtwork.HYPER_OS), custom.resolve(defaults))
        assertEquals(original, AppIconOverridesCodec.encode(saved + ("com.example.b" to custom.copy(artwork = null))))
    }

    @Test fun unknownArtworkIsIgnoredWithoutLosingOtherOverrides() {
        val encoded = "v2\ncom.example.a\t\t\t\t\t\t\tfuture\ncom.example.b\t\t\t10\t\t\ttrue\tinvalid"
        val expected = AppIconOverrides(sizePercent = 10, generatedArtworkFollowIconRoundness = true)
        assertEquals(mapOf("com.example.b" to expected), AppIconOverridesCodec.decode(encoded))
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

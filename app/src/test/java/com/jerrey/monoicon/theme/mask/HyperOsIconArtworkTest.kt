package com.jerrey.monoicon.theme.mask

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class HyperOsIconArtworkTest {
    private fun paths(identity: String) =
        HyperOsIconArtwork.candidates(identity).map { it.invariantSeparatorsPath }

    @Test fun componentWinsAcrossBothPartitionsBeforePackageFallback() {
        val expected = listOf(
            "/system/media/theme/miui_mod_icons/com.miui.gallery.activity.HomePageActivity.png",
            "/product/media/theme/miui_mod_icons/com.miui.gallery.activity.HomePageActivity.png",
            "/system/media/theme/miui_mod_icons/com.miui.gallery.png",
            "/product/media/theme/miui_mod_icons/com.miui.gallery.png",
        )
        assertEquals(expected, paths("com.miui.gallery/.activity.HomePageActivity"))
        assertEquals(expected, paths("com.miui.gallery/com.miui.gallery.activity.HomePageActivity"))
        assertEquals(expected.takeLast(2), paths("com.miui.gallery"))
        assertEquals(
            listOf(
                "/system/media/theme/miui_mod_icons/com.miui.calculator.png",
                "/product/media/theme/miui_mod_icons/com.miui.calculator.png",
            ),
            paths("com.miui.calculator"),
        )
    }

    @Test fun independentClassesUseTheCaseSensitiveHyperOsAlias() {
        fun firstName(activity: String) = paths("com.Example/$activity").first().substringAfterLast('/')
        assertEquals("com.Example#Main.png", firstName("Main"))
        assertEquals("com.Example#com.ExampleTwo.Main.png", firstName("com.ExampleTwo.Main"))
        assertEquals("com.Example.Main\$Nested.png", firstName(".Main\$Nested"))
    }

    @Test fun rejectsMalformedIdentitiesBeforeLookingUpAnyFile() {
        for (id in listOf(
            "", "unknown", "/.Main", "com..app", "com.app/", "com.app/..", "com.app/.Main/Other",
            "com.app/../../data/icons", "com.app/..\\Other", "com.app/Bad\u0000Name", "com.app#Main",
            "com.app/.Main\n", "com.app/Bad#Name", "p".repeat(252), "x".repeat(513),
        )) {
            assertTrue(id, paths(id).isEmpty())
            assertNull(HyperOsIconArtwork.load(id))
        }
    }

    @Test fun overlongClassFilenameStillAllowsThePackageIcon() {
        assertEquals(paths("com.app"), paths("com.app/." + "a".repeat(251)))
        assertEquals(paths("com.app"), paths("com.app/." + "界".repeat(90)))
    }
}

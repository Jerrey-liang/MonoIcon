package com.jerrey.monoicon.theme.mask

import com.jerrey.monoicon.config.IconSourceGroup
import java.io.File
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class GameIconBundleTest {
    private val root = File("src/main/assets/lawnicons")

    private fun rows(name: String): Map<String, String> = File(root, name).readLines()
        .filter { it.isNotBlank() && !it.startsWith('#') }
        .associate { it.substringBefore('\t') to it.substringAfter('\t') }

    @Test fun gameActivitiesAndPackageOnlyLookupsUseBundledArtworkAcrossRegions() {
        val masks = File(root, "masks").listFiles()!!.filter { it.extension == "png" }
            .mapTo(mutableSetOf()) { it.nameWithoutExtension }
        val entries = rows("index.tsv")
        val aliases = rows("aliases.tsv")
        val bundle = LawniconsResourceIndex(entries, aliases, masks)
        assertEquals(masks, (entries.values + aliases.values).toSet())
        val games = bundle.packages.filter { IconSourceGroup.classify(it) == IconSourceGroup.GAME }
        assertTrue("Missing part of the bundled game collection", games.size >= 828)
        for (pkg in games) {
            assertTrue(pkg, bundle.resolve(pkg) in masks)
            assertEquals(pkg, bundle.resolve(pkg), bundle.resolve("$pkg/.Alternate"))
        }
        for ((pkg, name) in mapOf(
            "com.miHoYo.Yuanshen" to "genshin_impact",
            "com.miHoYo.GenshinImpact" to "genshin_impact",
            "com.tencent.tmgp.sgame" to "honor_of_kings",
            "com.tencent.tmgp.pubgmhd" to "pubg",
            "com.tencent.ig" to "pubg",
            "com.mojang.minecraftpe" to "minecraft",
            "com.supercell.clashofclans" to "clash_of_clans",
            "com.king.candycrushsaga" to "candy_crush_saga",
            "com.RoamingStar.BlueArchive.bilibili" to "blue_archive",
        )) {
            assertEquals(pkg, name, bundle.resolve(pkg))
            assertEquals(pkg, name, bundle.resolve("$pkg/.Launcher"))
        }
        assertEquals("genshin_impact", entries["com.miHoYo.Yuanshen/com.miHoYo.GetMobileInfo.MainActivity"])
        assertNull(bundle.resolve("com.tencent.igxiaomi"))
    }
}

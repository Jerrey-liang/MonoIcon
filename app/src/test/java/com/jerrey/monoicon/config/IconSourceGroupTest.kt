package com.jerrey.monoicon.config

import com.jerrey.monoicon.config.IconSourceGroup.GAME
import com.jerrey.monoicon.config.IconSourceGroup.MAINLAND
import com.jerrey.monoicon.config.IconSourceGroup.OTHER
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertTrue
import org.junit.Test

class IconSourceGroupTest {
    @Test fun gamesWinBeforeRegionEvenWithoutAPlatformCategoryOrAnIcon() {
        assertTrue(MainlandApps.contains("com.miHoYo.Yuanshen"))
        for (pkg in listOf("com.miHoYo.Yuanshen", "com.miHoYo.GenshinImpact", "com.tencent.tmgp.pubgmhd",
            "com.tencent.ig", "com.netease.dwrg", "com.supercell.clashofclans", "com.mojang.minecraftpe",
            "com.RoamingStar.BlueArchive.bilibili", "com.kurogame.haru")) {
            assertEquals(pkg, GAME, IconSourceGroup.classify(pkg))
        }
    }

    @Test fun androidGameDeclarationWinsForPackagesOutsideTheBuiltInGameList() {
        assertEquals(MAINLAND, IconSourceGroup.classify("com.taobao.taobao"))
        assertEquals(GAME, IconSourceGroup.classify("com.taobao.taobao", declaredGame = true))
        assertEquals(GAME, IconSourceGroup.classify("org.example.newrelease", declaredGame = true))
        assertEquals(OTHER, IconSourceGroup.classify("org.example.newrelease"))
        assertEquals(OTHER, IconSourceGroup.classify(null))
        assertEquals(OTHER, IconSourceGroup.classify(""))
    }

    @Test fun gameStoresCompanionsAndSimilarPackageNamesDoNotMatchByPrefix() {
        for (pkg in listOf("com.valvesoftware.android.steam.community", "com.taptap", "com.tencent.igxiaomi",
            "com.tencent.gamehelper.smoba", "com.google.android.play.games", "com.mojang.minecraftpe.guide",
            "com.miHoYo.GenshinImpactExtra", "org.example.game")) {
            assertNotEquals(pkg, GAME, IconSourceGroup.classify(pkg))
        }
    }
}

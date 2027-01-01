package com.jerrey.monoicon.config

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class MainlandAppsTest {
    @Test fun exactPackageAndComponentHaveTheSameGroupRegardlessOfPerfectCoverage() {
        for (pkg in listOf("com.taobao.taobao", "com.jingdong.app.mall", "com.xunmeng.pinduoduo",
            "com.tmall.wireless", "com.eg.android.AlipayGphone", "com.sankuai.meituan", "tv.danmaku.bili",
            "com.android.bankabc", "com.ss.android.ugc.aweme", "com.lemon.lv", "com.miHoYo.Yuanshen",
            "com.tencent.mm", "com.tencent.tmgp.pubgmhd", "com.coolapk.market", "com.qiyi.video", "com.ss.android.lark")) {
            assertTrue(pkg, MainlandApps.contains(pkg))
            assertTrue(pkg, MainlandApps.contains(" $pkg/.Launcher "))
            assertFalse(pkg, MainlandApps.contains("$pkg.unrelated"))
        }
    }

    @Test fun similarNamesInternationalEditionsAndSystemAppsKeepTheOrdinaryChain() {
        assertFalse(MainlandApps.contains(null))
        for (pkg in listOf("", "unknown", "cn.unknown.reader", "com.tencent.ig", "com.tencent.mobileqqi",
            "com.tencent.qqlivei18n.us", "com.microsoft.emmx", "com.bilibili.app.in", "com.miHoYo.GenshinImpact",
            "cn.doocom.wemustcampus", "com.lemon.lvoverseas", "com.zhiliaoapp.musically",
            "com.eg.android.alipaygphone", "com.android.deskclock", "com.miui.weather2", "com.miui.calculator",
            "com.android.calendar", "com.android.settings", "com.other/com.taobao.taobao")) {
            assertFalse(pkg, MainlandApps.contains(pkg))
        }
    }
}

package com.jerrey.monoicon

import android.content.ComponentName
import android.content.Intent
import android.content.pm.LauncherApps
import android.content.pm.PackageManager
import android.os.Process
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.jerrey.monoicon.ui.settings.LauncherIconPreference
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class LauncherIconPreferenceInstrumentedTest {
    @Test
    fun hidingLauncherIconPreservesSettingsEntryPoints() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val packageName = context.packageName
        val pm = context.packageManager
        val launcherApps = requireNotNull(context.getSystemService(LauncherApps::class.java))
        val launcher = ComponentName.createRelative(packageName, ".MainActivity")
        val settings = ComponentName.createRelative(packageName, ".ModuleSettingsActivity")
        val originalState = pm.getComponentEnabledSetting(launcher)

        fun resolve(category: String) = pm.queryIntentActivities(
            Intent(Intent.ACTION_MAIN).addCategory(category).setPackage(packageName),
            PackageManager.ResolveInfoFlags.of(0),
        ).map { ComponentName(it.activityInfo.packageName, it.activityInfo.name) }

        fun launcherEntries() = launcherApps.getActivityList(packageName, Process.myUserHandle())
            .map { it.componentName }

        fun assertSettingsEntries() {
            assertEquals(listOf(settings), resolve("de.robv.android.xposed.category.MODULE_SETTINGS"))
            assertEquals(listOf(settings), resolve(Intent.CATEGORY_INFO))
        }

        try {
            pm.setComponentEnabledSetting(
                launcher, PackageManager.COMPONENT_ENABLED_STATE_DEFAULT, PackageManager.DONT_KILL_APP,
            )
            assertTrue("Manifest default should not expose an App info tile", launcherEntries().isEmpty())

            LauncherIconPreference.initialize(context)
            assertFalse(LauncherIconPreference.isHidden(context))
            assertEquals(listOf(launcher), resolve(Intent.CATEGORY_LAUNCHER))
            assertEquals(listOf(launcher), launcherEntries())
            assertSettingsEntries()

            LauncherIconPreference.setHidden(context, true)
            LauncherIconPreference.initialize(context)
            assertTrue(LauncherIconPreference.isHidden(context))
            assertEquals(PackageManager.COMPONENT_ENABLED_STATE_DISABLED, pm.getComponentEnabledSetting(launcher))
            assertTrue(resolve(Intent.CATEGORY_LAUNCHER).isEmpty())
            assertTrue("Hidden package should not expose an App info tile", launcherEntries().isEmpty())
            assertSettingsEntries()

            LauncherIconPreference.setHidden(context, false)
            assertFalse(LauncherIconPreference.isHidden(context))
            assertEquals(listOf(launcher), resolve(Intent.CATEGORY_LAUNCHER))
            assertEquals(listOf(launcher), launcherEntries())
        } finally {
            pm.setComponentEnabledSetting(launcher, originalState, PackageManager.DONT_KILL_APP)
        }
    }
}

package com.jerrey.monoicon

import android.content.Context
import android.content.ContextWrapper
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.jerrey.monoicon.hook.HyperOs4ThemeSync
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class HyperOs4ModeInstrumentedTest {
    @Test fun interruptedInstallationRequiresAScanEvenIfTheRequestedModeSwitchesBack() {
        val app = InstrumentationRegistry.getInstrumentation().targetContext
        val name = "test-interrupted-theme-switch"
        val prefs = app.getSharedPreferences(name, Context.MODE_PRIVATE)
        val process = object : ContextWrapper(app) {
            override fun getSharedPreferences(name: String, mode: Int) = prefs
        }
        try {
            HyperOs4ThemeSync.finishReconcile(prefs, "light")
            assertFalse(HyperOs4ThemeSync.needsReconcile(process))
            HyperOs4ThemeSync.markForReconcile(process)
            // Root installed the dark archive but the app died before installing large icons.
            // The last recorded signature matches "light" and cannot be trusted on its own.
            assertEquals("light", prefs.getString("signature", null))
            assertTrue(HyperOs4ThemeSync.needsReconcile(process))
            HyperOs4ThemeSync.finishReconcile(prefs, "light")
            assertFalse(HyperOs4ThemeSync.needsReconcile(process))
        } finally {
            app.deleteSharedPreferences(name)
        }
    }
}

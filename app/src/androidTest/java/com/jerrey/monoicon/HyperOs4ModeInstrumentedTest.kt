package com.jerrey.monoicon

import android.content.Context
import android.content.ContextWrapper
import android.content.Intent
import android.content.ServiceConnection
import android.content.res.Configuration
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.jerrey.monoicon.hook.HyperOs4ModeBridge
import com.jerrey.monoicon.hook.HyperOs4ModeService
import com.jerrey.monoicon.hook.HyperOs4RefreshReceiver
import com.jerrey.monoicon.hook.HyperOs4ThemeSync
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class HyperOs4ModeInstrumentedTest {
    @Test fun failedColdBindingImmediatelyFallsBackToAnExplicitForegroundEvent() {
        val app = InstrumentationRegistry.getInstrumentation().targetContext
        var bound: Intent? = null
        var flags = 0
        val broadcasts = mutableListOf<Intent>()
        val sender = object : ContextWrapper(app) {
            override fun bindService(service: Intent, conn: ServiceConnection, bindFlags: Int): Boolean {
                bound = service
                flags = bindFlags
                return false
            }
            override fun unbindService(conn: ServiceConnection) = Unit
            override fun sendBroadcast(intent: Intent) { broadcasts += intent }
        }
        HyperOs4ModeBridge.send(sender, Configuration.UI_MODE_NIGHT_YES)
        val service = requireNotNull(bound)
        assertTrue(flags and Context.BIND_AUTO_CREATE != 0)
        assertEquals(HyperOs4ModeService::class.java.name, service.component?.className)
        val event = broadcasts.single()
        assertEquals(HyperOs4RefreshReceiver::class.java.name, event.component?.className)
        assertEquals(service.component?.packageName, event.component?.packageName)
        assertEquals(HyperOs4ModeBridge.MODE, event.action)
        assertTrue(event.flags and Intent.FLAG_RECEIVER_FOREGROUND != 0)
        assertEquals(Configuration.UI_MODE_NIGHT_YES, event.getIntExtra("mode-ui", 0))
        assertEquals(service.getLongExtra("mode-observed-at", -1), event.getLongExtra("mode-observed-at", -2))
    }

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

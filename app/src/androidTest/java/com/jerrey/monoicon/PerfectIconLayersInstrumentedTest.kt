package com.jerrey.monoicon

import android.graphics.Bitmap
import android.graphics.Color
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.jerrey.monoicon.theme.mask.AospMonochromeFactory
import com.jerrey.monoicon.theme.mask.PerfectIconStore
import com.jerrey.monoicon.theme.mask.PerfectIcons
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotSame
import org.junit.Assert.assertTrue
import org.junit.Test
import org.junit.runner.RunWith
import java.io.ByteArrayOutputStream

@RunWith(AndroidJUnit4::class)
class PerfectIconLayersInstrumentedTest {
    private val context = InstrumentationRegistry.getInstrumentation().targetContext

    @Test fun catalogMatchesExactPackageWithoutStartingADownload() {
        assertTrue(PerfectIcons.isSupported(context, "com.eg.android.AlipayGphone"))
        assertTrue(PerfectIcons.isSupported(context, "ru.aaaaaacj.installer"))
        assertFalse(PerfectIcons.isSupported(context, "com.eg.android.alipaygphone"))
        assertFalse(PerfectIcons.isSupported(context, "com.eg.android.AlipayGphone/.OtherActivity"))
    }

    @Test fun bothLayerSizesMapOntoTheSameAospViewportWithForegroundOnTop() {
        val background = Bitmap.createBitmap(48, 48, Bitmap.Config.ARGB_8888).apply { eraseColor(Color.BLUE) }
        val foreground = Bitmap.createBitmap(16, 16, Bitmap.Config.ARGB_8888).apply {
            for (y in 4 until 12) for (x in 4 until 12) setPixel(x, y, Color.argb(128, 255, 0, 0))
        }
        fun png(bitmap: Bitmap) = ByteArrayOutputStream().use { out ->
            check(bitmap.compress(Bitmap.CompressFormat.PNG, 100, out))
            out.toByteArray()
        }
        val images = PerfectIcons.decode(PerfectIconStore.Layers(png(background), png(foreground)))
        val adaptive = images.drawable(context.resources)
        assertNotSame(adaptive.foreground, images.drawable(context.resources).foreground)
        val flat = requireNotNull(AospMonochromeFactory.renderFlat(adaptive, 48))
        assertEquals(Color.BLUE, flat.getPixel(4, 4))
        assertEquals(Color.rgb(128, 0, 127), flat.getPixel(24, 24))
    }
}

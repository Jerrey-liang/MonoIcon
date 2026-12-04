package com.jerrey.monoicon

import android.app.WallpaperColors
import android.app.WallpaperManager
import android.graphics.Bitmap
import android.graphics.Color
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import com.jerrey.monoicon.theme.wallpaper.WallpaperPreviewImages
import com.jerrey.monoicon.theme.wallpaper.WallpaperSourceRepository
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assume.assumeTrue
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class WallpaperSeedInstrumentedTest {
    @Test fun androidBitmapExtractionFollowsTheFrameworkColorOrder() {
        val size = 48
        val pixels = IntArray(size * size) { if (it < size * 32) Color.RED else Color.BLUE }
        val bitmap = Bitmap.createBitmap(pixels, size, size, Bitmap.Config.ARGB_8888)
        try {
            val framework = WallpaperColors.fromBitmap(bitmap)
            val expected = listOfNotNull(framework.primaryColor, framework.secondaryColor, framework.tertiaryColor)
                .map { it.toArgb() }
                .distinct()
            assertEquals(expected, WallpaperPreviewImages.androidSeedsFromBitmap(bitmap))
            assertFalse(bitmap.isRecycled)
        } finally {
            bitmap.recycle()
        }
    }

    @Test fun refreshUsesTheHomeWallpaperColorReportedByAndroid() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        val manager = WallpaperManager.getInstance(context)
        val which = WallpaperManager.FLAG_SYSTEM
        val idBefore = manager.getWallpaperId(which)
        val colorBefore = manager.getWallpaperColors(which)?.primaryColor?.toArgb()
        val snapshot = WallpaperSourceRepository.refreshAndAwait(context, force = true)
        val colorAfter = manager.getWallpaperColors(which)?.primaryColor?.toArgb()
        val idAfter = manager.getWallpaperId(which)

        assumeTrue("Android reported a wallpaper change during the test", idBefore == idAfter && colorBefore == colorAfter)
        assertEquals(colorAfter, snapshot.systemColor)
    }
}

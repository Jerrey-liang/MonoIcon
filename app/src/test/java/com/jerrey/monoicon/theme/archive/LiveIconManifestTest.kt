package com.jerrey.monoicon.theme.archive

import com.jerrey.monoicon.config.ArtworkCutoutTarget
import com.jerrey.monoicon.theme.mask.MaskStrategy
import com.jerrey.monoicon.theme.render.ArtworkPalette
import com.jerrey.monoicon.theme.render.ArtworkMasks
import javax.xml.parsers.DocumentBuilderFactory
import org.junit.Assert.*
import org.junit.Test
import org.w3c.dom.Element

class LiveIconManifestTest {
    private val clock = "com.android.deskclock"
    private val calendar = "com.android.calendar"
    private val weather = "com.miui.weather2"

    private fun descriptor(pkg: String, cutout: Boolean = false) =
        LiveIconManifest.create(pkg, 0xff5a4310.toInt(), 0xfffadeac.toInt(), 184, 18, 100, cutout)

    private fun xml(pkg: String, cutout: Boolean = false): Element {
        val bytes = descriptor(pkg, cutout)
        LiveIconManifest.validate(pkg, bytes)
        return DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(bytes.inputStream()).documentElement
    }

    @Test fun rendersClockAtMinuteResolutionWithSharedFaceAndSeparateHands() {
        val root = xml(clock)
        assertEquals("Icon", root.tagName)
        assertEquals("DateTime.Minute", root.getAttribute("useVariableUpdater"))
        assertEquals("0", root.getAttribute("frameRate"))
        val rectangles = root.getElementsByTagName("Rectangle")
        assertEquals(2, rectangles.length)
        assertEquals("#fadeac", (rectangles.item(0) as Element).getAttribute("fillColor"))
        val dial = root.getElementsByTagName("Image").item(0) as Element
        assertEquals("face.png", dial.getAttribute("src"))
        assertEquals("192", dial.getAttribute("w"))
        val resume = root.getElementsByTagName("Trigger").item(0) as Element
        assertEquals("resume", resume.getAttribute("action"))
        assertEquals("0", (resume.getElementsByTagName("FrameRateCommand").item(1) as Element).getAttribute("rate"))
        val hands = root.getElementsByTagName("Group")
        assertEquals("#minute*6", (hands.item(2) as Element).getAttribute("rotation"))
        assertEquals("#hour12*30+#minute*0.5", (hands.item(3) as Element).getAttribute("rotation"))
        val pin = xml(clock, true).getElementsByTagName("Circle").item(1) as Element
        assertEquals("DST_OUT", pin.getAttribute("xfermode"))
    }

    @Test fun bothCalendarNamesUseCurrentDateAndWeekdayInTheSameIsolatedCutoutLayer() {
        for (pkg in listOf(calendar, "com.xiaomi.calendar")) {
            val root = xml(pkg, true)
            assertEquals("DateTime.Day", root.getAttribute("useVariableUpdater"))
            val layer = root.getElementsByTagName("Group").item(0) as Element
            assertEquals("true", layer.getAttribute("layered"))
            val labels = root.getElementsByTagName("Text")
            assertEquals("formatDate('d',#time_sys)", (labels.item(0) as Element).getAttribute("textExp"))
            assertEquals("formatDate('EEEE',#time_sys)", (labels.item(1) as Element).getAttribute("textExp"))
            val tile = root.getElementsByTagName("Rectangle").item(0) as Element
            assertEquals(layer, tile.parentNode)
            assertEquals("SRC_OUT", tile.getAttribute("xfermode"))
            assertTrue(tile.compareDocumentPosition(labels.item(1)).toInt() and 2 != 0)
        }
    }

    @Test fun iconBackgroundCutoutKeepsLiveDetailsInContrastWithAnOpaqueFace() {
        val colors = ArtworkPalette(0xff5a4310.toInt(), 0xfffadeac.toInt(), ArtworkCutoutTarget.ICON_BACKGROUND)
        for (pkg in listOf(calendar, clock, weather)) {
            val bytes = LiveIconManifest.create(pkg, colors, 184, 18, 100)
            LiveIconManifest.validate(pkg, bytes)
            val root = DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(bytes.inputStream()).documentElement
            fun element(tag: String, index: Int = 0) = root.getElementsByTagName(tag).item(index) as Element
            if (pkg != calendar) assertFalse(bytes.decodeToString().contains("xfermode"))
            when (pkg) {
                calendar -> {
                    assertEquals("#fadeac", element("Rectangle").getAttribute("fillColor"))
                    assertFalse(element("Rectangle").hasAttribute("xfermode"))
                    assertEquals("#5a4310", element("Text").getAttribute("color"))
                    val dayInterior = element("Text", 1).parentNode.parentNode as Element
                    assertEquals("true", dayInterior.getAttribute("layered"))
                    assertEquals(5, dayInterior.getElementsByTagName("Text").length)
                    for (index in 1..5) {
                        val text = element("Text", index)
                        assertEquals("formatDate('d',#time_sys)", text.getAttribute("textExp"))
                        assertEquals("#fadeac", text.getAttribute("color"))
                        assertEquals("SRC_OUT", element("Rectangle", index).getAttribute("xfermode"))
                    }
                    assertEquals("weekday", element("Text", 6).getAttribute("name"))
                }
                clock -> {
                    assertEquals("#5a4310", element("Rectangle").getAttribute("fillColor"))
                    assertEquals("#fadeac", element("Circle", 1).getAttribute("fillColor"))
                }
                weather -> assertEquals("#5a4310", element("Text").getAttribute("color"))
            }
        }
    }

    @Test fun solidSelectionKeepsStockLiveTemplatesIdenticalToDisabledCutout() {
        for (source in listOf(MaskStrategy.SOURCE_HYPER_OS, MaskStrategy.SOURCE_HYPER_OS_LEGACY)) {
            val colors = ArtworkPalette(0xff5a4310.toInt(), 0xfffadeac.toInt(), ArtworkCutoutTarget.ICON_BACKGROUND_SOLID,
                transparency = 100, masks = ArtworkMasks(source, nonSystemApp = true, identity = "demo.app"))
            assertFalse(colors.cutout)
            for (pkg in listOf(calendar, "com.xiaomi.calendar", clock, weather)) {
                val bytes = LiveIconManifest.create(pkg, colors, 184, 18, 100)
                LiveIconManifest.validate(pkg, bytes)
                assertArrayEquals(descriptor(pkg), bytes)
            }
        }
    }

    @Test fun translucentLiveIconsUseTheSelectedStrengthWithTheOriginalPlate() {
        for (pkg in listOf(calendar, clock, weather)) {
            for (amount in listOf(0, 25, 50, 75)) {
                val colors = ArtworkPalette(0xff000000.toInt(), 0xfff0f0f0.toInt(),
                    ArtworkCutoutTarget.ICON_BACKGROUND_TRANSLUCENT, amount)
                val bytes = LiveIconManifest.create(pkg, colors, 180, 35, 50)
                LiveIconManifest.validate(pkg, bytes)
                val channel = (240 * amount / 100).toString(16).padStart(2, '0')
                val xml = bytes.decodeToString()
                assertTrue(xml.startsWith("<!--MonoIcon-1 ${channel.repeat(3)} f0f0f0 180 35 50 0-->"))
                assertFalse(xml.contains("xfermode"))
            }
        }
    }

    @Test fun onlyWeatherBindsTheTemperatureAndAnAbsentRowStillHasACloud() {
        val root = xml(weather)
        val binder = root.getElementsByTagName("ContentProviderBinder").item(0) as Element
        assertEquals("content://weather/actualWeatherData/4", binder.getAttribute("uri"))
        assertEquals("temperature", binder.getAttribute("columns"))
        assertEquals("hasweather", binder.getAttribute("countName"))
        assertEquals("string", (binder.getElementsByTagName("Variable").item(0) as Element).getAttribute("type"))
        val valid = (root.getElementsByTagName("Var").item(1) as Element).getAttribute("expression")
        assertTrue(valid.contains("strMatches(strTrim(@reading)"))
        assertTrue(valid.contains("ge(#temperature,-100),le(#temperature,150)"))
        val label = root.getElementsByTagName("Text").item(0) as Element
        assertEquals("#hasReading", (label.parentNode as Element).getAttribute("visibility"))
        assertEquals("round(#temperature)+'°'", label.getAttribute("textExp"))
        assertEquals("#fadeac", label.getAttribute("color"))
        assertEquals("69", label.getAttribute("y"))
        val cloud = root.getElementsByTagName("Image").item(0) as Element
        assertEquals("face.png", cloud.getAttribute("src"))
        assertFalse(cloud.hasAttribute("visibility"))
        val refresh = root.getElementsByTagName("BinderCommand").item(0) as Element
        assertEquals("refresh", refresh.getAttribute("command"))
        assertTrue(refresh.getAttribute("delayCondition").contains("600000"))
        assertFalse(binder.hasAttribute("updateInterval"))
        assertEquals(0, xml(clock).getElementsByTagName("ContentProviderBinder").length)
        assertEquals(0, xml(calendar).getElementsByTagName("ContentProviderBinder").length)
    }

    @Test fun onlyKnownPackagesAndTheirLauncherNamesCanOwnAnExactTemplate() {
        for (activity in listOf(null, ".Launcher", "other.Launcher", "$clock.Main")) {
            val directory = LiveIconManifest.directory(clock, activity)
            assertTrue(LiveIconManifest.validPath(clock, directory + LiveIconManifest.XML))
            assertTrue(LiveIconManifest.validPath(clock, directory + LiveIconManifest.QUIET))
            assertTrue(LiveIconManifest.validPath(clock, directory + LiveIconManifest.FACE))
            assertFalse(LiveIconManifest.validPath(weather, directory + LiveIconManifest.XML))
        }
        for (path in listOf("fancy_icons/$clock/../manifest.xml", "fancy_icons/$clock/x/manifest.xml",
            "fancy_icons/$clock..Main/manifest.xml", "fancy_icons/$clock/other.xml", "fancy_icons/${clock}2/manifest.xml")) {
            assertFalse(path, LiveIconManifest.validPath(clock, path))
        }
        assertFalse(LiveIconManifest.validPath("com.other", "fancy_icons/com.other/manifest.xml"))
        assertFalse(LiveIconManifest.validPath(calendar, "fancy_icons/$calendar/face.png"))
        val bytes = descriptor(clock)
        assertThrows(IllegalArgumentException::class.java) { LiveIconManifest.validate(calendar, bytes) }
        assertThrows(IllegalArgumentException::class.java) { LiveIconManifest.validate(clock, bytes + 0) }
        assertThrows(IllegalArgumentException::class.java) { LiveIconManifest.validate(clock, ByteArray(9000)) }
    }

    @Test fun extremeAppearanceValuesProduceBoundedReproducibleTemplates() {
        for (pkg in listOf(clock, weather, calendar)) for (roundness in listOf(0, 100)) {
            for (border in listOf(0, 100)) for (target in listOf(null) + ArtworkCutoutTarget.entries) {
                val colors = ArtworkPalette(-1, 0xff000000.toInt(), target, masks = ArtworkMasks(MaskStrategy.SOURCE_HYPER_OS))
                val bytes = LiveIconManifest.create(pkg, colors, 192, roundness, border)
                assertTrue(bytes.size < LiveIconManifest.MAX_BYTES)
                LiveIconManifest.validate(pkg, bytes)
                val root = DocumentBuilderFactory.newInstance().newDocumentBuilder().parse(bytes.inputStream()).documentElement
                assertEquals(if (pkg == calendar) 0 else 1, root.getElementsByTagName("Image").length)
            }
        }
    }
}

package com.jerrey.monoicon.theme.archive

import com.jerrey.monoicon.theme.render.ArtworkPalette
import com.jerrey.monoicon.theme.render.IconAppearance
import com.jerrey.monoicon.theme.render.LiveIconArtwork
import com.jerrey.monoicon.theme.render.LiveIconFace

/** The theme renders only changing hands, numbers and labels. The face is drawn by the same
 * Canvas implementation as the launcher, so gradients and cutouts survive on older MAML engines. */
internal object LiveIconManifest {
    const val SIZE = 192
    const val MAX_BYTES = 8192
    const val XML = "/manifest.xml"
    const val QUIET = "/quietImage.png"
    const val FACE = "/face.png"
    private const val ROOT = "fancy_icons/"
    private val component = Regex("""[A-Za-z_$][A-Za-z0-9_$]*(?:\.[A-Za-z_$][A-Za-z0-9_$]*)*""")
    private val header = Regex("""<!--MonoIcon-1 ([a-f0-9]{6}) ([a-f0-9]{6}) (\d{1,3}) (\d{1,3}) (\d{1,3}) ([012])-->""")

    fun directory(pkg: String, activity: String? = null): String {
        val stem = if (activity == null) pkg else ThemeIconZip.activityIconFileName(pkg, activity).removeSuffix(".png")
        return ROOT + stem
    }

    fun needsFace(pkg: String): Boolean = when (LiveIconArtwork.forPackage(pkg)) {
        LiveIconArtwork.CLOCK, LiveIconArtwork.WEATHER -> true
        else -> false
    }

    fun validPath(pkg: String, path: String): Boolean {
        if (path.length > 512 || !path.startsWith(ROOT) || LiveIconArtwork.forPackage(pkg) == null) return false
        val base = when {
            path.endsWith(XML) -> path.removeSuffix(XML)
            path.endsWith(QUIET) -> path.removeSuffix(QUIET)
            path.endsWith(FACE) && needsFace(pkg) -> path.removeSuffix(FACE)
            else -> return false
        }
        val root = directory(pkg)
        return base == root || ((base.startsWith("$root.") || base.startsWith("$root#")) &&
            component.matches(base.substring(root.length + 1)))
    }

    /** The installer only admits exact output of these templates, never arbitrary XML. */
    fun validate(pkg: String, bytes: ByteArray) {
        require(bytes.size in 1..MAX_BYTES)
        val line = String(bytes, 0, minOf(bytes.size, 80), Charsets.US_ASCII).substringBefore('\n')
        val fields = requireNotNull(header.matchEntire(line)) { "Invalid live icon header" }.groupValues
        val expected = create(pkg, fields[1].toInt(16), fields[2].toInt(16), fields[3].toInt(),
            fields[4].toInt(), fields[5].toInt(), fields[6] == "1", fields[6] == "2")
        require(bytes.contentEquals(expected)) { "Unexpected live icon template" }
    }

    fun create(pkg: String, colors: ArtworkPalette, plate: Int, roundness: Int, border: Int): ByteArray =
        create(pkg, colors.ink, colors.plate, plate, roundness, border, colors.throughToWallpaper, colors.outline)

    fun create(
        pkg: String, foreground: Int, background: Int, plate: Int, roundness: Int, border: Int, cutout: Boolean,
        outline: Boolean = false,
    ): ByteArray {
        val live = requireNotNull(LiveIconArtwork.forPackage(pkg))
        require(!cutout || !outline)
        require(plate in 1..SIZE && roundness in 0..100 && border in 0..100)
        val ink = (foreground and 0xffffff).toString(16).padStart(6, '0')
        val base = (background and 0xffffff).toString(16).padStart(6, '0')
        val inset = (SIZE - plate) / 2f
        val radius = plate * IconAppearance(roundness, 100).radiusFraction()
        val side = plate * live.fraction(border / 100f)
        val start = (SIZE - side) / 2f
        val interval = if (live == LiveIconArtwork.CALENDAR) "Day" else "Minute"
        // SRC_OUT draws only the plate outside the accumulated ink. Text and geometry
        // share a private layer, so a hole never erases the wallpaper or neighboring views.
        val mode = if (cutout) """ xfermode="SRC_OUT"""" else ""
        val tile = """<Rectangle x="$inset" y="$inset" w="$plate" h="$plate" cornerRadius="$radius" fillColor="#$base"$mode/>"""
        return buildString {
            val effect = if (outline) 2 else if (cutout) 1 else 0
            appendLine("<!--MonoIcon-1 $ink $base $plate $roundness $border $effect-->")
            appendLine("""<Icon version="1" width="$SIZE" height="$SIZE" screenWidth="1080" frameRate="0" useVariableUpdater="DateTime.$interval">""")
            when (live) {
                LiveIconArtwork.CLOCK -> {
                    // Returning from time settings must update the hands even at zero frame rate.
                    appendLine("""<ExternalCommands><Trigger action="resume"><FrameRateCommand rate="5"/><FrameRateCommand rate="0" delay="10"/></Trigger></ExternalCommands>""")
                }
                LiveIconArtwork.WEATHER -> weatherBinder()
                LiveIconArtwork.CALENDAR -> Unit
            }
            appendLine("""<Group w="$SIZE" h="$SIZE" layered="true">""")
            if (needsFace(pkg)) appendLine("""<Image src="${FACE.removePrefix("/")}" w="$SIZE" h="$SIZE"/>""")
            else if (!cutout) appendLine(tile)
            appendLine("""<Group x="$start" y="$start" scale="${side / 100f}">""")
            when (live) {
                LiveIconArtwork.CLOCK -> if (outline) clock(ink, base, false) else clock(base, ink, cutout)
                LiveIconArtwork.CALENDAR -> {
                    label(ink, "day", 30, 80, "formatDate('d',#time_sys)")
                    if (outline) dayInterior(base)
                    label(ink, "weekday", 86, 29, "formatDate('EEEE',#time_sys)")
                }
                LiveIconArtwork.WEATHER -> {
                    appendLine("""<Group visibility="#hasReading">""")
                    label(if (outline) ink else base, "degrees", LiveIconFace.TEMPERATURE_Y.toInt(), 41,
                        "round(#temperature)+'°'", LiveIconFace.TEMPERATURE_WIDTH.toInt())
                    appendLine("</Group>")
                }
            }
            appendLine("</Group>")
            if (cutout && live == LiveIconArtwork.CALENDAR) appendLine(tile)
            appendLine("</Group></Icon>")
        }.toByteArray()
    }

    private fun StringBuilder.clock(base: String, ink: String, cutout: Boolean) {
        fun hand(angle: String, width: Float, length: Float) {
            val r = width / 2f
            appendLine("""<Group x="50" y="50" rotation="$angle"><Rectangle x="-$r" y="-${length + r}" w="$width" h="${length + width + 1f}" cornerRadius="$r" fillColor="#$base"/></Group>""")
        }
        hand("#minute*6", LiveIconFace.MINUTE_WIDTH, LiveIconFace.MINUTE_LENGTH)
        hand("#hour12*30+#minute*0.5", LiveIconFace.HOUR_WIDTH, LiveIconFace.HOUR_LENGTH)
        appendLine("""<Circle x="50" y="50" r="${LiveIconFace.HUB}" fillColor="#$base"/>""")
        val mode = if (cutout) """ xfermode="DST_OUT"""" else ""
        appendLine("""<Circle x="50" y="50" r="${LiveIconFace.PIN}" fillColor="#$ink"$mode/>""")
    }

    // MAML Text has no stroke paint. Intersect the current day with four
    // shifted copies by combining their inverses in an isolated layer. Only
    // the interior is repainted, so the date can update without a static PNG.
    private fun StringBuilder.dayInterior(base: String) {
        val inset = LiveIconFace.DAY_STROKE
        val offsets = listOf(0 to 0, -inset to 0, inset to 0, 0 to -inset, 0 to inset)
        val layer = """<Group w="100" h="72" layered="true">"""
        val inverse = """<Rectangle w="100" h="72" fillColor="#$base" xfermode="SRC_OUT"/>"""
        appendLine(layer)
        offsets.forEachIndexed { index, (dx, dy) ->
            appendLine(layer)
            label(base, "dayInset$index", 30 + dy, 80, "formatDate('d',#time_sys)", x = 50 + dx)
            appendLine(inverse)
            appendLine("</Group>")
        }
        appendLine(inverse)
        appendLine("</Group>")
    }

    private fun StringBuilder.label(
        ink: String, name: String, y: Int, size: Int, expression: String, width: Int = 98, x: Int = 50,
    ) {
        appendLine("""<Text name="$name" x="$x" y="$y" align="center" alignV="center" size="$size" fontFamily="mipro-semibold" color="#$ink" textExp="$expression" pivotX="#$name.text_width/2" pivotY="#$name.text_height/2" scale="min(1,$width/max(1,#$name.text_width))"/>""")
    }

    private fun StringBuilder.weatherBinder() {
        appendLine("""<VariableBinders><ContentProviderBinder name="weather_provider" uri="content://weather/actualWeatherData/4" columns="temperature" countName="hasweather">""")
        appendLine("""<Variable name="reading" type="string" column="temperature"/>""")
        appendLine("""<Trigger><VariableCommand name="lastWeather" type="number" expression="#time_sys"/></Trigger></ContentProviderBinder></VariableBinders>""")
        // Keep provider notifications. Only refresh on resume when the last observation is stale.
        val stale = "gt(abs(#time_sys-#lastWeather),600000)"
        appendLine("""<ExternalCommands><Trigger action="init,resume"><BinderCommand name="weather_provider" command="refresh" delay="550" condition="$stale" delayCondition="$stale"/></Trigger></ExternalCommands>""")
        // A null or empty temperature is not a measurement of zero degrees.
        appendLine("""<Var name="temperature" expression="num(strTrim(@reading))"/>""")
        appendLine("""<Var name="hasReading" expression="and(#hasweather,strMatches(strTrim(@reading),'-?[0-9]{1,3}([.][0-9]+)?'),ge(#temperature,-100),le(#temperature,150))"/>""")
    }
}

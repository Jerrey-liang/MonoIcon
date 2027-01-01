package com.jerrey.monoicon.hook

import android.app.ActivityManager
import android.content.Context
import android.content.pm.PackageManager
import android.graphics.Rect
import android.graphics.drawable.Drawable
import android.os.Build
import com.jerrey.monoicon.config.EffectiveIconStyle
import com.jerrey.monoicon.config.ArtworkCutoutTarget
import com.jerrey.monoicon.config.IconArtwork
import com.jerrey.monoicon.config.IconSource
import com.jerrey.monoicon.config.IconSourceGroups
import com.jerrey.monoicon.logging.LogcatLogger
import com.jerrey.monoicon.logging.logd
import com.jerrey.monoicon.logging.logi
import com.jerrey.monoicon.logging.logw
import com.jerrey.monoicon.theme.archive.LiveIconManifest
import com.jerrey.monoicon.theme.archive.ThemeIconZip
import com.jerrey.monoicon.theme.mask.MaskStrategy
import com.jerrey.monoicon.theme.mask.PackageIconEligibility
import com.jerrey.monoicon.theme.mask.PerfectIcons
import com.jerrey.monoicon.theme.nightMode
import com.jerrey.monoicon.theme.render.ArtworkPalette
import com.jerrey.monoicon.theme.render.IconAppearance
import com.jerrey.monoicon.theme.render.LiveIconArtwork
import com.jerrey.monoicon.theme.render.LiveIconFace
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.runBlocking
import java.io.File
import java.io.IOException
import java.nio.file.Files
import java.nio.file.StandardCopyOption.ATOMIC_MOVE
import java.nio.file.StandardCopyOption.REPLACE_EXISTING
import java.security.MessageDigest
import java.util.HexFormat
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicReference

/** A full scan controls which packages to visit, independently of PNG invalidation. */
internal class ThemeRenderPlan(
    private val changedPackages: Set<String>,
    fullScan: Boolean = false,
    private val forceRefresh: Boolean = false,
    private val modeSwitch: Boolean = false,
) {
    val full = fullScan || forceRefresh
    val selection = if (full) null else changedPackages
    fun redraw(pkg: String) = forceRefresh || pkg in changedPackages

    /** Bound peak APK and bitmap memory. Ordinary scans and idle prewarming stay single-threaded. */
    fun parallelSwitch(packages: Int, cores: Int, heapBytes: Long): Boolean =
        modeSwitch && full && packages >= 16 && cores >= 2 && heapBytes >= 192L * 1024 * 1024
}

internal object HyperOs4ThemeRenderer {
    private const val SIZE = LiveIconManifest.SIZE
    private const val TAG = "MonoIcon.ThemeArchive"

    /** Changes affecting any installed icon, including per-app overrides. */
    fun signature(context: Context, settings: HyperOs4RenderSettings): String {
        return digest(environment(context, settings), settings.style.signature())
    }

    /**
     * A null selection reconciles the entire launcher catalog. A refresh also rebuilds
     * cached PNGs, which can contain raw fallback artwork after a transient source failure.
     * Retain package invalidation even if the event was batched with a full scan.
     * An absent package has an empty entry map, so the installer can remove all its old entries.
     */
    @Synchronized
    fun render(
        context: Context, directory: File, plan: ThemeRenderPlan,
        isCurrent: () -> Boolean = { true },
        settings: HyperOs4RenderSettings = HyperOs4RenderSettings.current(context),
    ): Map<String, Map<String, File>>? {
        if (!isCurrent()) return null
        val packages = plan.selection
        require(packages == null || packages.all { ThemeIconZip.validPackage(it) }) {
            "Sync request contains an invalid package name"
        }
        val pm = context.packageManager
        val catalog = if (packages == null) launcherActivities(pm).groupBy { it.packageName }.toMutableMap()
            else packages.associateWith { launcherActivities(pm, it) }.toMutableMap()
        check(packages != null || catalog.isNotEmpty()) { "Launcher catalog unavailable" }
        // A package-only sync must not erase an installed deep shortcut just because
        // queryIntentActivities returned nothing. Missing/disabled targets still prune normally.
        val shortcuts = mutableMapOf<String, HyperOs4Shortcut>()
        for ((pkg, shortcut) in HyperOs4Shortcut.catalog) {
            if ((packages != null && pkg !in packages) || !catalog[pkg].isNullOrEmpty()) continue
            val target = shortcut.resolve(pm) ?: continue
            catalog[pkg] = listOf(target)
            shortcuts[pkg] = shortcut
        }
        val environment = environment(context, settings)
        logd(TAG) {
            "Launcher catalog packages=${catalog.size} activities=${catalog.values.sumOf { it.size }} " +
                "theme=${settings.style.theme} engine=${settings.style.engine} variant=${settings.style.variant} " +
                "foreground=${settings.foreground.toUInt().toString(16)} background=${settings.background.toUInt().toString(16)}"
        }
        check(directory.mkdirs() || directory.isDirectory) { "Could not access the icon rendering workspace" }
        val dark = nightMode(settings.configuration.uiMode) == true
        val batch = Files.createTempDirectory(directory.toPath(), "icons-").toFile()
        val cache = ThemePngCache.forMode(context.cacheDir, batch, dark)
        val alternate = ThemePngCache.forMode(context.cacheDir, batch, !dark)
        val firstSourceFailure = AtomicReference<IOException?>()
        val cached = AtomicInteger()
        val themedCount = AtomicInteger()
        val rawFallback = AtomicInteger()
        val sourcesDisabled = AtomicInteger()
        val loadFailures = AtomicInteger()
        val runtime = Runtime.getRuntime()
        val parallel = plan.parallelSwitch(catalog.size, runtime.availableProcessors(), runtime.maxMemory()) &&
            context.getSystemService(ActivityManager::class.java)?.isLowRamDevice == false
        logd(TAG) { "Render mode dark=$dark concurrent=$parallel" }
        val output = renderPackages(catalog.keys.toList(), parallel, isCurrent) { pkg, writer ->
            val activities = catalog.getValue(pkg)
            val redraw = plan.redraw(pkg)
            // A package event or an explicit rebuild also invalidates any fallback
            // cached under the other mode. Ordinary switches preserve both sets.
            if (redraw || activities.isEmpty()) alternate.retain(pkg, emptySet())
            if (activities.isEmpty()) {
                logd(TAG) { "package=$pkg no visible launcher activities, removing indexed entries" }
                cache.retain(pkg, emptySet())
                return@renderPackages emptyMap()
            }
            val app = activities.first().applicationInfo
            val shortcut = shortcuts[pkg]
            val apk = pm.getPackageInfo(pkg, PackageManager.PackageInfoFlags.of(0))
            val appearance = settings.appearance(pkg, app)
            val nonSystemApp = IconSourceGroups.isNonSystemApp(app, pkg)
            val usesPerfectIcons = appearance.artwork == null && IconSource.PERFECT_ICONS in appearance.sourceChain.enabled &&
                PerfectIcons.isSupported(context, pkg)
            val stamp = apkStamp(environment, appearance, apk.longVersionCode,
                apk.lastUpdateTime, app.publicSourceDir, app.splitPublicSourceDirs, nonSystemApp)
            // With only one activity both primary selection and the package fallback are fixed.
            val main = activities.singleOrNull()?.name ?: pm.getLaunchIntentForPackage(pkg)?.component?.className
            logd(TAG) {
                "package=$pkg main=$main activities=${activities.size} force=$redraw " +
                    "sources=${appearance.sourceChain.encode()} artwork=${appearance.artwork} perfectAvailable=$usesPerfectIcons " +
                    "roundness=${appearance.roundnessPercent} size=${appearance.sizePercent}"
            }
            val icons = lazy { HyperOs4ApkIcons(context, app, settings.configuration) }
            val byActivity = linkedMapOf<String, File>()
            val keep = mutableSetOf<String>()
            val primary = activities.firstOrNull { it.name == main } ?: activities.first()
            val liveCandidate = LiveIconArtwork.forPackage(pkg) != null &&
                (appearance.artwork == IconArtwork.HYPER_OS || IconSource.HYPER_OS in appearance.sourceChain.enabled)
            var livePalette: ArtworkPalette? = null
            fun renderPng(
                identity: String, key: String, packageDefault: Boolean, perfectOnly: Boolean = false,
                recover: () -> Drawable? = { null },
                load: () -> Drawable,
            ): File? {
                var hit = true
                // Only refresh the quiet snapshot on a requested scan. The descriptor
                // handles later time and weather changes without rewriting the archive.
                val refreshLive = liveCandidate && identity == "$pkg/${primary.name}"
                val force = redraw || refreshLive
                return cache.png(pkg, key, force = force) { file ->
                    hit = false
                    logd(TAG) { "icon=$identity cache=${if (force) "bypass" else "miss"} packageDefault=$packageDefault" }
                    val raw = try {
                        load()
                    } catch (failure: Exception) {
                        val reason = "Could not load the APK icon for $identity"
                        firstSourceFailure.compareAndSet(null, IOException(reason, failure))
                        loadFailures.incrementAndGet()
                        logw(TAG, reason, failure)
                        runCatching(recover).onFailure { logw(TAG, "Fallback load failed for $identity", it) }.getOrNull()
                    }
                    val themed = settings.build(context, raw, identity, packageDefault, SIZE, appearance, nonSystemApp)
                    if (shortcut != null && themed == null) return@png false
                    if (refreshLive) livePalette = themed?.drawable?.livePalette
                    if (perfectOnly && themed?.source != MaskStrategy.SOURCE_PERFECT_ICONS) {
                        logd(TAG) { "icon=$identity no dedicated package artwork, use launcher activity" }
                        return@png false
                    }
                    val drawable = themed?.drawable ?: raw
                    if (drawable == null) {
                        logw(TAG, "icon=$identity skipped, no usable source or original")
                        return@png false
                    }
                    try {
                        writer.write(drawable, file, SIZE, SIZE)
                    } catch (failure: Exception) {
                        throw IOException("Could not write the PNG for $identity", failure)
                    }
                    when {
                        themed != null -> themedCount.incrementAndGet()
                        appearance.sourceChain.enabled.isEmpty() -> sourcesDisabled.incrementAndGet()
                        else -> rawFallback.incrementAndGet()
                    }
                    logd(TAG) {
                        val source = when {
                            themed != null -> MaskStrategy.iconSource(themed.source)?.name ?: "UNKNOWN"
                            appearance.sourceChain.enabled.isEmpty() -> "ORIGINAL_DISABLED"
                            else -> "ORIGINAL_FALLBACK"
                        }
                        "icon=$identity source=$source raw=${raw?.javaClass?.simpleName} bytes=${file.length()}"
                    }
                    true
                }?.also {
                    if (hit) {
                        cached.incrementAndGet()
                        logd(TAG) { "icon=$identity cache=hit key=${key.take(12)}" }
                    }
                    keep += key
                }
            }
            val packageIcon: File?
            try {
                // An explicit launcher activity can have different artwork from the application.
                // Keep the activity fallback if the bundled package artwork is unusable.
                packageIcon = if (shortcut == null && usesPerfectIcons && !PackageIconEligibility.allowsPerfectIcons(primary) { true }) {
                    val key = digest(pkg, "package", stamp, app.icon.toString(), app.theme.toString())
                    renderPng(pkg, key, packageDefault = true, perfectOnly = true) { icons.value.applicationDrawable() }
                } else null
                for (activity in activities) {
                    if (!isCurrent()) return@renderPackages null
                    val cls = activity.name
                    val packageDefault = shortcut != null ||
                        PackageIconEligibility.allowsPerfectIcons(activity) { activity === primary }
                    val key = digest(pkg, cls, stamp, packageDefault.toString(), activity.iconResource.toString(), activity.themeResource.toString())
                    val png = renderPng("$pkg/$cls", key, packageDefault,
                        recover = { pm.getDrawable(pkg, activity.iconResource, app) }) { icons.value.drawable(activity) }
                        ?: continue
                    byActivity[cls] = png
                }
            } finally {
                if (icons.isInitialized()) icons.value.close()
            }
            var face: File? = null
            val colors = livePalette
            val descriptor = if (colors != null && colors.glyphAlpha != 0) {
                val plate = IconAppearance(appearance.roundnessPercent, appearance.sizePercent)
                    .contentBounds(Rect(0, 0, SIZE, SIZE)).width()
                if (LiveIconManifest.needsFace(pkg)) {
                    val kind = requireNotNull(LiveIconArtwork.forPackage(pkg))
                    face = File.createTempFile("face-", ".png", directory).also { file ->
                        writer.write(file, SIZE, SIZE) { canvas ->
                            LiveIconFace().drawTile(kind, canvas, SIZE, plate, appearance.roundnessPercent,
                                appearance.borderPercent, colors.ink, colors.plate, colors.throughToWallpaper, colors.outline)
                        }
                    }
                }
                File.createTempFile("live-", ".xml", directory).apply {
                    writeBytes(LiveIconManifest.create(pkg, colors, plate, appearance.roundnessPercent, appearance.borderPercent))
                }
            } else null
            val entries = shortcut?.entries(byActivity)
                ?: ThemeIconEntries.entries(pkg, primary.name, byActivity, packageIcon, descriptor, face)
            logd(TAG) { "package=$pkg archiveEntries=${entries.keys}" }
            cache.retain(pkg, keep)
            entries
        } ?: return null
        // Count source PNGs before package and activity aliases point at the same file.
        logi(TAG, "Rendered packages=${catalog.size} empty=${output.values.count { it.isEmpty() }} " +
            "cached=$cached themed=$themedCount rawFallback=$rawFallback sourcesDisabled=$sourcesDisabled " +
            "loadFailures=$loadFailures entries=${output.values.sumOf { it.size }}")
        if (packages == null && output.values.all { it.isEmpty() }) {
            val reason = if (firstSourceFailure.get() == null) "No launcher icon produced a usable glyph"
                else "No icons were rendered for the ${catalog.size} launcher apps"
            throw IOException(reason, firstSourceFailure.get())
        }
        if (packages == null) {
            cache.retainPackages(catalog.keys)
            alternate.retainPackages(catalog.keys)
        }
        return output.takeIf { isCurrent() }
    }

    /** Each worker owns its writer and exclusive package directories. The archive worker
     * waits for both before pruning, installing, or deleting the staging directory. */
    internal fun renderPackages(
        names: List<String>,
        parallel: Boolean,
        isCurrent: () -> Boolean,
        render: (String, ThemePngWriter) -> Map<String, File>?,
    ): Map<String, Map<String, File>>? {
        val results = arrayOfNulls<Map<String, File>>(names.size)
        val next = AtomicInteger()
        val stopped = AtomicBoolean()
        fun consume(active: () -> Boolean) = ThemePngWriter().use { writer ->
            while (!stopped.get() && active()) {
                val index = next.getAndIncrement()
                if (index >= names.size) break
                val entries = if (isCurrent()) render(names[index], writer) else null
                if (entries == null) {
                    stopped.set(true)
                    break
                }
                results[index] = entries
            }
        }
        if (parallel) {
            val label = LogcatLogger.currentScope ?: "theme-mode"
            runBlocking {
                launch(Dispatchers.Default) {
                    LogcatLogger.scoped(label) { consume { isActive } }
                }
                consume { isActive }
            }
        } else consume { true }
        if (stopped.get() || !isCurrent()) return null
        return names.indices.associate { names[it] to checkNotNull(results[it]) }
    }

    private fun environment(context: Context, settings: HyperOs4RenderSettings): String {
        val module = context.packageManager.getPackageInfo(context.packageName, PackageManager.PackageInfoFlags.of(0))
        // Exclude theme/configuration sequence counters. Applying our own ZIP changes them.
        val qualifiers = with(settings.configuration) {
            listOf(mcc, mnc, locales.toLanguageTags(), layoutDirection, densityDpi, screenLayout,
                screenWidthDp, screenHeightDp, smallestScreenWidthDp, orientation, uiMode, colorMode,
                touchscreen, keyboard, keyboardHidden, hardKeyboardHidden, navigation, navigationHidden,
                fontScale, fontWeightAdjustment, grammaticalGender).joinToString("/")
        }
        return digest("monoicon-theme-192-v12-removable-system", PerfectIcons.UPSTREAM_COMMIT, Build.FINGERPRINT, module.longVersionCode.toString(),
            module.lastUpdateTime.toString(), qualifiers, settings.style.theme, settings.style.engine,
            settings.style.variant, settings.foreground.toString(), settings.background.toString())
    }

    internal fun apkStamp(environment: String, appearance: EffectiveIconStyle, version: Long, updated: Long,
                          base: String, splits: Array<String>?, nonSystemApp: Boolean): String =
        digest(environment, appearance.sourceChain.encode(), appearance.artwork?.id.orEmpty(), appearance.roundnessPercent.toString(),
            appearance.sizePercent.toString(), appearance.borderPercent.toString(),
            appearance.generatedArtworkRoundnessPercent.toString(),
            appearance.generatedArtworkFollowIconRoundness.toString(),
            appearance.activeCutout?.takeUnless { it == ArtworkCutoutTarget.ICON_BACKGROUND_SOLID && !nonSystemApp }?.id.orEmpty(),
            if (appearance.activeCutout == ArtworkCutoutTarget.ICON_BACKGROUND_TRANSLUCENT)
                appearance.artworkCutoutTransparency.toString() else "",
            version.toString(), updated.toString(), base, *splits.orEmpty())

    private fun digest(vararg parts: String): String {
        val bytes = parts.joinToString("") { "${it.length}:$it" }.toByteArray(Charsets.UTF_8)
        return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes))
    }
}

/** Case-sensitive Xiaomi IconCustomizer ZIP lookup, including activities outside their app namespace. */
internal object ThemeIconEntries {
    fun entries(
        pkg: String, main: String?, rendered: Map<String, File>, packageIcon: File? = null,
        liveManifest: File? = null, liveFace: File? = null,
    ): Map<String, File> = buildMap {
        val fallback = packageIcon ?: rendered[main] ?: rendered.values.firstOrNull() ?: return@buildMap
        val prefix = ThemeIconZip.DRAWABLES
        put("$prefix$pkg.png", fallback)
        for ((activity, file) in rendered) {
            val path = prefix + ThemeIconZip.activityIconFileName(pkg, activity)
            if (ThemeIconZip.isValidIconPath(pkg, path)) put(path, file)
            else logd("MonoIcon.ThemeArchive") { "Skipped unrepresentable alias package=$pkg length=${activity.length}" }
        }
        if (liveManifest != null && main != null && main in rendered) {
            val quiet = rendered.getValue(main)
            fun addLive(directory: String) {
                if (!LiveIconManifest.validPath(pkg, directory + LiveIconManifest.XML)) return
                put(directory + LiveIconManifest.XML, liveManifest)
                put(directory + LiveIconManifest.QUIET, quiet)
                if (liveFace != null) put(directory + LiveIconManifest.FACE, liveFace)
            }
            if (packageIcon == null) addLive(LiveIconManifest.directory(pkg))
            addLive(LiveIconManifest.directory(pkg, main))
        }
    }
}

/** The installer owns the staged hard links. Replacing or pruning the cache leaves them readable. */
internal class ThemePngCache(root: File, batch: File) {
    private val root = root
    private val batch = batch

    companion object {
        fun forMode(cacheDir: File, batch: File, dark: Boolean) = ThemePngCache(
            File(cacheDir, if (dark) "hyperos-theme-png-night" else "hyperos-theme-png"), batch,
        )
    }

    fun png(pkg: String, key: String, force: Boolean, render: (File) -> Boolean): File? {
        val directory = File(root, pkg)
        check(directory.mkdirs() || directory.isDirectory) { "Could not create the icon cache for $pkg" }
        val cached = File(directory, "$key.png")
        if (force || !ThemeIconZip.isRenderedPng(cached)) {
            val temp = File.createTempFile(".render-", ".tmp", directory)
            try {
                if (!render(temp)) return null
                check(ThemeIconZip.isRenderedPng(temp)) { "Incomplete rendered icon" }
                Files.move(temp.toPath(), cached.toPath(), ATOMIC_MOVE, REPLACE_EXISTING)
            } finally {
                temp.delete()
            }
        }
        val staged = File(batch, cached.name)
        try {
            Files.createLink(staged.toPath(), cached.toPath())
        } catch (_: IOException) {
            cached.copyTo(staged)
        }
        return staged
    }

    fun retain(pkg: String, keys: Set<String>) {
        val directory = File(root, pkg)
        directory.listFiles()?.forEach { if (it.nameWithoutExtension !in keys) it.delete() }
        if (keys.isEmpty()) directory.delete()
    }

    fun retainPackages(packages: Set<String>) {
        root.listFiles()?.filter { it.name !in packages }?.forEach { it.deleteRecursively() }
    }
}

package com.jerrey.monoicon.hook

import android.content.Context
import android.content.pm.PackageManager
import android.graphics.drawable.Drawable
import android.os.Build
import com.jerrey.monoicon.config.EffectiveIconStyle
import com.jerrey.monoicon.config.IconSource
import com.jerrey.monoicon.logging.logw
import com.jerrey.monoicon.theme.archive.ThemeIconZip
import com.jerrey.monoicon.theme.mask.MaskStrategy
import com.jerrey.monoicon.theme.mask.PackageIconEligibility
import com.jerrey.monoicon.theme.mask.PerfectIcons
import java.io.File
import java.io.IOException
import java.nio.file.Files
import java.nio.file.StandardCopyOption.ATOMIC_MOVE
import java.nio.file.StandardCopyOption.REPLACE_EXISTING
import java.security.MessageDigest
import java.util.HexFormat

/** A full scan controls which packages to visit, independently of PNG invalidation. */
internal class ThemeRenderPlan(
    private val changedPackages: Set<String>,
    fullScan: Boolean = false,
    private val forceRefresh: Boolean = false,
) {
    val full = fullScan || forceRefresh
    val selection = if (full) null else changedPackages
    fun redraw(pkg: String) = forceRefresh || pkg in changedPackages
}

internal object HyperOs4ThemeRenderer {
    private const val SIZE = 192
    private const val TAG = "MonoIcon.ThemeArchive"

    /** Changes affecting any installed icon, including per-app overrides. */
    fun signature(context: Context): String {
        val settings = HyperOs4RenderSettings.current(context)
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
        perfectPackages: Set<String> = PerfectIcons.cachedPackages(context),
        isCurrent: () -> Boolean = { true },
    ): Map<String, Map<String, File>>? {
        if (!isCurrent()) return null
        val packages = plan.selection
        require(packages == null || packages.all { ThemeIconEntries.validPackage(it) }) {
            "Sync request contains an invalid package name"
        }
        val pm = context.packageManager
        val catalog = if (packages == null) launcherActivities(pm).groupBy { it.packageName }
            else packages.associateWith { launcherActivities(pm, it) }
        check(packages != null || catalog.isNotEmpty()) { "Launcher catalog unavailable" }
        val settings = HyperOs4RenderSettings.current(context)
        val environment = environment(context, settings)
        check(directory.mkdirs() || directory.isDirectory) { "Could not access the icon rendering workspace" }
        val cache = ThemePngCache(File(context.cacheDir, "hyperos-theme-png"),
            Files.createTempDirectory(directory.toPath(), "icons-").toFile())
        val output = mutableMapOf<String, Map<String, File>>()
        var firstSourceFailure: IOException? = null
        for ((pkg, activities) in catalog) {
            if (!isCurrent()) return null
            if (activities.isEmpty()) {
                output[pkg] = emptyMap()
                cache.retain(pkg, emptySet())
                continue
            }
            val redraw = plan.redraw(pkg)
            val app = activities.first().applicationInfo
            val apk = pm.getPackageInfo(pkg, PackageManager.PackageInfoFlags.of(0))
            val appearance = settings.appearance(pkg)
            val usesPerfectIcons = IconSource.PERFECT_ICONS in appearance.sourceChain.enabled &&
                PerfectIcons.isSupported(context, pkg)
            val perfectRevision = PerfectIcons.UPSTREAM_COMMIT.takeIf { usesPerfectIcons && pkg in perfectPackages }.orEmpty()
            val stamp = apkStamp(environment, appearance, apk.longVersionCode,
                apk.lastUpdateTime, app.publicSourceDir, app.splitPublicSourceDirs)
            val main = pm.getLaunchIntentForPackage(pkg)?.component?.className
            val icons = lazy { HyperOs4ApkIcons(context, app, settings.configuration) }
            val byActivity = linkedMapOf<String, File>()
            val keep = mutableSetOf<String>()
            fun renderPng(
                identity: String, key: String, packageDefault: Boolean, perfectOnly: Boolean = false,
                recover: () -> Drawable? = { null },
                load: () -> Drawable,
            ): File? {
                val retryPerfect = packageDefault && usesPerfectIcons && perfectRevision.isEmpty()
                return cache.png(pkg, key, force = redraw || retryPerfect) { file ->
                    val raw = try {
                        load()
                    } catch (failure: Exception) {
                        val reason = "Could not load the APK icon for $identity"
                        if (firstSourceFailure == null) firstSourceFailure = IOException(reason, failure)
                        logw(TAG, "$reason: ${failure.message ?: failure.javaClass.simpleName}")
                        runCatching(recover).getOrNull()
                    }
                    val themed = settings.build(context, raw, identity, packageDefault, SIZE)
                    if (perfectOnly && themed?.source != MaskStrategy.SOURCE_PERFECT_ICONS) return@png false
                    val drawable = themed?.drawable ?: raw ?: return@png false
                    try {
                        drawable.writeHyperOsPng(file, SIZE, SIZE)
                    } catch (failure: Exception) {
                        throw IOException("Could not write the PNG for $identity", failure)
                    }
                    true
                }?.also { keep += key }
            }
            val primary = activities.firstOrNull { it.name == main } ?: activities.first()
            val packageIcon: File?
            try {
                // An explicit launcher activity can have different artwork from the application.
                // Keep its usual package fallback until Perfect Icons actually resolves.
                packageIcon = if (usesPerfectIcons && !PackageIconEligibility.usesApplicationIcon(primary)) {
                    val key = digest(pkg, "package", stamp, perfectRevision, app.icon.toString(), app.theme.toString())
                    renderPng(pkg, key, packageDefault = true, perfectOnly = true) { icons.value.applicationDrawable() }
                } else null
                for (activity in activities) {
                    if (!isCurrent()) return null
                    val cls = activity.name
                    val packageDefault = PackageIconEligibility.usesApplicationIcon(activity)
                    val revision = if (packageDefault) perfectRevision else ""
                    val key = digest(pkg, cls, stamp, revision, activity.iconResource.toString(), activity.themeResource.toString())
                    val png = renderPng("$pkg/$cls", key, packageDefault,
                        recover = { pm.getDrawable(pkg, activity.iconResource, app) }) { icons.value.drawable(activity) }
                        ?: continue
                    byActivity[cls] = png
                }
            } finally {
                if (icons.isInitialized()) icons.value.close()
            }
            output[pkg] = ThemeIconEntries.entries(pkg, main, byActivity, packageIcon)
            cache.retain(pkg, keep)
        }
        if (packages == null && output.values.all { it.isEmpty() }) {
            val reason = if (firstSourceFailure == null) "No launcher icon produced a usable glyph"
                else "No icons were rendered for the ${catalog.size} launcher apps"
            throw IOException(reason, firstSourceFailure)
        }
        if (packages == null) cache.retainPackages(catalog.keys)
        return output.takeIf { isCurrent() }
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
        return digest("monoicon-theme-192-v1", Build.FINGERPRINT, module.longVersionCode.toString(),
            module.lastUpdateTime.toString(), qualifiers, settings.style.theme, settings.style.engine,
            settings.style.variant, settings.foreground.toString(), settings.background.toString())
    }

    internal fun apkStamp(environment: String, appearance: EffectiveIconStyle, version: Long, updated: Long,
                          base: String, splits: Array<String>?): String =
        digest(environment, appearance.sourceChain.encode(), appearance.roundnessPercent.toString(),
            appearance.sizePercent.toString(), appearance.borderPercent.toString(),
            appearance.generatedArtworkRoundnessPercent.toString(),
            appearance.generatedArtworkFollowIconRoundness.toString(),
            version.toString(), updated.toString(), base, *splits.orEmpty())

    private fun digest(vararg parts: String): String {
        val bytes = parts.joinToString("") { "${it.length}:$it" }.toByteArray(Charsets.UTF_8)
        return HexFormat.of().formatHex(MessageDigest.getInstance("SHA-256").digest(bytes))
    }
}

/** Case-sensitive Xiaomi IconCustomizer ZIP lookup, including activities outside their app namespace. */
internal object ThemeIconEntries {
    private val packagePattern = Regex("[A-Za-z_][A-Za-z0-9_]*(?:\\.[A-Za-z_][A-Za-z0-9_]*)*")

    fun validPackage(pkg: String): Boolean = pkg.length <= 255 && packagePattern.matches(pkg)

    fun entries(
        pkg: String, main: String?, rendered: Map<String, File>, packageIcon: File? = null,
    ): Map<String, File> = buildMap {
        val fallback = packageIcon ?: rendered[main] ?: rendered.values.firstOrNull() ?: return@buildMap
        val prefix = ThemeIconZip.DRAWABLES
        put("$prefix$pkg.png", fallback)
        for ((activity, file) in rendered) {
            val cls = if (activity.startsWith('.')) pkg + activity else activity
            val name = if (cls.startsWith("$pkg.")) cls else "$pkg#$cls"
            val path = "$prefix$name.png"
            if (ThemeIconZip.isValidIconPath(pkg, path)) put(path, file)
        }
    }
}

/** The installer owns the staged hard links. Replacing or pruning the cache leaves them readable. */
internal class ThemePngCache(root: File, batch: File) {
    private val root = root
    private val batch = batch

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

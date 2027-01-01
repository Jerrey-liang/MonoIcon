package com.jerrey.monoicon.ui.screens

import android.annotation.SuppressLint
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.pm.ActivityInfo
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.drawable.AdaptiveIconDrawable
import android.graphics.drawable.Drawable
import android.util.LruCache
import com.jerrey.monoicon.config.IconArtwork
import com.jerrey.monoicon.config.IconSourceGroups
import com.jerrey.monoicon.image.DrawableConverter
import com.jerrey.monoicon.theme.mask.AospMonochromeMaskStrategy
import com.jerrey.monoicon.theme.mask.ApkIconArtwork
import com.jerrey.monoicon.theme.mask.HyperOsIconArtwork
import com.jerrey.monoicon.theme.mask.LabMonochromeExtractor
import com.jerrey.monoicon.theme.mask.LawniconsAssetSource
import com.jerrey.monoicon.theme.mask.PackageIconEligibility
import com.jerrey.monoicon.theme.mask.PerfectIcons
import java.text.Collator
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.sync.Semaphore
import kotlinx.coroutines.sync.withPermit
import kotlinx.coroutines.withContext

/** One desktop-launchable package, with its launcher component and actual resource availability. */
data class LawniconsApp(
    val packageName: String,
    val label: String,
    val identity: String,
    val hasNativeMonochrome: Boolean = false,
    val hasLawnicons: Boolean = false,
    val hasPerfectIcons: Boolean = false,
    val hasHyperOsArtwork: Boolean = false,
)

/** Package queries and icon generation never run on the Compose/UI thread. */
object LawniconsAppsRepository {
    private val previewWorkers = Semaphore(2)
    private val cacheLock = Any()
    private var previewGeneration = 0L
    private data class OriginalIconKey(
        val generation: Long,
        val identity: String,
        val size: Int,
        val configuration: Configuration,
    )
    private val originalIcons = object : LruCache<OriginalIconKey, Bitmap>(4 * 1024 * 1024) {
        override fun sizeOf(key: OriginalIconKey, value: Bitmap): Int = value.allocationByteCount
    }

    /** An old in-flight render cannot repopulate the current cache after a reload. */
    fun invalidatePreviews() {
        synchronized(cacheLock) {
            previewGeneration++
            originalIcons.evictAll()
            IconStylePreviewRepository.invalidateExamples()
        }
    }

    /** Compare both raw images at the same scale, before the list's legacy-icon wrapper. */
    internal suspend fun loadArtworkThumbnails(context: Context, app: LawniconsApp) = withContext(Dispatchers.IO) {
        val original = runCatching {
            val source = ApkIconArtwork.load(context.packageManager, app.identity)
            DrawableConverter.renderToBitmap(source, context.resources.getDimensionPixelSize(android.R.dimen.app_icon_size))
        }.getOrNull()
        mapOf(IconArtwork.APK to original, IconArtwork.HYPER_OS to HyperOsIconArtwork.load(app.identity))
    }

    /** List artwork uses the APK's original layers and the framework adaptive mask. */
    suspend fun loadOriginalIcon(context: Context, app: LawniconsApp): Bitmap? = withContext(Dispatchers.IO) {
        previewWorkers.withPermit {
            currentCoroutineContext().ensureActive()
            val resources = context.resources
            val size = resources.getDimensionPixelSize(android.R.dimen.app_icon_size).coerceAtLeast(1)
            val configuration = Configuration(resources.configuration)
            val key = synchronized(cacheLock) {
                OriginalIconKey(previewGeneration, app.identity, size, configuration).also {
                    originalIcons.get(it)?.let { cached -> return@withPermit cached }
                }
            }
            val source = runCatching { ApkIconArtwork.load(context.packageManager, app.identity) }
                .getOrElse { context.packageManager.defaultActivityIcon.mutate() }
            val drawable = prepareOriginalIcon(source, size)
            Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888).also { bitmap ->
                drawable.setBounds(0, 0, size, size)
                drawable.draw(Canvas(bitmap))
                currentCoroutineContext().ensureActive()
                synchronized(cacheLock) {
                    if (key.generation == previewGeneration) originalIcons.put(key, bitmap)
                }
            }
        }
    }

    // Package overrides apply to every activity, so show one stable launcher entry per package.
    // The manifest's MAIN/LAUNCHER query exposes desktop apps without broad package visibility.
    @SuppressLint("QueryPermissionsNeeded")
    suspend fun loadLauncherApps(context: Context): List<LawniconsApp> = withContext(Dispatchers.IO) {
        val appContext = context.applicationContext
        LawniconsAssetSource.init(appContext)
        val pm = appContext.packageManager
        val launchers = queryLauncherEntries(pm)
        val apps = launchers.map { entry ->
            currentCoroutineContext().ensureActive()
            val info = entry.activityInfo
            val pkg = info.packageName
            val identity = ComponentName(pkg, info.name).flattenToString()
            val label = runCatching { entry.loadLabel(pm).toString() }.getOrDefault(pkg).ifBlank { pkg }
            val app = LawniconsApp(pkg, label, identity)
            readAppResources(appContext, app, info)
        }
        val collator = Collator.getInstance()
        apps.sortedWith { first, second ->
            collator.compare(first.label, second.label).takeIf { it != 0 }
                ?: first.packageName.compareTo(second.packageName)
        }
    }

    /** Refresh restored detail metadata without depending on the selected source or generated masks. */
    suspend fun loadAppResources(context: Context, app: LawniconsApp): LawniconsApp = withContext(Dispatchers.IO) {
        val appContext = context.applicationContext
        LawniconsAssetSource.init(appContext)
        currentCoroutineContext().ensureActive()
        val pm = appContext.packageManager
        val intent = Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER).setPackage(app.packageName)
        val launchers = queryLauncherActivities(pm, intent)
        if (launchers.isEmpty()) {
            IconSourceGroups.invalidate(app.packageName)
            app.copy(hasNativeMonochrome = false, hasLawnicons = false, hasPerfectIcons = false,
                hasHyperOsArtwork = false)
        } else {
            val entry = selectRepresentativeLauncher(pm, app.packageName, launchers)
            val info = entry.activityInfo
            val refreshed = app.copy(
                label = runCatching { entry.loadLabel(pm).toString() }.getOrDefault(app.packageName)
                    .ifBlank { app.packageName },
                identity = ComponentName(info.packageName, info.name).flattenToString(),
            )
            readAppResources(appContext, refreshed, info)
        }
    }

    /** Worker-only desktop entries, shared by the app list and generated-border preview. */
    internal fun queryLauncherEntries(pm: PackageManager) =
        queryLauncherActivities(pm, Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER))
            .groupBy { it.activityInfo.packageName }
            .map { (pkg, entries) -> selectRepresentativeLauncher(pm, pkg, entries) }

    private fun queryLauncherActivities(pm: PackageManager, intent: Intent) =
        pm.queryIntentActivities(intent, PackageManager.ResolveInfoFlags.of(0))
            .filter { it.activityInfo?.let { info ->
                // The query already applies user overrides. ActivityInfo.enabled holds the manifest default.
                info.applicationInfo.enabled && info.exported
            } == true }

    private fun selectRepresentativeLauncher(
        pm: PackageManager,
        packageName: String,
        entries: List<android.content.pm.ResolveInfo>,
    ): android.content.pm.ResolveInfo {
        // With no alternative entry, the preferred lookup can only return this entry or fall back to it.
        if (entries.size == 1) return entries.single()
        val preferred = runCatching { pm.getLaunchIntentForPackage(packageName)?.component }.getOrNull()
        return preferred?.let { component ->
            entries.firstOrNull { entry ->
                val info = entry.activityInfo
                info.packageName == component.packageName && info.name == component.className
            }
        } ?: entries.first()
    }

    private fun readAppResources(context: Context, app: LawniconsApp, activity: ActivityInfo): LawniconsApp {
        IconSourceGroups.observe(app.packageName, activity.applicationInfo)
        val native = runCatching {
            hasUsableNativeMonochrome(ApkIconArtwork.load(context.packageManager, app.packageName, activity))
        }.getOrDefault(false)
        return app.copy(
            hasNativeMonochrome = native,
            hasLawnicons = LawniconsAssetSource.hasAvailableMask(app.identity),
            hasPerfectIcons = PackageIconEligibility.allowsPerfectIcons(activity) { true } &&
                PerfectIcons.isSupported(context, app.packageName),
            hasHyperOsArtwork = HyperOsIconArtwork.load(app.identity) != null,
        )
    }

    /** Match the render pipeline: empty and solid monochrome placeholders are not authored sources. */
    internal fun hasUsableNativeMonochrome(source: Drawable): Boolean {
        val adaptive = source as? AdaptiveIconDrawable ?: return false
        val size = maxOf(source.intrinsicWidth, source.intrinsicHeight).coerceAtLeast(1)
        val candidate = DrawableConverter.getMonochromeLayer(adaptive)?.let {
            LabMonochromeExtractor.extractPixelNativeMonochrome(it, size)
        } ?: return false
        return try {
            AospMonochromeMaskStrategy.hasUsableGlyph(candidate)
        } finally {
            candidate.recycle()
        }
    }

    internal fun prepareOriginalIcon(source: Drawable, size: Int): Drawable =
        if (source is AdaptiveIconDrawable) source
        else DrawableConverter.wrapAospLegacyIcon(source, size) ?: source

}

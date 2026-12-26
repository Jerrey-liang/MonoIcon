package com.jerrey.monoicon.ui.screens

import android.content.ComponentName
import android.content.Context
import android.content.pm.ActivityInfo
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.drawable.Drawable
import android.util.LruCache
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import com.jerrey.monoicon.config.IconSource
import com.jerrey.monoicon.config.IconSourceChain
import com.jerrey.monoicon.theme.color.dynamic.IconThemeColors
import com.jerrey.monoicon.theme.mask.AospMonochromeMaskStrategy
import com.jerrey.monoicon.theme.mask.LawniconsAssetSource
import com.jerrey.monoicon.theme.mask.MaskStrategy
import com.jerrey.monoicon.theme.mask.PackageIconEligibility
import com.jerrey.monoicon.theme.render.ColoredMonochromeDrawable
import com.jerrey.monoicon.theme.render.PerfectIconStyle
import com.jerrey.monoicon.theme.render.ThemedIconBuilder
import com.jerrey.monoicon.theme.render.adjustsGeneratedBorder
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext

/** Source pixels are a mask for a resolved source, or the original color image when none resolves. */
data class IconStyleExample(
    val identity: String,
    val label: String?,
    val bitmap: Bitmap,
    val source: Int?,
    val bundledSample: Boolean = false,
    val tonal: Boolean = false,
) {
    internal val footprint = ThemedIconBuilder.generatedFootprint(source, bitmap)
    internal val perfectIcon = PerfectIconStyle.fromMask(source, bitmap)
    val iconSource: IconSource? get() = source?.let { MaskStrategy.iconSource(it) }
    val generatedBorderSupported: Boolean get() = source?.let(::adjustsGeneratedBorder) == true
}

/** Worker-only package and mask loading for the small settings preview. */
object IconStylePreviewRepository {
    private const val SIZE = 192
    private const val COUNT = 6
    // Draws are not interruptible. A canceled slider frame can finish one icon, but must not
    // overlap an unlimited number of newer frames.
    private val frameDispatcher = Dispatchers.Default.limitedParallelism(1)
    private val cacheLock = Any()
    private var generation = 0L
    private data class PreviewEnvironment(val generation: Long, val configuration: Configuration)
    private data class PreviewKey(
        val environment: PreviewEnvironment,
        val identity: String,
        val chain: IconSourceChain,
        val appVersion: Long,
        val packageDefault: Boolean,
    )
    private val previews = object : LruCache<PreviewKey, IconStyleExample>(4 * 1024 * 1024) {
        override fun sizeOf(key: PreviewKey, value: IconStyleExample): Int = value.bitmap.allocationByteCount
    }

    internal fun invalidateExamples() = synchronized(cacheLock) {
        generation++
        previews.evictAll()
    }

    private fun previewEnvironment(context: Context): PreviewEnvironment {
        val configuration = Configuration(context.resources.configuration)
        return synchronized(cacheLock) { PreviewEnvironment(generation, configuration) }
    }

    private fun cacheExample(key: PreviewKey, example: IconStyleExample) = synchronized(cacheLock) {
        if (key.environment.generation == generation) previews.put(key, example)
    }

    private val preferredPackages = listOf(
        "com.android.settings", "com.android.camera", "com.android.deskclock",
        "com.android.calendar", "com.android.contacts", "com.android.fileexplorer",
        "com.google.android.apps.photos", "com.android.chrome",
    )
    private val frameworkIcons = listOf(
        android.R.drawable.ic_menu_camera,
        android.R.drawable.ic_menu_recent_history,
        android.R.drawable.ic_menu_manage,
        android.R.drawable.ic_menu_agenda,
        android.R.drawable.ic_menu_compass,
        android.R.drawable.ic_menu_gallery,
    )

    suspend fun loadExamples(
        context: Context,
        sourceChain: IconSourceChain,
        generatedBorderOnly: Boolean = false,
    ): List<IconStyleExample> = withContext(Dispatchers.IO) {
        if (generatedBorderOnly && IconSource.GENERATED !in sourceChain.enabled) return@withContext emptyList()
        val appContext = context.applicationContext
        val pm = appContext.packageManager
        val environment = previewEnvironment(appContext)
        val maskStrategy = lazy(LazyThreadSafetyMode.NONE) { previewStrategy(appContext, sourceChain) }
        val prefersLawnicons = sourceChain.enabledInOrder.firstOrNull() == IconSource.LAWNICONS
        val available = if (prefersLawnicons) {
            LawniconsAssetSource.init(appContext)
            LawniconsAssetSource.availablePackages()
        } else emptySet()
        val entries = LawniconsAppsRepository.queryLauncherEntries(pm).sortedWith(compareBy(
            { if (it.activityInfo.packageName in available) 0 else 1 },
            { preferredPackageRank(it.activityInfo.packageName) },
            { it.activityInfo.packageName },
        ))
        val examples = mutableListOf<IconStyleExample>()
        for (entry in entries) {
            currentCoroutineContext().ensureActive()
            val activity = entry.activityInfo
            val pkg = activity.packageName
            val identity = ComponentName(pkg, activity.name).flattenToString()
            if (examples.size == COUNT && LawniconsAssetSource.hasAvailableMask(identity)) continue
            val label = runCatching { entry.loadLabel(pm).toString() }.getOrDefault(pkg)
            val example = try {
                loadPackageExample(pm, environment, maskStrategy, sourceChain, pkg, identity, label, activity,
                    generatedBorderOnly)
            } catch (cancelled: CancellationException) {
                throw cancelled
            } catch (_: Exception) {
                null
            } ?: continue
            if (examples.size == COUNT) examples[COUNT - 1] = example else examples += example
            if (examples.size == COUNT && (!prefersLawnicons || examples.any { it.iconSource != IconSource.LAWNICONS })) break
        }
        if (generatedBorderOnly) return@withContext examples

        // Show one clearly labelled bundle example if the first source has no installed match.
        if (prefersLawnicons && examples.none { it.iconSource == IconSource.LAWNICONS }) {
            val sample = available.sortedWith(compareBy({ preferredPackageRank(it) }, { it }))
                .firstNotNullOfOrNull { identity ->
                    currentCoroutineContext().ensureActive()
                    LawniconsAssetSource.lookupMask(identity, SIZE)?.let {
                        IconStyleExample(identity, null, it, MaskStrategy.SOURCE_LAWNICONS, bundledSample = true)
                    }
                }
            if (sample != null) {
                if (examples.size == COUNT) examples.removeAt(examples.lastIndex)
                examples += sample
            }
        }

        for (resource in frameworkIcons) {
            if (examples.size == COUNT) break
            currentCoroutineContext().ensureActive()
            val identity = "framework:$resource"
            val key = PreviewKey(environment, identity, sourceChain, 0, false)
            val cached = previews.get(key)
            if (cached != null) {
                examples += cached
                continue
            }
            val original = appContext.getDrawable(resource) ?: continue
            val example = resolveExample(maskStrategy.value, original, identity, null, packageDefault = false) ?: continue
            currentCoroutineContext().ensureActive()
            cacheExample(key, example)
            examples += example
        }
        examples
    }

    suspend fun renderExamples(
        examples: List<IconStyleExample>,
        colors: IconThemeColors,
        roundnessPercent: Int,
        sizePercent: Int,
        generatedIconBorderRatio: Float = 1f,
        generatedArtworkRadiusFraction: Float = 0f,
    ): List<Bitmap> = withContext(Dispatchers.Default) {
        examples.map { example ->
            currentCoroutineContext().ensureActive()
            val params = renderParams(example, colors, roundnessPercent, sizePercent,
                generatedIconBorderRatio, generatedArtworkRadiusFraction)
            // This API hands ownership of its output to callers, unlike the Compose renderer below.
            if (params == null) checkNotNull(example.bitmap.copy(Bitmap.Config.ARGB_8888, false))
            else drawExample(example, params)
        }
    }

    private data class RenderParams(
        val foreground: Int,
        val background: Int,
        val roundness: Int,
        val size: Int,
        val borderRatio: Float,
        val artworkRadius: Float,
    )

    private fun renderParams(
        example: IconStyleExample,
        colors: IconThemeColors,
        roundness: Int,
        size: Int,
        borderRatio: Float,
        artworkRadius: Float,
    ): RenderParams? = if (example.source == null) null else RenderParams(
        colors.foreground, colors.background, roundness, size,
        if (example.generatedBorderSupported) borderRatio else 1f,
        if (example.generatedBorderSupported) artworkRadius else 0f,
    )

    private fun drawExample(example: IconStyleExample, params: RenderParams): Bitmap {
        val drawable = ColoredMonochromeDrawable(
            example.bitmap, params.foreground, params.background,
            roundnessPercent = params.roundness, sizePercent = params.size, dynamicColors = false,
            generatedBorderRatio = params.borderRatio,
            adjustGeneratedBorder = example.generatedBorderSupported,
            perfectIcon = example.perfectIcon,
            sharedFootprint = example.footprint,
            tonal = example.tonal,
            generatedArtworkRadiusFraction = params.artworkRadius,
        )
        return Bitmap.createBitmap(SIZE, SIZE, Bitmap.Config.ARGB_8888).also { bitmap ->
            drawable.setBounds(0, 0, SIZE, SIZE)
            drawable.draw(Canvas(bitmap))
        }
    }

    /** One last frame per active source selection. All access is confined to [frameDispatcher]. */
    internal class FrameRenderer(private val examples: List<IconStyleExample>) {
        private data class FrameIcon(val params: RenderParams?, val image: ImageBitmap)
        private var previous = emptyList<FrameIcon>()

        suspend fun render(
            colors: IconThemeColors,
            roundness: Int,
            size: Int,
            borderRatio: Float,
            artworkRadius: Float,
        ): List<ImageBitmap> = withContext(frameDispatcher) {
            val job = currentCoroutineContext()
            val frame = examples.mapIndexed { index, example ->
                job.ensureActive()
                val params = renderParams(example, colors, roundness, size, borderRatio, artworkRadius)
                previous.getOrNull(index)?.takeIf { it.params == params } ?: FrameIcon(params,
                    // Originals are read-only in the preview. Do not copy them for each slider update.
                    (if (params == null) example.bitmap else drawExample(example, params)).asImageBitmap())
            }
            job.ensureActive()
            previous = frame
            frame.map { it.image }
        }
    }

    /** The per-app page uses the same source resolver and renderer with no sample icons. */
    suspend fun loadAppExample(
        context: Context,
        app: LawniconsApp,
        sourceChain: IconSourceChain,
    ): List<IconStyleExample> = withContext(Dispatchers.IO) {
        val appContext = context.applicationContext
        currentCoroutineContext().ensureActive()
        val pm = appContext.packageManager
        val activity = LawniconsAppsRepository.findActivityInfo(pm, app.identity)
        val strategy = lazy(LazyThreadSafetyMode.NONE) { previewStrategy(appContext, sourceChain) }
        listOfNotNull(loadPackageExample(pm, previewEnvironment(appContext), strategy, sourceChain, app.packageName,
            app.identity, app.label, activity))
    }

    private suspend fun loadPackageExample(
        pm: PackageManager,
        environment: PreviewEnvironment,
        strategy: Lazy<AospMonochromeMaskStrategy>,
        chain: IconSourceChain,
        pkg: String,
        identity: String,
        label: String,
        activity: ActivityInfo?,
        generatedOnly: Boolean = false,
    ): IconStyleExample? {
        val packageDefault = activity?.let(PackageIconEligibility::usesApplicationIcon) ?: (identity == pkg)
        val version = pm.getPackageInfo(pkg, PackageManager.PackageInfoFlags.of(0)).lastUpdateTime
        val key = PreviewKey(environment, identity, chain, version, packageDefault)
        val cached = previews.get(key)
        if (cached != null) {
            if (generatedOnly && !cached.generatedBorderSupported) return null
            return if (cached.label == label) cached else cached.copy(label = label)
        }

        val original = LawniconsAppsRepository.loadSourceIcon(pm, pkg, activity)
        val example = resolveExample(strategy.value, original, identity, label, packageDefault, generatedOnly)
            ?: return null
        currentCoroutineContext().ensureActive()
        cacheExample(key, example)
        return example
    }

    private fun resolveExample(
        strategy: AospMonochromeMaskStrategy,
        source: Drawable,
        identity: String,
        label: String?,
        packageDefault: Boolean,
        generatedOnly: Boolean = false,
    ): IconStyleExample? {
        val mask = strategy.generate(source, identity, packageDefault)
        // The border page cannot use these results. Don't rasterize an original fallback or analyze
        // Perfect Icons geometry only to throw the example away.
        if (generatedOnly && (mask == null || !adjustsGeneratedBorder(mask.source))) return null
        val bitmap = mask?.mask ?: Bitmap.createBitmap(SIZE, SIZE, Bitmap.Config.ARGB_8888).also {
            val original = LawniconsAppsRepository.prepareOriginalIcon(source, SIZE)
            original.setBounds(0, 0, SIZE, SIZE)
            original.draw(Canvas(it))
        }
        return IconStyleExample(identity, label, bitmap, mask?.source, tonal = mask?.tonal == true)
    }

    private fun previewStrategy(context: Context, chain: IconSourceChain): AospMonochromeMaskStrategy {
        if (IconSource.LAWNICONS in chain.enabled) LawniconsAssetSource.init(context)
        // Global preview settings are explicit. Geometry is applied at draw time.
        return AospMonochromeMaskStrategy(
            generatedBorderRatio = 1f,
            sourceChain = chain,
            apkRenderSize = SIZE,
            resourceContext = context,
        )
    }

    private fun preferredPackageRank(packageName: String): Int =
        preferredPackages.indexOf(packageName).takeIf { it >= 0 } ?: Int.MAX_VALUE
}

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
import com.jerrey.monoicon.config.ArtworkCutoutTarget
import com.jerrey.monoicon.config.DEFAULT_ARTWORK_CUTOUT_TRANSPARENCY
import com.jerrey.monoicon.config.IconArtwork
import com.jerrey.monoicon.config.IconSource
import com.jerrey.monoicon.config.IconSourceChain
import com.jerrey.monoicon.config.IconSourceGroup
import com.jerrey.monoicon.config.IconSourceGroups
import com.jerrey.monoicon.theme.color.dynamic.IconThemeColors
import com.jerrey.monoicon.theme.mask.AospMonochromeMaskStrategy
import com.jerrey.monoicon.theme.mask.ApkIconArtwork
import com.jerrey.monoicon.theme.mask.LawniconsAssetSource
import com.jerrey.monoicon.theme.mask.MaskStrategy
import com.jerrey.monoicon.theme.mask.PackageIconEligibility
import com.jerrey.monoicon.theme.render.ArtworkMasks
import com.jerrey.monoicon.theme.render.ColoredMonochromeDrawable
import com.jerrey.monoicon.theme.render.PerfectIconStyle
import com.jerrey.monoicon.theme.render.ThemedIconBuilder
import com.jerrey.monoicon.theme.render.adjustsGeneratedBorder
import com.jerrey.monoicon.theme.render.forSource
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
    val nonSystemApp: Boolean = false,
) {
    internal val artwork = ThemedIconBuilder.generatedArtwork(source, bitmap, identity)
    internal val perfectIcon = PerfectIconStyle.fromMask(source, bitmap)
    internal val masks = ArtworkMasks(source, tonal, nonSystemApp && !bundledSample, identity)
    val iconSource: IconSource? get() = MaskStrategy.iconSource(source)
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
        val artwork: IconArtwork? = null,
        val nonSystemApp: Boolean = false,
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
        "com.android.settings", "com.android.deskclock", "com.taobao.taobao",
        "com.jingdong.app.mall", "com.tencent.mm", "com.android.camera",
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
        mainlandSourceChain: IconSourceChain = sourceChain,
        gameSourceChain: IconSourceChain = sourceChain,
    ): List<IconStyleExample> = withContext(Dispatchers.IO) {
        fun chainFor(group: IconSourceGroup) = when (group) {
            IconSourceGroup.GAME -> gameSourceChain
            IconSourceGroup.MAINLAND -> mainlandSourceChain
            IconSourceGroup.OTHER -> sourceChain
        }
        fun allowsExample(chain: IconSourceChain) = !generatedBorderOnly ||
            IconSource.GENERATED in chain.enabled || IconSource.HYPER_OS in chain.enabled
        if (IconSourceGroup.entries.none { allowsExample(chainFor(it)) }) return@withContext emptyList()
        val appContext = context.applicationContext
        val pm = appContext.packageManager
        val environment = previewEnvironment(appContext)
        val strategies = mutableMapOf<IconSourceChain, Lazy<AospMonochromeMaskStrategy>>()
        fun strategyFor(chain: IconSourceChain) = strategies.getOrPut(chain) {
            lazy(LazyThreadSafetyMode.NONE) { previewStrategy(appContext, chain) }
        }
        fun lawniconsFirst(chain: IconSourceChain) = chain.enabledInOrder.firstOrNull() == IconSource.LAWNICONS
        val launchers = LawniconsAppsRepository.queryLauncherEntries(pm)
        val groups = launchers.associate { entry ->
            val activity = entry.activityInfo
            activity.packageName to IconSourceGroups.classify(activity.packageName, activity.applicationInfo)
        }
        val prefersLawnicons = lawniconsFirst(sourceChain) || lawniconsFirst(mainlandSourceChain)
        val available = if (prefersLawnicons || lawniconsFirst(gameSourceChain)) {
            LawniconsAssetSource.init(appContext)
            LawniconsAssetSource.availablePackages()
        } else emptySet()
        // Include one installed game without displacing the regular app examples.
        // Never make a game appear installed just because it has a bundled mask.
        val featuredGame = if (gameSourceChain != sourceChain && allowsExample(gameSourceChain)) {
            groups.keys.asSequence().filter { groups[it] == IconSourceGroup.GAME }.minWithOrNull(
                compareBy({ if (lawniconsFirst(gameSourceChain) && it in available) 0 else 1 }, { it }),
            )
        } else null
        fun featured(pkg: String): Boolean {
            val group = groups.getValue(pkg)
            if (group == IconSourceGroup.GAME) return pkg == featuredGame
            return pkg in available && lawniconsFirst(chainFor(group))
        }
        val entries = launchers.sortedWith(compareBy(
            { if (featured(it.activityInfo.packageName)) 0 else 1 },
            { preferredPackageRank(it.activityInfo.packageName) },
            { it.activityInfo.packageName },
        ))
        val examples = mutableListOf<IconStyleExample>()
        for (entry in entries) {
            currentCoroutineContext().ensureActive()
            val activity = entry.activityInfo
            val pkg = activity.packageName
            val chain = chainFor(groups.getValue(pkg))
            if (!allowsExample(chain)) continue
            val strategy = strategyFor(chain)
            val identity = ComponentName(pkg, activity.name).flattenToString()
            if (examples.size == COUNT && LawniconsAssetSource.hasAvailableMask(identity)) continue
            val label = runCatching { entry.loadLabel(pm).toString() }.getOrDefault(pkg)
            val example = try {
                loadPackageExample(pm, environment, strategy, chain, pkg, identity, label, activity,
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
            val sample = available.filter {
                val group = groups[it] ?: IconSourceGroup.classify(it)
                group != IconSourceGroup.GAME && lawniconsFirst(chainFor(group))
            }.sortedWith(compareBy({ preferredPackageRank(it) }, { it }))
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
            val example = resolveExample(strategyFor(sourceChain).value, original, identity, null, packageDefault = false) ?: continue
            currentCoroutineContext().ensureActive()
            cacheExample(key, example)
            examples += example
        }
        examples
    }

    private data class RenderParams(
        val foreground: Int,
        val background: Int,
        val roundness: Int,
        val size: Int,
        val borderRatio: Float,
        val artworkRadius: Float,
        val cutoutTarget: ArtworkCutoutTarget?,
        val cutoutTransparency: Int,
    )

    private fun renderParams(
        example: IconStyleExample,
        colors: IconThemeColors,
        roundness: Int,
        size: Int,
        borderRatio: Float,
        artworkRadius: Float,
        cutoutTarget: ArtworkCutoutTarget?,
        cutoutTransparency: Int,
    ): RenderParams? = if (example.source == null) null else RenderParams(
        colors.foreground, colors.background, roundness, size,
        if (example.generatedBorderSupported) borderRatio else 1f,
        if (example.generatedBorderSupported) artworkRadius else 0f,
        cutoutTarget.forSource(example.masks),
        if (cutoutTarget == ArtworkCutoutTarget.ICON_BACKGROUND_TRANSLUCENT) cutoutTransparency
            else DEFAULT_ARTWORK_CUTOUT_TRANSPARENCY,
    )

    private fun drawExample(example: IconStyleExample, params: RenderParams): Bitmap {
        val drawable = ColoredMonochromeDrawable(
            example.bitmap, params.foreground, params.background,
            roundnessPercent = params.roundness, sizePercent = params.size, dynamicColors = false,
            generatedBorderRatio = params.borderRatio,
            adjustGeneratedBorder = example.generatedBorderSupported,
            perfectIcon = example.perfectIcon,
            sharedArtwork = example.artwork,
            tonal = example.tonal,
            generatedArtworkRadiusFraction = params.artworkRadius,
            cutoutTarget = params.cutoutTarget,
            cutoutTransparency = params.cutoutTransparency,
            masks = example.masks,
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
            cutoutTarget: ArtworkCutoutTarget? = null,
            cutoutTransparency: Int = DEFAULT_ARTWORK_CUTOUT_TRANSPARENCY,
        ): List<ImageBitmap> = withContext(frameDispatcher) {
            val job = currentCoroutineContext()
            val frame = examples.mapIndexed { index, example ->
                job.ensureActive()
                val params = renderParams(example, colors, roundness, size, borderRatio, artworkRadius, cutoutTarget,
                    cutoutTransparency)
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
        artwork: IconArtwork? = null,
    ): List<IconStyleExample> = withContext(Dispatchers.IO) {
        val appContext = context.applicationContext
        currentCoroutineContext().ensureActive()
        val pm = appContext.packageManager
        val activity = ApkIconArtwork.findActivityInfo(pm, app.identity)
        val strategy = lazy(LazyThreadSafetyMode.NONE) { previewStrategy(appContext, sourceChain, artwork) }
        listOfNotNull(loadPackageExample(pm, previewEnvironment(appContext), strategy, sourceChain, app.packageName,
            app.identity, app.label, activity, artwork = artwork))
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
        artwork: IconArtwork? = null,
    ): IconStyleExample? {
        // Both the global sample list and app detail use the representative launcher entry.
        val packageDefault = activity?.let { PackageIconEligibility.allowsPerfectIcons(it) { true } } ?: (identity == pkg)
        val installed = pm.getPackageInfo(pkg, PackageManager.PackageInfoFlags.of(0))
        val app = installed.applicationInfo ?: activity?.applicationInfo
        val nonSystemApp = app != null && IconSourceGroups.isNonSystemApp(app, pkg)
        val key = PreviewKey(environment, identity, chain, installed.lastUpdateTime, packageDefault, artwork, nonSystemApp)
        val cached = previews.get(key)
        if (cached != null) {
            if (generatedOnly && !cached.generatedBorderSupported) return null
            return if (cached.label == label) cached else cached.copy(label = label)
        }

        val original = try {
            ApkIconArtwork.load(pm, pkg, activity)
        } catch (failure: Exception) {
            if (artwork != IconArtwork.HYPER_OS && !chain.hasBundledSource) throw failure
            null
        }
        val example = resolveExample(strategy.value, original, identity, label, packageDefault, generatedOnly, nonSystemApp)
            ?: return null
        currentCoroutineContext().ensureActive()
        cacheExample(key, example)
        return example
    }

    private fun resolveExample(
        strategy: AospMonochromeMaskStrategy,
        source: Drawable?,
        identity: String,
        label: String?,
        packageDefault: Boolean,
        generatedOnly: Boolean = false,
        nonSystemApp: Boolean = false,
    ): IconStyleExample? {
        val mask = strategy.generate(source, identity, packageDefault)
        // The border page cannot use these results. Don't rasterize an original fallback or analyze
        // Perfect Icons geometry only to throw the example away.
        if (generatedOnly && (mask == null || !adjustsGeneratedBorder(mask.source))) return null
        val bitmap = mask?.mask ?: run {
            val original = LawniconsAppsRepository.prepareOriginalIcon(source ?: return null, SIZE)
            Bitmap.createBitmap(SIZE, SIZE, Bitmap.Config.ARGB_8888).also {
                original.setBounds(0, 0, SIZE, SIZE)
                original.draw(Canvas(it))
            }
        }
        return IconStyleExample(identity, label, bitmap, mask?.source, tonal = mask?.tonal == true, nonSystemApp = nonSystemApp)
    }

    private fun previewStrategy(context: Context, chain: IconSourceChain, artwork: IconArtwork? = null): AospMonochromeMaskStrategy {
        if (IconSource.LAWNICONS in chain.enabled) LawniconsAssetSource.init(context)
        // Global preview settings are explicit. Geometry is applied at draw time.
        return AospMonochromeMaskStrategy(
            generatedBorderRatio = 1f,
            sourceChain = chain,
            artwork = artwork,
            apkRenderSize = SIZE,
            resourceContext = context,
        )
    }

    private fun preferredPackageRank(packageName: String): Int =
        preferredPackages.indexOf(packageName).takeIf { it >= 0 } ?: Int.MAX_VALUE
}

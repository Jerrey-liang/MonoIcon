// Preview card styling follows KernelSU ColorPaletteScreenMiuix, GPL-3.0-or-later.
package com.jerrey.monoicon.ui.screens

import android.content.Context
import android.graphics.Bitmap
import android.graphics.Paint
import android.graphics.RectF
import android.view.WindowManager
import androidx.compose.animation.Crossfade
import androidx.compose.animation.animateContentSize
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.Image
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.Shadow
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.jerrey.monoicon.config.ArtworkCutoutTarget
import com.jerrey.monoicon.config.ConfigManager
import com.jerrey.monoicon.config.DEFAULT_ARTWORK_CUTOUT_TRANSPARENCY
import com.jerrey.monoicon.config.IconSourceChain
import com.jerrey.monoicon.theme.color.dynamic.IconColorEngineId
import com.jerrey.monoicon.theme.color.dynamic.IconThemeColors
import com.jerrey.monoicon.theme.color.dynamic.Material2025ColorEngine
import com.jerrey.monoicon.theme.color.dynamic.MaterialIconColorEngine
import com.jerrey.monoicon.theme.render.forSource
import com.jerrey.monoicon.theme.wallpaper.WallpaperColorMode
import com.jerrey.monoicon.theme.wallpaper.WallpaperSnapshot
import com.jerrey.monoicon.theme.wallpaper.WallpaperSourceRepository
import com.jerrey.monoicon.theme.wallpaper.WallpaperStatus
import com.jerrey.monoicon.ui.LocalStrings
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import top.yukonga.miuix.kmp.basic.Card
import top.yukonga.miuix.kmp.basic.Text
import com.jerrey.monoicon.ui.liquid.LiquidTextButton
import top.yukonga.miuix.kmp.theme.MiuixTheme
import kotlin.math.roundToInt

private data class PreviewSourceKey(
    val chain: IconSourceChain,
    val mainlandChain: IconSourceChain,
    val gameChain: IconSourceChain,
    val revision: Int,
    val sourceAssetRevision: Long,
    val reload: Int,
    val identity: String?,
    val singleIcon: Boolean,
    val generatedBorderOnly: Boolean,
)
private data class RenderedStylePreview(
    val examples: List<IconStyleExample>,
    val icons: List<ImageBitmap>,
)
private data class PreviewRegion(val left: Float, val top: Float, val displayWidth: Int, val displayHeight: Int)

/** The live settings values are passed explicitly; rendering never writes preferences. */
@Composable
fun IconStylePreview(
    roundnessPercent: Int,
    sizePercent: Int,
    colorEngineId: String,
    variantId: String,
    sourceChain: IconSourceChain,
    configRevision: Int,
    modifier: Modifier = Modifier,
    generatedIconBorderRatio: Float = 1f,
    wallpaperSnapshot: WallpaperSnapshot? = null,
    loadExamples: (suspend (Context, IconSourceChain) -> List<IconStyleExample>)? = null,
    renderExamples: (suspend (List<IconStyleExample>, IconThemeColors, Int, Int, Float) -> List<Bitmap>)? = null,
    sourceAssetRevision: Long = 0L,
    previewKey: String? = null,
    singleIcon: Boolean = false,
    generatedBorderOnly: Boolean = false,
    generatedArtworkRadiusFraction: Float = 0f,
    cutoutTarget: ArtworkCutoutTarget? = null,
    mainlandSourceChain: IconSourceChain = sourceChain,
    gameSourceChain: IconSourceChain = sourceChain,
    cutoutTransparency: Int = DEFAULT_ARTWORK_CUTOUT_TRANSPARENCY,
) {
    val strings = LocalStrings.current
    val preferenceStrings = rememberIconPreferencesStrings()
    val context = LocalContext.current
    val configuration = LocalConfiguration.current
    val repositorySnapshot by WallpaperSourceRepository.state.collectAsState()
    val wallpaperColorMode by ConfigManager.wallpaperColorMode.collectAsState()
    val wallpaper = wallpaperSnapshot ?: repositorySnapshot
    val engine = IconColorEngineId.fromId(colorEngineId)
    val custom = if (wallpaperColorMode == WallpaperColorMode.CUSTOM) ConfigManager.customIconColors.collectAsState().value else null
    val seedColor = custom?.seed ?: wallpaper.seedColor(wallpaperColorMode, engine)
    val dark = isSystemInDarkTheme()
    var colors by remember(seedColor, dark, engine, variantId, custom) { mutableStateOf<IconThemeColors?>(null) }
    LaunchedEffect(seedColor, dark, engine, variantId, custom) {
        colors = withContext(Dispatchers.Default) {
            custom?.resolve(dark, variantId, engine) ?: MaterialIconColorEngine.iconColorsForSource(
                seedColor, dark, Material2025ColorEngine.variantFromId(variantId), engine,
            )
        }
    }
    var reload by remember { mutableIntStateOf(0) }
    val sourceKey = PreviewSourceKey(sourceChain, mainlandSourceChain, gameSourceChain, configRevision, sourceAssetRevision, reload,
        previewKey, singleIcon, generatedBorderOnly)
    // Each visit gets its own token: A -> B -> A must not revive A's old frame.
    val sourceToken = remember(context, configuration, sourceKey) { Any() }
    var examples by remember(sourceToken) { mutableStateOf<List<IconStyleExample>>(emptyList()) }
    var loading by remember(sourceToken) { mutableStateOf(true) }
    var failed by remember(sourceToken) { mutableStateOf(false) }
    LaunchedEffect(context, wallpaperSnapshot == null) {
        if (wallpaperSnapshot == null) WallpaperSourceRepository.init(context)
    }
    LaunchedEffect(sourceToken) {
        try {
            val loaded = loadExamples?.invoke(context, sourceChain)
                ?: IconStylePreviewRepository.loadExamples(context, sourceChain, generatedBorderOnly, mainlandSourceChain, gameSourceChain)
            currentCoroutineContext().ensureActive()
            val eligible = if (generatedBorderOnly) loaded.filter {
                !it.bundledSample && !it.identity.startsWith("framework:") && it.generatedBorderSupported
            } else loaded
            examples = if (singleIcon) eligible.take(1) else eligible
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            currentCoroutineContext().ensureActive()
            failed = true
        }
        loading = false
    }
    // Retain the last completed frame during geometry and palette changes, but release it
    // immediately when the source selection changes. Slider updates never reload masks.
    var rendered by remember(sourceToken) { mutableStateOf<RenderedStylePreview?>(null) }
    val frameExamples = examples
    val frameColors = colors
    val renderer = remember(sourceToken, frameExamples) { IconStylePreviewRepository.FrameRenderer(frameExamples) }
    LaunchedEffect(renderer, frameColors, roundnessPercent, sizePercent, generatedIconBorderRatio,
        generatedArtworkRadiusFraction, cutoutTarget, cutoutTransparency) {
        if (frameExamples.isEmpty() || frameColors == null) return@LaunchedEffect
        try {
            val images = if (renderExamples != null) {
                renderExamples(frameExamples, frameColors, roundnessPercent, sizePercent, generatedIconBorderRatio)
                    .map { it.asImageBitmap() }
            } else {
                renderer.render(frameColors, roundnessPercent, sizePercent, generatedIconBorderRatio,
                    generatedArtworkRadiusFraction, cutoutTarget, cutoutTransparency)
            }
            currentCoroutineContext().ensureActive()
            rendered = RenderedStylePreview(frameExamples, images)
            failed = false
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            currentCoroutineContext().ensureActive()
            failed = true
        }
    }
    val actualWallpaper = wallpaper.bitmap

    Column(
        modifier = modifier.testTag("icon-style-preview").semantics {
            val borderDescription = if (examples.any { it.generatedBorderSupported })
                ", " + strings.iconBorderSize + ": ${(generatedIconBorderRatio * 100f).roundToInt()}%" else ""
            val artworkDescription = if (borderDescription.isNotEmpty())
                ", " + preferenceStrings.artworkRoundness + ": ${(generatedArtworkRadiusFraction * 200f).roundToInt()}%" else ""
            val cutoutDescription = cutoutTarget?.takeIf { target ->
                examples.any { target.forSource(it.masks) != null }
            }?.let {
                val target = if (it == ArtworkCutoutTarget.WALLPAPER) "" else preferenceStrings.cutoutBackground + ", "
                ", " + preferenceStrings.artworkCutout + ": " + target + preferenceStrings.cutoutValue(it, cutoutTransparency)
            }.orEmpty()
            stateDescription = strings.iconRoundness + ": $roundnessPercent%, " +
                strings.iconSize + ": $sizePercent%" + borderDescription + artworkDescription + cutoutDescription
        },
        verticalArrangement = Arrangement.spacedBy(8.dp),
    ) {
        Text(
            text = strings.iconPreview,
            style = MiuixTheme.textStyles.footnote1,
            color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
            modifier = Modifier.padding(horizontal = 12.dp),
        )
        WallpaperPreviewCard(actualWallpaper, "icon-preview-wallpaper") {
            Column(
                modifier = Modifier.fillMaxWidth().padding(horizontal = 16.dp, vertical = 20.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                // Changing apps or sources must never keep an obsolete frame on screen.
                // Geometry updates retain their completed frame and are not crossfaded.
                val preview = rendered
                Crossfade(targetState = preview != null, animationSpec = tween(180), label = "preview-ready") { ready ->
                    if (!ready || preview == null) {
                        Box(Modifier.fillMaxWidth().height(if (singleIcon) 90.dp else 180.dp), contentAlignment = Alignment.Center) {
                            Text(
                                text = when {
                                    failed -> strings.iconPreviewError
                                    !loading && generatedBorderOnly && examples.isEmpty() -> preferenceStrings.noGeneratedExamples
                                    !loading && examples.isEmpty() -> strings.iconPreviewEmpty
                                    else -> strings.iconPreviewLoading
                                },
                                style = MiuixTheme.textStyles.footnote1,
                                color = if (actualWallpaper != null) Color.White else MiuixTheme.colorScheme.onSurface,
                            )
                        }
                    } else {
                        Column(verticalArrangement = Arrangement.spacedBy(16.dp)) {
                            preview.examples.zip(preview.icons).chunked(3).forEachIndexed { rowIndex, row ->
                                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                                    row.forEachIndexed { columnIndex, (example, icon) ->
                                        val label = if (example.bundledSample) preferenceStrings.lawniconsSample else example.label
                                        val sourceDescription = preferenceStrings.sourceName(example.iconSource)
                                        val description = (label ?: (strings.iconPreview + " " + (rowIndex * 3 + columnIndex + 1))) +
                                            ", " + sourceDescription
                                        Column(Modifier.weight(1f), horizontalAlignment = Alignment.CenterHorizontally) {
                                            Image(icon, description, Modifier.size(64.dp).testTag("icon-preview-${example.identity}"))
                                            Text(
                                                text = label.orEmpty(),
                                                style = MiuixTheme.textStyles.footnote1.copy(
                                                    shadow = if (actualWallpaper != null) Shadow(Color.Black, Offset(0f, 1f), 3f) else null,
                                                ),
                                                color = if (actualWallpaper != null) Color.White else MiuixTheme.colorScheme.onSurface,
                                                maxLines = 1, overflow = TextOverflow.Ellipsis, textAlign = TextAlign.Center,
                                                modifier = Modifier.padding(top = 6.dp).fillMaxWidth(),
                                            )
                                        }
                                    }
                                    if (!singleIcon) repeat(3 - row.size) { Box(Modifier.weight(1f)) }
                                }
                            }
                        }
                    }
                }
            }
        }
        if (failed) {
            LiquidTextButton(
                text = strings.retry,
                onClick = { reload++ },
                modifier = Modifier.fillMaxWidth(),
            )
        } else if (!loading) {
            WallpaperPreviewNote(wallpaper.status)
        }
    }
}

/** Draw the same display-relative crop behind either preview's content. */
@Composable
internal fun WallpaperPreviewCard(
    bitmap: Bitmap?,
    imageTag: String,
    content: @Composable BoxScope.() -> Unit,
) {
    val context = LocalContext.current
    val view = LocalView.current
    val wallpaperPaint = remember { Paint(Paint.ANTI_ALIAS_FLAG or Paint.FILTER_BITMAP_FLAG) }
    var region by remember { mutableStateOf<PreviewRegion?>(null) }

    Card(
        modifier = Modifier.fillMaxWidth().animateContentSize(
            animationSpec = spring(dampingRatio = Spring.DampingRatioNoBouncy, stiffness = Spring.StiffnessMedium),
        ),
        insideMargin = PaddingValues(0.dp),
    ) {
        Box(
            modifier = Modifier.fillMaxWidth().onGloballyPositioned { coordinates ->
                val position = coordinates.positionInWindow()
                val windowLocation = IntArray(2)
                view.rootView.getLocationOnScreen(windowLocation)
                val bounds = context.getSystemService(WindowManager::class.java).maximumWindowMetrics.bounds
                region = PreviewRegion(
                    position.x + windowLocation[0] - bounds.left,
                    position.y + windowLocation[1] - bounds.top,
                    bounds.width(), bounds.height(),
                )
            },
        ) {
            val viewport = region
            if (bitmap != null && viewport != null) {
                Canvas(Modifier.matchParentSize().testTag(imageTag)) {
                    val projection = wallpaperPreviewProjection(
                        bitmap.width, bitmap.height,
                        viewport.displayWidth, viewport.displayHeight, viewport.left, viewport.top,
                    )
                    drawContext.canvas.nativeCanvas.drawBitmap(
                        bitmap, null, RectF(projection.left, projection.top, projection.right, projection.bottom),
                        wallpaperPaint,
                    )
                }
            }
            content()
        }
    }
}

@Composable
internal fun WallpaperPreviewNote(status: WallpaperStatus) {
    val strings = LocalStrings.current
    val note = when (status) {
        WallpaperStatus.THUMBNAIL -> strings.iconPreviewWallpaperThumbnail
        WallpaperStatus.UNAVAILABLE -> strings.iconPreviewUnavailable
        WallpaperStatus.LOADING, WallpaperStatus.READY -> return
    }
    Text(
        text = note,
        style = MiuixTheme.textStyles.footnote1,
        color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
        modifier = Modifier.padding(horizontal = 12.dp),
    )
}

package com.jerrey.monoicon.ui.liquid

import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalView
import top.yukonga.miuix.kmp.blur.LayerBackdrop
import top.yukonga.miuix.kmp.blur.isRuntimeShaderSupported
import top.yukonga.miuix.kmp.blur.layerBackdrop
import top.yukonga.miuix.kmp.blur.rememberLayerBackdrop

/** The page may itself be recorded for navigation. Only a sibling track can feed its thumb. */
@Composable
internal fun rememberControlBackdrop(record: Boolean, surface: Color): LayerBackdrop? {
    val accessibility = LocalLiquidAccessibility.current
    if (!record || accessibility.reduceTransparency || !LocalView.current.isHardwareAccelerated ||
        !isRuntimeShaderSupported()
    ) return null
    return rememberLayerBackdrop {
        drawRect(surface)
        drawContent()
    }
}

internal fun Modifier.recordControlTrack(backdrop: LayerBackdrop?): Modifier =
    if (backdrop != null) layerBackdrop(backdrop) else this

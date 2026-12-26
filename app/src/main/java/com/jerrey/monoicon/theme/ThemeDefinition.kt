package com.jerrey.monoicon.theme

import com.jerrey.monoicon.theme.color.ColorStrategy
import com.jerrey.monoicon.theme.mask.MaskStrategy

/** The theme ID namespaces each mask cache. */
data class ThemeDefinition(
    val id: String,
    val desktopMask: MaskStrategy,
    val folderMask: MaskStrategy,
    val color: ColorStrategy,
)

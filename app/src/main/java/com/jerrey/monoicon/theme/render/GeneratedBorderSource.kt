package com.jerrey.monoicon.theme.render

import com.jerrey.monoicon.config.IconSource
import com.jerrey.monoicon.theme.mask.MaskStrategy

/** Authored monochrome layers keep their intended plate and glyph geometry. */
internal fun adjustsGeneratedBorder(source: Int): Boolean =
    isGeneratedSource(source) || source == MaskStrategy.SOURCE_HYPER_OS || source == MaskStrategy.SOURCE_HYPER_OS_LEGACY

/** Only masks computed by MonoIcon qualify. Unknown or absent sources keep their artwork. */
internal fun isGeneratedSource(source: Int?): Boolean = MaskStrategy.iconSource(source) == IconSource.GENERATED

package com.jerrey.monoicon.mask

import android.graphics.Bitmap

/** A null mask tells the caller to preserve the original drawable. */
data class GenerateResult(
    val mask: Bitmap?,
    val source: Int,
    val rawUsed: Boolean,
    val cacheHit: Boolean,
    /** Generated grayscale RGB with true source alpha; authored alpha masks are false. */
    val tonal: Boolean = false,
)

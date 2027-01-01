package com.jerrey.monoicon.hook

import com.jerrey.monoicon.config.ConfigManager
import com.jerrey.monoicon.config.AppIconOverrides
import com.jerrey.monoicon.config.AppIconOverridesCodec
import com.jerrey.monoicon.config.ArtworkCutoutTarget
import com.jerrey.monoicon.config.DEFAULT_ARTWORK_CUTOUT_TRANSPARENCY
import com.jerrey.monoicon.config.IconSourceChain
import java.security.MessageDigest

/** Settings included in the theme renderer's cache signature. */
internal data class HyperOs4IconStyle(
    val theme: String,
    val engine: String,
    val variant: String,
    val circle: Boolean,
    val sourceChain: IconSourceChain,
    val roundnessPercent: Int = if (circle) 100 else 0,
    val sizePercent: Int = 0,
    val generatedBorderPercent: Int = 100,
    val appOverrides: Map<String, AppIconOverrides> = emptyMap(),
    val generatedArtworkRoundnessPercent: Int = 0,
    val generatedArtworkFollowIconRoundness: Boolean = false,
    val artworkCutout: Boolean = false,
    val mainlandSourceChain: IconSourceChain = IconSourceChain.MAINLAND_DEFAULT,
    val gameSourceChain: IconSourceChain = IconSourceChain.GAME_DEFAULT,
    val artworkCutoutTarget: ArtworkCutoutTarget = ArtworkCutoutTarget.DEFAULT,
    val artworkCutoutTransparency: Int = DEFAULT_ARTWORK_CUTOUT_TRANSPARENCY,
) {
    fun signature(): String {
        val fields = listOf("icon-style-v19-cutout-effects", theme, engine, variant, circle.toString(),
            roundnessPercent.coerceIn(0, 100).toString(), sizePercent.coerceIn(0, 100).toString(),
            generatedBorderPercent.coerceIn(0, 100).toString(), sourceChain.encode(), mainlandSourceChain.encode(),
            gameSourceChain.encode(),
            generatedArtworkRoundnessPercent.coerceIn(0, 100).toString(),
            generatedArtworkFollowIconRoundness.toString(), artworkCutout.toString(), artworkCutoutTarget.id,
            artworkCutoutTransparency.coerceIn(0, 100).toString(),
            AppIconOverridesCodec.encode(appOverrides))
        val encoded = fields.joinToString("") { "${it.length}:$it" }
        return MessageDigest.getInstance("SHA-256").digest(encoded.toByteArray(Charsets.UTF_8))
            .joinToString("") { "%02x".format(it) }
    }

    companion object {
        fun current(engine: String): HyperOs4IconStyle = HyperOs4IconStyle(
            theme = ConfigManager.getThemeIdFromUi(),
            engine = engine,
            variant = ConfigManager.getVariantIdFromUi(),
            // Native 'circle' patches preserve the exported alpha silhouette, including
            // intermediate corners and padding in the return-animation bitmap.
            circle = true,
            sourceChain = ConfigManager.getDefaultIconSourceChainFromUi(),
            mainlandSourceChain = ConfigManager.getMainlandIconSourceChainFromUi(),
            gameSourceChain = ConfigManager.getGameIconSourceChainFromUi(),
            roundnessPercent = ConfigManager.getIconRoundnessPercentFromUi(),
            sizePercent = ConfigManager.getIconSizePercentFromUi(),
            generatedBorderPercent = Math.round(ConfigManager.getGeneratedIconBorderRatioFromUi() * 100),
            appOverrides = ConfigManager.getAllAppIconOverridesFromUi(),
            generatedArtworkRoundnessPercent = ConfigManager.getGeneratedArtworkRoundnessPercentFromUi(),
            generatedArtworkFollowIconRoundness = ConfigManager.getGeneratedArtworkFollowIconRoundnessFromUi(),
            artworkCutout = ConfigManager.getArtworkCutoutFromUi(),
            artworkCutoutTarget = ConfigManager.getArtworkCutoutTargetFromUi(),
            artworkCutoutTransparency = ConfigManager.getArtworkCutoutTransparencyFromUi(),
        )
    }
}

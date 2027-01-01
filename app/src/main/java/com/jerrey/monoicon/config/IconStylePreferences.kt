package com.jerrey.monoicon.config

import java.util.Collections

enum class IconSource(val id: String) {
    HYPER_OS("hyper_os"),
    NATIVE("native"),
    PERFECT_ICONS("perfect_icons"),
    LAWNICONS("lawnicons"),
    GENERATED("generated");

    companion object {
        fun fromId(id: String?): IconSource? = entries.firstOrNull { it.id == id }
    }
}

/** Classification is independent of icon availability and of the user's order. */
enum class IconSourceGroup {
    OTHER, MAINLAND, GAME;

    companion object {
        internal fun classify(pkg: String?, declaredGame: Boolean = false): IconSourceGroup = when {
            pkg.isNullOrEmpty() -> OTHER
            declaredGame || GamePackages.contains(pkg) -> GAME
            MainlandApps.contains(pkg) -> MAINLAND
            else -> OTHER
        }
    }
}

/** Disabled sources keep their positions when the user edits or saves the priority list. */
class IconSourceChain(
    order: List<IconSource>,
    enabled: Set<IconSource> = order.toSet(),
) {
    constructor(enabled: Set<IconSource> = DEFAULT_ENABLED) : this(DEFAULT_ORDER, enabled)

    val order: List<IconSource> = Collections.unmodifiableList((order + IconSource.entries).distinct())
    val enabled: Set<IconSource> = Collections.unmodifiableSet(enabled.toSet())
    val enabledInOrder: List<IconSource> = Collections.unmodifiableList(this.order.filter { it in this.enabled })
    /** These sources can still supply a mask when loading the app drawable fails. */
    internal val hasBundledSource: Boolean get() =
        IconSource.LAWNICONS in enabled || IconSource.PERFECT_ICONS in enabled || IconSource.HYPER_OS in enabled

    private val encoded = this.order.joinToString(",", prefix = PREFIX) { source ->
        if (source in this.enabled) source.id else "-${source.id}"
    }

    fun withEnabled(source: IconSource, enabled: Boolean): IconSourceChain {
        if (enabled == (source in this.enabled)) return this
        return IconSourceChain(order, if (enabled) this.enabled + source else this.enabled - source)
    }

    fun move(source: IconSource, offset: Int): IconSourceChain {
        val from = order.indexOf(source)
        val to = from + offset.coerceIn(-from, order.lastIndex - from)
        if (from == to) return this
        val reordered = order.toMutableList()
        reordered.add(to, reordered.removeAt(from))
        return IconSourceChain(reordered, enabled)
    }

    fun encode(): String = encoded

    override fun equals(other: Any?): Boolean = other is IconSourceChain && encoded == other.encoded
    override fun hashCode(): Int = encoded.hashCode()
    override fun toString(): String = encoded

    companion object {
        private const val PREFIX = "v1:"
        private val DEFAULT_ORDER = listOf(IconSource.HYPER_OS, IconSource.NATIVE,
            IconSource.PERFECT_ICONS, IconSource.GENERATED, IconSource.LAWNICONS)
        private val DEFAULT_ENABLED = DEFAULT_ORDER.toSet() - IconSource.LAWNICONS
        val DEFAULT = IconSourceChain()
        val MAINLAND_DEFAULT = IconSourceChain(
            listOf(IconSource.PERFECT_ICONS) + (DEFAULT_ORDER - IconSource.PERFECT_ICONS), DEFAULT_ENABLED,
        )
        // Preserve the clean bundled artwork fallback when Lawnicons has no match.
        val GAME_DEFAULT = IconSourceChain(
            listOf(IconSource.LAWNICONS) + (MAINLAND_DEFAULT.order - IconSource.LAWNICONS),
        )

        fun decode(encoded: String?): IconSourceChain? {
            if (encoded == null || !encoded.startsWith(PREFIX)) return null
            val order = mutableListOf<IconSource>()
            val enabled = mutableSetOf<IconSource>()
            for (token in encoded.substring(PREFIX.length).split(',')) {
                val source = IconSource.fromId(token.removePrefix("-")) ?: continue
                if (source in order) continue
                order += source
                if (!token.startsWith('-')) enabled += source
            }
            return if (order.isEmpty()) null else IconSourceChain(order, enabled)
        }
    }
}

/** Sequences used by releases that persisted a single source mode. */
private val legacyOrder = listOf(IconSource.NATIVE, IconSource.PERFECT_ICONS, IconSource.LAWNICONS, IconSource.GENERATED)
private val legacyChains = mapOf(
    "native" to IconSourceChain(legacyOrder, setOf(IconSource.NATIVE, IconSource.LAWNICONS, IconSource.GENERATED)),
    "native_generated" to IconSourceChain(legacyOrder, setOf(IconSource.NATIVE, IconSource.GENERATED)),
    "lawnicons" to IconSourceChain(
        order = listOf(IconSource.LAWNICONS, IconSource.NATIVE, IconSource.PERFECT_ICONS, IconSource.GENERATED),
        enabled = setOf(IconSource.LAWNICONS, IconSource.NATIVE, IconSource.GENERATED),
    ),
    "generated" to IconSourceChain(listOf(IconSource.GENERATED) + legacyOrder, setOf(IconSource.GENERATED)),
)

internal fun legacyIconSourceChain(id: String?): IconSourceChain? = legacyChains[id]

enum class IconArtwork(val id: String) {
    APK("apk"),
    HYPER_OS("hyper_os");

    companion object {
        fun fromId(id: String?): IconArtwork? = entries.firstOrNull { it.id == id }
    }
}

enum class ArtworkCutoutTarget(val id: String) {
    WALLPAPER("wallpaper"),
    ICON_BACKGROUND("icon_background"),
    ICON_BACKGROUND_TRANSLUCENT("icon_background_translucent"),
    ICON_BACKGROUND_SOLID("icon_background_solid");

    companion object {
        val DEFAULT = ICON_BACKGROUND_SOLID

        fun fromId(id: String?): ArtworkCutoutTarget? = entries.firstOrNull { it.id == id }
    }
}

internal const val DEFAULT_ARTWORK_CUTOUT_TRANSPARENCY = 50

/** Unset fields inherit global defaults. Artwork is per package and defaults to the source chain. */
data class AppIconOverrides(
    val sourceChain: IconSourceChain? = null,
    val roundnessPercent: Int? = null,
    val sizePercent: Int? = null,
    val borderPercent: Int? = null,
    val generatedArtworkRoundnessPercent: Int? = null,
    val generatedArtworkFollowIconRoundness: Boolean? = null,
    val artwork: IconArtwork? = null,
    val artworkCutout: Boolean? = null,
    val artworkCutoutTarget: ArtworkCutoutTarget? = null,
    val artworkCutoutTransparency: Int? = null,
) {
    val hasCutoutOverride: Boolean get() =
        artworkCutout != null || artworkCutoutTarget != null || artworkCutoutTransparency != null
    val hasOverrides: Boolean get() = sourceChain != null || roundnessPercent != null || sizePercent != null ||
        borderPercent != null || generatedArtworkRoundnessPercent != null ||
        generatedArtworkFollowIconRoundness != null || artwork != null || hasCutoutOverride

    fun normalized(): AppIconOverrides = copy(
        roundnessPercent = roundnessPercent?.coerceIn(0, 100),
        sizePercent = sizePercent?.coerceIn(0, 100),
        borderPercent = borderPercent?.coerceIn(0, 100),
        generatedArtworkRoundnessPercent = generatedArtworkRoundnessPercent?.coerceIn(0, 100),
        artworkCutoutTransparency = artworkCutoutTransparency?.coerceIn(0, 100),
    )

    fun resolve(defaults: EffectiveIconStyle): EffectiveIconStyle {
        val value = normalized()
        return EffectiveIconStyle(value.sourceChain ?: defaults.sourceChain,
            value.roundnessPercent ?: defaults.roundnessPercent,
            value.sizePercent ?: defaults.sizePercent,
            value.borderPercent ?: defaults.borderPercent,
            value.generatedArtworkRoundnessPercent ?: defaults.generatedArtworkRoundnessPercent,
            value.generatedArtworkFollowIconRoundness ?: defaults.generatedArtworkFollowIconRoundness,
            value.artwork, value.artworkCutout ?: defaults.artworkCutout,
            value.artworkCutoutTarget ?: defaults.artworkCutoutTarget,
            value.artworkCutoutTransparency ?: defaults.artworkCutoutTransparency)
    }
}

data class EffectiveIconStyle(
    val sourceChain: IconSourceChain,
    val roundnessPercent: Int,
    val sizePercent: Int,
    val borderPercent: Int,
    val generatedArtworkRoundnessPercent: Int = 0,
    val generatedArtworkFollowIconRoundness: Boolean = false,
    val artwork: IconArtwork? = null,
    val artworkCutout: Boolean = false,
    val artworkCutoutTarget: ArtworkCutoutTarget = ArtworkCutoutTarget.DEFAULT,
    val artworkCutoutTransparency: Int = DEFAULT_ARTWORK_CUTOUT_TRANSPARENCY,
) {
    val activeCutout: ArtworkCutoutTarget? get() = artworkCutoutTarget.takeIf { artworkCutout }
    val generatedBorderRatio: Float get() = borderPercent / 100f
    val generatedArtworkRadiusFraction: Float get() =
        if (generatedArtworkFollowIconRoundness) 0.25f + 0.25f * roundnessPercent.coerceIn(0, 100) / 100f
        else 0.5f * generatedArtworkRoundnessPercent.coerceIn(0, 100) / 100f
}

/** Stable text encoding also serves as the export/cache signature input. */
internal object AppIconOverridesCodec {
    private val packagePattern = Regex("[A-Za-z0-9_]+(?:\\.[A-Za-z0-9_]+)*")
    // A complete table supersedes the separate package exclusion set, including after a reset to inheritance.
    private const val VERSION = "v2"

    fun isComplete(encoded: String?): Boolean = encoded?.lineSequence()?.firstOrNull() == VERSION

    fun encode(values: Map<String, AppIconOverrides>): String = buildString {
        append(VERSION)
        for ((pkg, raw) in values.toSortedMap()) {
            if (!packagePattern.matches(pkg) || !raw.hasOverrides) continue
            val value = raw.normalized()
            val fields = mutableListOf(pkg, value.sourceChain?.encode().orEmpty(), value.roundnessPercent?.toString().orEmpty(),
                value.sizePercent?.toString().orEmpty(), value.borderPercent?.toString().orEmpty())
            val hasCutout = value.hasCutoutOverride
            if (value.generatedArtworkRoundnessPercent != null || value.generatedArtworkFollowIconRoundness != null ||
                value.artwork != null || hasCutout) {
                fields += value.generatedArtworkRoundnessPercent?.toString().orEmpty()
                fields += value.generatedArtworkFollowIconRoundness?.toString().orEmpty()
                if (value.artwork != null || hasCutout) fields += value.artwork?.id.orEmpty()
                if (hasCutout) fields += value.artworkCutout?.toString().orEmpty()
                if (value.artworkCutoutTarget != null || value.artworkCutoutTransparency != null) {
                    fields += value.artworkCutoutTarget?.id.orEmpty()
                    if (value.artworkCutoutTransparency != null) fields += value.artworkCutoutTransparency.toString()
                }
            }
            append('\n')
            fields.joinTo(this, separator = "\t")
        }
    }

    fun decode(encoded: String, legacyDisabledPackages: Set<String> = emptySet()): Map<String, AppIconOverrides> = buildMap {
        val excluded = if (isComplete(encoded)) emptySet() else legacyDisabledPackages
        val directNative = legacyIconSourceChain("native_generated")
        for (pkg in excluded) {
            if (packagePattern.matches(pkg)) put(pkg, AppIconOverrides(sourceChain = directNative))
        }
        encoded.lineSequence().forEach { line ->
            val parts = line.split('\t')
            if (parts.size != 5 && parts.size !in 7..11) return@forEach
            if (!packagePattern.matches(parts[0])) return@forEach
            val chain = IconSourceChain.decode(parts[1]) ?: if (parts[0] in excluded && parts[1] != "generated") {
                directNative
            } else legacyIconSourceChain(parts[1])
            val value = AppIconOverrides(chain,
                parts[2].toIntOrNull(), parts[3].toIntOrNull(), parts[4].toIntOrNull(),
                parts.getOrNull(5)?.toIntOrNull(), parts.getOrNull(6)?.toBooleanStrictOrNull(),
                IconArtwork.fromId(parts.getOrNull(7)), parts.getOrNull(8)?.toBooleanStrictOrNull(),
                ArtworkCutoutTarget.fromId(parts.getOrNull(9)), parts.getOrNull(10)?.toIntOrNull()).normalized()
            if (value.hasOverrides) put(parts[0], value)
        }
    }
}

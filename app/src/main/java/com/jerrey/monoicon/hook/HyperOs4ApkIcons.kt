package com.jerrey.monoicon.hook

import android.content.Context
import android.content.Intent
import android.content.pm.ActivityInfo
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.content.res.Configuration
import android.content.res.Resources
import android.content.res.loader.ResourcesLoader
import android.content.res.loader.ResourcesProvider
import android.graphics.Bitmap
import android.graphics.Canvas
import androidx.core.graphics.drawable.toDrawable
import android.graphics.drawable.Drawable
import android.os.ParcelFileDescriptor
import android.util.TypedValue
import com.jerrey.monoicon.config.EffectiveIconStyle
import com.jerrey.monoicon.config.IconArtwork
import com.jerrey.monoicon.config.IconSourceGroup
import com.jerrey.monoicon.config.IconSourceGroups
import com.jerrey.monoicon.logging.logd
import com.jerrey.monoicon.theme.color.dynamic.PixelMonetColorEngine
import com.jerrey.monoicon.theme.nightMode
import com.jerrey.monoicon.theme.withNightMode
import com.jerrey.monoicon.theme.mask.AospMonochromeMaskStrategy
import com.jerrey.monoicon.theme.mask.LawniconsAssetSource
import com.jerrey.monoicon.theme.mask.PackageIconEligibility
import com.jerrey.monoicon.theme.render.ColoredMonochromeDrawable
import com.jerrey.monoicon.theme.render.ThemedIconBuilder
import java.io.Closeable
import java.io.File

/** Mount the declared base/split APKs at highest priority in a private Resources instance. */
internal class HyperOs4ApkIcons(context: Context, private val app: ApplicationInfo, config: Configuration) : Closeable {
    private val resources = (context.applicationContext ?: context).createPackageContext("android", 0)
        .createConfigurationContext(config).resources
    private val loader = ResourcesLoader()
    private val providers = mutableListOf<ResourcesProvider>()
    private var attached = false

    init {
        try {
            for (path in listOf(app.publicSourceDir) + app.splitPublicSourceDirs.orEmpty()) {
                val provider = ParcelFileDescriptor.open(File(path), ParcelFileDescriptor.MODE_READ_ONLY).use {
                    ResourcesProvider.loadFromApk(it)
                }
                providers += provider
                loader.addProvider(provider)
            }
            resources.addLoaders(loader)
            attached = true
            logd("MonoIcon.ApkIcons") { "Resources attached package=${app.packageName} providers=${providers.size}" }
        } catch (failure: Throwable) {
            close()
            throw failure
        }
    }

    fun drawable(activity: ActivityInfo): Drawable = drawable(activity.iconResource, activity.themeResource)

    fun applicationDrawable(): Drawable = drawable(app.icon, app.theme)

    private fun drawable(icon: Int, themeResource: Int): Drawable {
        val theme = resources.newTheme()
        if (themeResource != 0) theme.applyStyle(themeResource, true)
        val id = icon.takeIf { it != 0 } ?: android.R.drawable.sym_def_app_icon
        val value = TypedValue()
        resources.getValue(id, value, true)
        logd("MonoIcon.ApkIcons") {
            "Loaded package=${app.packageName} resource=${id.toString(16)} theme=${themeResource.toString(16)} " +
                "type=${value.type} xml=${value.string?.endsWith(".xml") == true}"
        }
        if (value.type in TypedValue.TYPE_FIRST_COLOR_INT..TypedValue.TYPE_LAST_COLOR_INT) {
            return value.data.toDrawable()
        }
        val path = value.string?.toString() ?: throw Resources.NotFoundException("No icon asset for $id")
        // Inflate the selected APK entry directly, bypassing the OEM's icon drawable lookup.
        return if (path.endsWith(".xml")) {
            resources.assets.openXmlResourceParser(value.assetCookie, path).use {
                Drawable.createFromXml(resources, it, theme)
            }
        } else {
            resources.openRawResource(id, value).use {
                Drawable.createFromResourceStream(resources, value, it, path)
                    ?: throw Resources.NotFoundException("Cannot decode $path")
            }
        }.mutate()
    }

    override fun close() {
        try {
            if (attached) resources.removeLoaders(loader)
        } finally {
            loader.clearProviders()
            providers.forEach { it.close() }
        }
    }
}

internal fun launcherActivities(pm: PackageManager, packageName: String? = null): List<ActivityInfo> =
    pm.queryIntentActivities(Intent(Intent.ACTION_MAIN).addCategory(Intent.CATEGORY_LAUNCHER)
        .setPackage(packageName), PackageManager.ResolveInfoFlags.of(0))
        .mapNotNull { it.activityInfo }
        .distinctBy { it.packageName to it.name }
        .sortedWith(compareBy({ it.packageName }, { it.name }))

/** An export uses one snapshot even if preferences or the wallpaper change midway. */
internal data class HyperOs4RenderSettings(
    val style: HyperOs4IconStyle,
    val foreground: Int,
    val background: Int,
    val configuration: Configuration,
) {
    private val defaults = EffectiveIconStyle(style.sourceChain, style.roundnessPercent,
        style.sizePercent, style.generatedBorderPercent, style.generatedArtworkRoundnessPercent,
        style.generatedArtworkFollowIconRoundness, artworkCutout = style.artworkCutout,
        artworkCutoutTarget = style.artworkCutoutTarget, artworkCutoutTransparency = style.artworkCutoutTransparency)

    private val mainlandDefaults = defaults.copy(sourceChain = style.mainlandSourceChain)
    private val gameDefaults = defaults.copy(sourceChain = style.gameSourceChain)

    fun appearance(pkg: String, app: ApplicationInfo? = null): EffectiveIconStyle {
        val group = if (app != null) IconSourceGroups.classify(pkg, app) else IconSourceGroups.resolve(pkg)
        val inherited = when (group) {
            IconSourceGroup.GAME -> gameDefaults
            IconSourceGroup.MAINLAND -> mainlandDefaults
            IconSourceGroup.OTHER -> defaults
        }
        return style.appOverrides[pkg]?.resolve(inherited) ?: inherited
    }

    fun drawable(
        context: Context, apkIcons: HyperOs4ApkIcons, activity: ActivityInfo, size: Int,
    ): ColoredMonochromeDrawable? {
        val appearance = appearance(activity.packageName, activity.applicationInfo)
        val raw = try {
            apkIcons.drawable(activity)
        } catch (failure: Exception) {
            if (appearance.artwork != IconArtwork.HYPER_OS && !appearance.sourceChain.hasBundledSource) throw failure
            null
        }
        return build(context, raw, "${activity.packageName}/${activity.name}",
            PackageIconEligibility.allowsPerfectIcons(context, activity), size, appearance,
            nonSystemApp = IconSourceGroups.isNonSystemApp(activity.applicationInfo, activity.packageName))?.drawable
    }

    fun build(
        context: Context, raw: Drawable?, identity: String, packageDefault: Boolean, size: Int,
        appearance: EffectiveIconStyle = appearance(identity.substringBefore('/')),
        nonSystemApp: Boolean = IconSourceGroups.isNonSystemApp(identity),
    ): ThemedIconBuilder.Result? {
        val strategy = AospMonochromeMaskStrategy(
            generatedBorderRatio = appearance.generatedBorderRatio,
            sourceChain = appearance.sourceChain,
            artwork = appearance.artwork,
            apkRenderSize = size,
            resourceContext = context,
        ).also { it.configureCache(style.theme, "desktop") }
        val generated = strategy.generate(raw, identity, packageDefault = packageDefault) ?: return null
        val mask = generated.mask ?: return null
        val recipe = ThemedIconBuilder.Recipe(mask, foreground, background, generated.source, generated.tonal, identity,
            nonSystemApp)
        return ThemedIconBuilder.drawable(recipe, appearance, dynamicColors = false)
    }

    companion object {
        fun current(context: Context, dark: Boolean? = null, awaitWallpaper: Boolean = true): HyperOs4RenderSettings {
            LawniconsAssetSource.init(context)
            PixelMonetColorEngine.init(context)
            val config = Configuration(context.resources.configuration)
            config.uiMode = withNightMode(config.uiMode, dark)
            // A newly started process can briefly have the previous configuration.
            // APK resource selection and palette generation must see the same mode.
            val (request, colors) = PixelMonetColorEngine.getResolvedIconColors(nightMode(config.uiMode), awaitWallpaper)
            return HyperOs4RenderSettings(HyperOs4IconStyle.current(request.engine.id), colors.foreground, colors.background,
                config)
        }
    }
}

/** One synchronous rendering batch owns the pixels. Never retain a Canvas across untrusted drawables. */
internal class ThemePngWriter : Closeable {
    private var target: Bitmap? = null

    fun write(drawable: Drawable, destination: File, width: Int, height: Int) {
        write(destination, width, height) { canvas ->
            drawable.setBounds(0, 0, width, height)
            drawable.draw(canvas)
        }
    }

    fun write(destination: File, width: Int, height: Int, draw: (Canvas) -> Unit) {
        val current = target
        val bitmap = if (current != null && current.width == width && current.height == height) {
            current.apply { eraseColor(android.graphics.Color.TRANSPARENT) }
        } else {
            current?.recycle()
            Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888).also { target = it }
        }
        draw(Canvas(bitmap))
        destination.outputStream().buffered().use { check(bitmap.compress(Bitmap.CompressFormat.PNG, 100, it)) }
        // Avoid keeping an exceptional 2048px icon alive while loading the next app's resources.
        if (bitmap.allocationByteCount > 1024 * 1024) close()
    }

    override fun close() {
        target?.recycle()
        target = null
    }
}

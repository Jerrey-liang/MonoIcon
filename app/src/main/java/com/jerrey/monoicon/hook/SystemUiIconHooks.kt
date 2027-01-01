package com.jerrey.monoicon.hook

import android.content.Context
import android.content.pm.ApplicationInfo
import android.content.pm.PackageManager
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.drawable.Drawable
import android.graphics.drawable.BitmapDrawable
import com.jerrey.monoicon.color.IconDrawableCache
import com.jerrey.monoicon.config.ArtworkCutoutTarget
import com.jerrey.monoicon.config.ConfigManager
import com.jerrey.monoicon.config.IconSourceGroups
import com.jerrey.monoicon.logging.logd
import com.jerrey.monoicon.logging.loge
import com.jerrey.monoicon.logging.logi
import com.jerrey.monoicon.logging.logw
import com.jerrey.monoicon.theme.color.dynamic.PixelMonetColorEngine
import com.jerrey.monoicon.theme.mask.AospMonochromeMaskStrategy
import com.jerrey.monoicon.theme.mask.ApkIconArtwork
import com.jerrey.monoicon.theme.mask.LawniconsAssetSource
import com.jerrey.monoicon.theme.render.ColoredMonochromeDrawable
import com.jerrey.monoicon.theme.render.ThemedIconBuilder
import io.github.libxposed.api.XposedInterface
import io.github.libxposed.api.XposedInterface.Chain
import java.lang.ref.WeakReference
import java.util.concurrent.ConcurrentHashMap

/**
 * Notification app-icon hooks for the SystemUI process.
 *
 * HyperOS draws a notification's **app icon** (not the small icon) through MIUI's
 * `com.miui.systemui.graphics.AppIconsManager`, which has two consumers:
 *
 * - `getAppIconInner(pkg, userId, appInfo, pm)` → `ExpandedNotification.mAppIcon`
 *   → `Sbn.mAppIcon` → notification row / lock screen / mini window / fold & flip paths.
 * - `getAppIconBitmap(userId, pkg)` → `RemoteViews.setImageViewBitmap(R.id.app_icon, …)`
 *   — the *primary visible* path of the standard MIUI notification layout, which is
 *   why a drawable-only replacement is not enough.
 *
 * Both return values are replaced with the same drawable the desktop uses
 * ([ThemedIconBuilder] + [ConfigManager.iconShape]), so notification icons match the
 * desktop (including the circle shape). Everything is optional and fail-open: a
 * missing member, an unknown package or any `Throwable` returns MIUI's original value.
 *
 * `setSmallIcon` glyphs (StatusBarIconView), large icons / avatars
 * (`NotifImageUtil.getCustomAppIcon`) and system drawables (DND, …) never pass through
 * these two methods and are therefore untouched.
 */
internal object SystemUiIconHooks {

    private const val TAG = "MonoIcon.SystemUI"

    private const val CLASS_APP_ICONS_MANAGER = "com.miui.systemui.graphics.AppIconsManager"
    private const val CLASS_ICON_CUSTOMIZER = "miui.content.res.IconCustomizer"

    /** `public final Context mContext` on `AppIconsManager`. */
    private const val FIELD_CONTEXT = "mContext"

    private const val MAX_BITMAP_CACHE = 64

    /** Lazy one-shot init guard (needs an AppIconsManager instance for its Context). */
    @Volatile
    private var initialised = false

    /** Package invalidation replaces the APK drawable even when size and preferences stay the same. */
    private class CachedBitmap(raw: Drawable, bitmap: Bitmap) {
        val original = WeakReference(raw)
        val rendered = WeakReference(bitmap)
    }
    private val bitmapCache = ConcurrentHashMap<String, CachedBitmap>()

    /** Installs the two `AppIconsManager` hooks. */
    fun install(api: XposedInterface, cl: ClassLoader) {
        val managerClass = cl.loadClass(CLASS_APP_ICONS_MANAGER)
        var installed = 0

        val drawableMethod = try {
            managerClass.getDeclaredMethod(
                "getAppIconInner",
                String::class.java,
                Int::class.javaPrimitiveType,
                ApplicationInfo::class.java,
                PackageManager::class.java,
            )
        } catch (t: Throwable) {
            HookRegistry.discoveryFailed("SystemUiDrawable", t)
            null
        }
        if (drawableMethod != null) {
            installDrawableHook(api, drawableMethod)
            installed++
        }

        val bitmapMethod = try {
            managerClass.getDeclaredMethod(
                "getAppIconBitmap",
                Int::class.javaPrimitiveType,
                String::class.java,
            )
        } catch (t: Throwable) {
            HookRegistry.discoveryFailed("SystemUiBitmap", t)
            null
        }
        if (bitmapMethod != null) {
            installBitmapHook(api, bitmapMethod)
            installed++
        }

        if (installed == 0) {
            throw NoSuchMethodException("AppIconsManager exposes no app-icon entry point")
        }
        logi(TAG, "  ✓ SystemUiNotificationIcons methods=$installed")
    }

    /**
     * Guard against MIUI re-composing our own drawable:
     * `AppIconsManager.getIconStyleDrawable()` and
     * `IconLoader.convertToThemeStyleIcon()` both call
     * `IconCustomizer.generateIconStyleDrawable(...)`, which would otherwise wrap our
     * finished icon in a second MIUI plate/mask pass.
     */
    fun installStyledIconGuard(api: XposedInterface, cl: ClassLoader) {
        val customizer = cl.loadClass(CLASS_ICON_CUSTOMIZER)
        var installed = 0
        val signatures = listOf(
            arrayOf(Drawable::class.java),
            arrayOf(Drawable::class.java, java.lang.Boolean.TYPE),
        )
        for ((index, signature) in signatures.withIndex()) {
            val method = try {
                customizer.getDeclaredMethod("generateIconStyleDrawable", *signature)
            } catch (t: Throwable) {
                HookRegistry.discoveryFailed(if (index == 0) "SystemUiStyleDrawable" else "SystemUiStyleDrawableBoolean", t)
                null
            } ?: continue
            api.deoptimize(method)
            HookRegistry.intercept(api, method) { chain: Chain ->
                    val argument = chain.getArg(0)
                    styledIconResult(argument, method.returnType) ?: chain.proceed()
                }
            installed++
        }
        if (installed == 0) {
            throw NoSuchMethodException("generateIconStyleDrawable not found")
        }
        logi(TAG, "  ✓ SystemUiStyledIconGuard methods=$installed")
    }

    /** HyperOS 4's customizer declares BitmapDrawable, so its guard must honor that type. */
    internal fun styledIconResult(value: Any?, returnType: Class<*>): Drawable? {
        val drawable = value as? ColoredMonochromeDrawable ?: return null
        if (returnType.isInstance(drawable)) return drawable
        if (!returnType.isAssignableFrom(BitmapDrawable::class.java)) return null
        val width = drawable.bounds.width().takeIf { it > 0 } ?: drawable.intrinsicWidth
        val height = drawable.bounds.height().takeIf { it > 0 } ?: drawable.intrinsicHeight
        if (width <= 0 || height <= 0) return null
        val bounds = android.graphics.Rect(drawable.bounds)
        return try {
            BitmapDrawable(null, rasterize(drawable, width, height, Bitmap.DENSITY_NONE))
        } finally {
            drawable.bounds = bounds
        }
    }

    private fun installDrawableHook(api: XposedInterface, method: java.lang.reflect.Method) {
        api.deoptimize(method)
        HookRegistry.intercept(api, method) { chain: Chain ->
                ensureInitialised(chain.thisObject)
                if (!active()) return@intercept chain.proceed()

                val original = try {
                    chain.proceed()
                } catch (t: Throwable) {
                    logw(TAG, "[NotifIcon] proceed threw", t)
                    null
                }
                val icon = original as? Drawable ?: return@intercept original

                val pkg = chain.getArg(0) as? String
                val themed = try {
                    val app = chain.getArg(2) as? ApplicationInfo
                    if (pkg != null && app?.packageName == pkg) IconSourceGroups.observe(pkg, app)
                    themedDrawable(chain.thisObject, pkg, icon)
                } catch (t: Throwable) {
                    loge(TAG, "[NotifIcon] generate failed: ${t.message}", t)
                    null
                }
                themed ?: icon
            }
    }

    private fun installBitmapHook(api: XposedInterface, method: java.lang.reflect.Method) {
        api.deoptimize(method)
        HookRegistry.intercept(api, method) { chain: Chain ->
                ensureInitialised(chain.thisObject)
                if (!active()) return@intercept chain.proceed()

                val original = try {
                    chain.proceed()
                } catch (t: Throwable) {
                    logw(TAG, "[NotifIconBitmap] proceed threw", t)
                    null
                }
                val bitmap = original as? Bitmap ?: return@intercept original
                if (bitmap.isRecycled) return@intercept bitmap

                val pkg = chain.getArg(1) as? String
                val themed = try {
                    themedBitmap(chain.thisObject, pkg, bitmap)
                } catch (t: Throwable) {
                    loge(TAG, "[NotifIconBitmap] generate failed: ${t.message}", t)
                    null
                }
                themed ?: bitmap
            }
    }

    /** Notification icons follow the module's master switch; the feature stays enabled. */
    private fun active(): Boolean =
        ConfigManager.isEnabled() && ConfigManager.isNotificationIconsEnabled()

    private fun themedDrawable(manager: Any?, pkg: String?, fallback: Drawable?): Drawable? {
        if (pkg.isNullOrEmpty()) return null
        ensureInitialised(manager)
        val source = rawIconFor(manager, pkg) ?: fallback ?: return null
        val themed = ThemedIconBuilder.build(source, pkg) ?: return null
        logd(TAG, "[NotifIcon] themed pkg=$pkg src=${themed.source}")
        return themed.drawable
    }

    /**
     * Themed bitmap for the RemoteViews path, rendered at exactly the original size
     * (and density) so MIUI's notification layout is unaffected. Cached because
     * notifications re-bind frequently.
     */
    private fun themedBitmap(manager: Any?, pkg: String?, original: Bitmap): Bitmap? {
        if (pkg.isNullOrEmpty()) return null
        val width = original.width
        val height = original.height
        if (width <= 0 || height <= 0) return null

        ensureInitialised(manager)
        val preferences = ConfigManager.getEffectiveIconStyle(pkg)
        val colors = PixelMonetColorEngine.getIconColors()
        val raw = rawIconFor(manager, pkg)
        val source = raw ?: BitmapDrawable(contextOf(manager)?.resources, original)
        // Only a non-system app can acquire solid fill when the winning source changes.
        // Resolve that source before a cache hit, without copying the mask on every bind.
        val wantsSolid = preferences.activeCutout == ArtworkCutoutTarget.ICON_BACKGROUND_SOLID
        val nonSystemApp = IconSourceGroups.isNonSystemApp(pkg, allowLookup = wantsSolid)
        val resolved = if (wantsSolid && nonSystemApp) {
            ThemedIconBuilder.resolve(source, pkg) ?: return null
        } else null
        val key = "$pkg|${width}x$height|${original.density}|$preferences|" +
            "${colors.foreground}|${colors.background}|${resolved?.source}"
        if (raw != null) {
            bitmapCache[key]?.takeIf { it.original.get() === raw }?.rendered?.get()?.takeUnless { it.isRecycled }?.let {
                logd(TAG) { "[NotifIconBitmap] cache=hit pkg=$pkg ${width}x$height" }
                return it
            }
        }
        logd(TAG) { "[NotifIconBitmap] cache=miss pkg=$pkg ${width}x$height" }

        val icon = resolved ?: ThemedIconBuilder.resolve(source, pkg) ?: return null
        // RemoteViews receives only the final bitmap, so the cached mask never leaves this call.
        val tint = icon.color != 0 && icon.plate != 0
        val fixedRecipe = ThemedIconBuilder.Recipe(
            icon.mask ?: return null, if (tint) colors.foreground else icon.color,
            if (tint) colors.background else icon.plate, icon.source, icon.tonal, pkg, nonSystemApp,
        )
        val themed = ThemedIconBuilder.drawable(fixedRecipe, preferences, dynamicColors = false)
        val out = rasterize(themed.drawable, width, height, original.density)

        // A host fallback is temporary and may already be themed. Never reuse it as an APK icon.
        if (raw != null) {
            if (bitmapCache.size >= MAX_BITMAP_CACHE) bitmapCache.clear()
            bitmapCache[key] = CachedBitmap(raw, out)
        }
        logd(TAG, "[NotifIconBitmap] rendered pkg=$pkg ${width}x$height")
        return out
    }

    /**
     * Rasterizes [drawable] at exactly [width]×[height] (density preserved) for the
     * RemoteViews bitmap slot — MIUI's notification layout depends on the original
     * bitmap geometry, so the size must not change.
     */
    internal fun rasterize(drawable: Drawable, width: Int, height: Int, density: Int): Bitmap {
        val out = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        out.density = density
        val canvas = Canvas(out)
        drawable.setBounds(0, 0, width, height)
        drawable.draw(canvas)
        canvas.setBitmap(null)
        if (ThemedIconBuilder.isRendered(drawable)) ThemedIconBuilder.markRendered(out)
        return out
    }

    /**
     * Raw APK drawable for [pkg] (the AOSP mask pipeline's preferred input), cached in
     * [IconDrawableCache] under the package identity. Falls back to null so the caller
     * can use whatever MIUI handed us.
     */
    private fun rawIconFor(manager: Any?, pkg: String): Drawable? {
        IconDrawableCache.get(pkg)?.let {
            logd(TAG) { "[NotifIcon] original cache=hit pkg=$pkg" }
            return it
        }
        logd(TAG) { "[NotifIcon] original cache=miss pkg=$pkg" }
        val context = contextOf(manager) ?: return null
        return try {
            // The OEM application icon getter can replace a native monochrome layer with a themed bitmap.
            val icon = ApkIconArtwork.load(context.packageManager, pkg)
            IconDrawableCache.put(pkg, icon)
            icon
        } catch (error: Throwable) {
            logd(TAG) { "[NotifIcon] original unavailable pkg=$pkg fallback=host cause=${error.javaClass.simpleName}" }
            null
        }
    }

    /**
     * One-shot lazy init: SystemUI has no launcher View to piggyback on, so the
     * `AppIconsManager` instance provides the Context.
     */
    private fun ensureInitialised(manager: Any?) {
        if (initialised) return
        val context = contextOf(manager) ?: return
        try {
            PixelMonetColorEngine.init(context)
            LawniconsAssetSource.init(context)
            AospMonochromeMaskStrategy.initialize(context)
            PackageChangeReceiver.register(context)
            HyperOs4SystemEvents.register(context)
            initialised = true
            logi(TAG, "initialised in ${context.packageName}")
        } catch (t: Throwable) {
            logw(TAG, "init failed", t)
        }
    }

    private fun contextOf(manager: Any?): Context? = try {
        manager?.javaClass?.getField(FIELD_CONTEXT)?.get(manager) as? Context
    } catch (_: Throwable) {
        null
    }
}

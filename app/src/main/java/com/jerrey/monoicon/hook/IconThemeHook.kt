package com.jerrey.monoicon.hook

import com.jerrey.monoicon.BuildConfig
import android.content.pm.ApplicationInfo
import android.content.pm.LauncherActivityInfo
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.drawable.AdaptiveIconDrawable
import android.graphics.drawable.BitmapDrawable
import android.graphics.drawable.ColorDrawable
import android.graphics.drawable.Drawable
import android.os.Build
import android.os.Process
import com.jerrey.monoicon.color.IconColorCache
import com.jerrey.monoicon.color.IconDrawableCache
import com.jerrey.monoicon.color.IconColorExtractor
import com.jerrey.monoicon.color.PixelStyleColorExtractor
import com.jerrey.monoicon.config.ConfigManager
import com.jerrey.monoicon.identity.IdentityResolver
import com.jerrey.monoicon.logging.LogcatLogger
import com.jerrey.monoicon.logging.logd
import com.jerrey.monoicon.logging.loge
import com.jerrey.monoicon.logging.logw
import com.jerrey.monoicon.theme.IconContext
import com.jerrey.monoicon.theme.ThemeManager
import com.jerrey.monoicon.theme.color.dynamic.PixelMonetColorEngine
import com.jerrey.monoicon.theme.render.ColoredMonochromeDrawable
import com.jerrey.monoicon.theme.render.ThemedIconBuilder
import com.jerrey.monoicon.theme.render.LauncherIconRenderer
import com.jerrey.monoicon.theme.render.LauncherIconRequest
import com.jerrey.monoicon.theme.render.LauncherPaletteSnapshot
import io.github.libxposed.api.XposedInterface
import io.github.libxposed.api.XposedInterface.Chain
import io.github.libxposed.api.XposedModule
import io.github.libxposed.api.XposedModuleInterface
import java.util.concurrent.ConcurrentHashMap

private const val TAG = "MonoIcon.Hook"
private const val TAG_COLOR = "MonoIcon.Color"
private const val TAG_MASK = "MonoIcon.Mask"
private const val TAG_FOLDER = "MonoIcon.FolderLifecycle"

/** Boot timestamp for relative timing logs (ms since boot approx). */
private val bootTimeNs: Long = System.nanoTime()
private fun relMs(): Long = (System.nanoTime() - bootTimeNs) / 1_000_000L

/**
 * MonoIcon — Modern LSPosed API 101 module entry point.
 *
 * Hooks 6 icon-pipeline methods in HyperOS Launcher (com.miui.home) to
 * intercept the icon loading pipeline, plus 3 launch/back-home animation
 * hooks that keep the mono icons uniformly scaled during the window
 * animation (Phase 3.18-E: diagnostic MonochromeUtils hooks 1–4 live in
 * [DebugHooks], default off). All hooks use the official libxposed
 * interceptor-chain API.
 *
 * Pipeline (Phase 7): identity via [IdentityResolver], masks via the
 * unified [com.jerrey.monoicon.theme.mask.AospMonochromeMaskStrategy]
 * (AOSP android15 monochrome pipeline), caches via IconDrawableCache /
 * IconColorCache / MonochromeCache.
 *
 * Single entry class. No legacy adapters. No IXposedHookLoadPackage.
 * Listed in [META-INF/xposed/java_init.list].
 */
class IconThemeHook : XposedModule() {

    private val stats = HookStats(TAG)

    @Volatile
    private var isLauncherMainProcess = false
    private var runtimeProcessName = ""

    // Phase 3.11: Pixel-style icon color extraction（独立管线，不影响 mask 生成）
    private val colorExtractor = PixelStyleColorExtractor()

    // Phase 3.18-B: cached reflection handles (per declaring class)
    @Volatile
    private var cachedItemIconsField: java.lang.reflect.Field? = null

    /** Cached `getMBuddyInfo()` handle per view class (diagnostic log). */
    private val buddyMethodCache =
        ConcurrentHashMap<String, java.lang.reflect.Method>()

    /**
     * Bitmaps produced from a [ColoredMonochromeDrawable] by
     * `FloatingIconAnimHelper.drawableToBitmap` (used by both
     * `FloatingIconUtils.fillDrawable` and the classic `FloatingIconView2`
     * path). The animation and icon-binding hooks recognize finished MonoIcon
     * content after conversion, so it cannot enter mask generation again.
     * Weak keys — a bitmap stays marked only while the launcher holds it.
     */
    private val monoBitmapIds = java.util.Collections.synchronizedSet(
        java.util.Collections.newSetFromMap(java.util.WeakHashMap<Bitmap, Boolean>())
    )

    // SfAnim surface path (FloatingIconLayer2): cached reflection handles
    // for the stretch-branch decision (see installFloatingIconLayerClampHook).
    @Volatile
    private var floatingLayerDrawableField: java.lang.reflect.Field? = null
    @Volatile
    private var floatingLayerBackgroundField: java.lang.reflect.Field? = null

    // ═══════════════════════════════════════════════════════════════
    // Bootstrap
    // ═══════════════════════════════════════════════════════════════

    init {
        try {
            // Phase 3.18-A: 热路径日志默认关闭；debug 构建自动开启便于验证
            LogcatLogger.setDebugEnabled(BuildConfig.DEBUG)
            val pid = Process.myPid()
            android.util.Log.i(TAG, "═══ MonoIcon v${BuildConfig.VERSION_NAME} loaded — PID=$pid SDK=${Build.VERSION.SDK_INT} debugLog=${BuildConfig.DEBUG} ═══")
        } catch (_: Throwable) { /* never crash */ }
    }

    // ═══════════════════════════════════════════════════════════════
    // Lifecycle
    // ═══════════════════════════════════════════════════════════════

    override fun onModuleLoaded(param: XposedModuleInterface.ModuleLoadedParam) {
        runtimeProcessName = param.processName
        isLauncherMainProcess = !param.isSystemServer && param.processName == "com.miui.home"
        android.util.Log.i(TAG, "onModuleLoaded: process=${param.processName} systemServer=${param.isSystemServer}")
    }

    override fun onSystemServerStarting(param: XposedModuleInterface.SystemServerStartingParam) {
        runCatching { ThemeArchiveObserver.start(this, param.classLoader) }.onFailure {
            logw(TAG, "Theme archive monitoring unavailable: ${it.message}")
        }
    }

    override fun onPackageLoaded(param: XposedModuleInterface.PackageLoadedParam) {
        val pkg = param.packageName
        // Phase 11: the module now runs in two processes — the launcher (desktop /
        // folders / recents) and SystemUI (notification app icons). Each gets its own
        // hook set; neither installs the other's hooks.
        if (pkg != "com.miui.home" && pkg != "com.android.systemui") return
        if (pkg == "com.miui.home" && (!isLauncherMainProcess || !param.isFirstPackage)) return

        // HyperOS 4 gets launcher icons from its installed theme.
        if (pkg == "com.miui.home" &&
            (param.applicationInfo.flags and ApplicationInfo.FLAG_HAS_CODE == 0 || HyperOs4Environment.isVersion4())
        ) return

        HookDiagnostics.start(this, pkg, runtimeProcessName)
        // Phase 4.1: load configuration before installing hooks — a disabled
        // module installs nothing and leaves the host process untouched.
        ConfigManager.initForHooks(this)
        if (pkg == "com.miui.home" && ConfigManager.isEnabled() &&
            !com.jerrey.monoicon.safety.LauncherSafetyNative.begin()) {
            ConfigManager.disableForHooks()
            HookRegistry.skipPending("Launcher startup safety blocked installation")
            android.util.Log.w(TAG, "Startup safety blocked MonoIcon; launcher hooks will not be installed")
            return
        }
        // Phase 5: initialize ThemeManager (reads theme_id from remote prefs)
        ThemeManager.initForHooks(this)
        val enabled = ConfigManager.isEnabled()
        val cl = param.getDefaultClassLoader()
        android.util.Log.i(
            TAG,
            "onPackageLoaded: package=$pkg firstPackage=${param.isFirstPackage} enabled=$enabled",
        )

        if (pkg == "com.android.systemui") {
            HookRegistry.install("HyperOs4SystemEvents", required = false) {
                HyperOs4SystemEvents.install(this)
            }
            if (!enabled) {
                HookRegistry.skipPending("Module disabled")
                return
            }
            installSystemUiHooks(cl)
            return
        }

        android.util.Log.i(TAG, "MonoIcon enabled=$enabled — ${if (enabled) "installing hooks" else "skip hooks"}")
        android.util.Log.i(TAG, "ClassLoader: $cl")

        if (!enabled) {
            HookRegistry.skipPending("Module disabled")
            return
        }

        installHooks(cl)
    }

    /**
     * SystemUI-only hook set (Phase 11): notification app icons + the guard that stops
     * MIUI from re-styling our finished drawable. No launcher hook is installed here.
     */
    private fun installSystemUiHooks(cl: ClassLoader) {
        HookRegistry.install("SystemUiNotificationIcons", required = false) {
            SystemUiIconHooks.install(this, cl)
        }
        HookRegistry.install("SystemUiStyledIconGuard", required = false) {
            SystemUiIconHooks.installStyledIconGuard(this, cl)
        }

        android.util.Log.i(TAG, "Hooks installed: ${HookRegistry.installedCount}/${HookRegistry.size}")
        android.util.Log.i(TAG, HookRegistry.statusReport())
    }

    // ═══════════════════════════════════════════════════════════════
    // Hook installation
    // ═══════════════════════════════════════════════════════════════

    private fun installHooks(cl: ClassLoader) {
        // Phase 3.18-E: diagnostic hooks 1–4 (MonochromeUtils) moved to
        // DebugHooks — production default off.
        DebugHooks.install(this, cl)

        // Phase 4.0-C: HookRegistry — stable names, required/optional flags,
        // availability reporting. Same protective install behavior as before.
        HookRegistry.install("DesktopIcon", required = true) { installSetIconDrawable(cl) }
        HookRegistry.install("LargeIconGeometry", required = false) {
            LauncherLargeIconHooks.install(this, cl)
        }
        HookRegistry.install("FolderPreview", required = true) { installFolderSetImageDrawable(cl) }
        HookRegistry.install("RawIconProvider", required = true) { installGetActivityIcon(cl) }
        HookRegistry.install("SmallFolder", required = true) { installFolderSmallIconDrawable(cl) }
        HookRegistry.install("FolderIdentity", required = true) { installSetViewDrawable(cl) }
        // Kotlin synthetic lambda name — fragile across launcher builds → optional
        HookRegistry.install("FolderIdentity1x1", required = false) { installSetViewDrawable1x1(cl) }
        // Fix: prevent resetBackAnim from reverting the desktop icon to the
        // original colored icon (lambda$new$5 re-sets it from ShortcutInfo).
        HookRegistry.install("ResetBackAnim", required = true) { installResetBackAnim(cl) }
        // Fix: mark bitmaps produced from our monochrome drawable so the
        // launch-animation render paths can recognize them.
        HookRegistry.install("DrawableToBitmap", required = false) { installDrawableToBitmapHook(cl) }
        // Fix: classic (non-SfAnim) launch path — force uniform scaling instead
        // of the CLAMP shader branch when the animated icon is MonoIcon's.
        HookRegistry.install("DrawBackgroundUniform", required = false) { installDrawBackgroundHook(cl) }
        // Fix: SfAnim layer launch path — disable HMatchVTopExtend (non-uniform
        // vertical stretch) for MonoIcon layers. Core fix for folder-preview /
        // desktop launches under the default icon theme.
        HookRegistry.install("LayerIconClamp", required = true) { installFloatingIconLayerClampHook(cl) }
        // Fix: skip FloatingIconUtils.fillDrawable's bitmap + JNI preprocessing
        // for MonoIcon drawables (root cause of the remaining stretch — see
        // installFillDrawableSkipJniHook).
        HookRegistry.install("FillDrawableSkipJni", required = true) { installFillDrawableSkipJniHook(cl) }
        // Phase 9: circle icon shape — hijack MIUI's icon config/mask so icons
        // become circular without an MTZ theme (all hooks optional/pass-through
        // while the circle_icons toggle is off).
        CircleIconHooks.install(this, cl)
        // Phase 10: recents task icons — same themed drawable as the desktop.
        HookRegistry.install("RecentsIcon", required = false) { installRecentsIcon(cl) }
        // App-drawer search: the suggestion panel shown when the search field is
        // focused sets the ShortcutInfo's own icon on a plain ImageView, so it
        // never reaches ShortcutIcon.setIconDrawable (Hook 5).
        HookRegistry.install("DrawerSearchSuggestions", required = false) {
            installDrawerSearchSuggestions(cl)
        }

        android.util.Log.i(TAG, "Hooks installed: ${HookRegistry.installedCount}/${HookRegistry.size}")
        android.util.Log.i(TAG, HookRegistry.statusReport())
    }

    // ═══════════════════════════════════════════════════════════════
    // Hook 5: ShortcutIcon.setIconDrawable(Drawable, Bitmap)
    //
    // Phase 2 架构调整后的唯一主入口：getMonochrome() 在 HyperOS 桌面
    // 图标加载中从不被调用（桌面图标是 FancyDrawable/BitmapDrawable，
    // 不走 AdaptiveIconDrawable 分支）。setIconDrawable 是每个图标
    // 显示时必定调用的方法，因此在拦截器中把 drawable 替换为生成的
    // monochrome 版本。
    //
    // packageName 通过反射 ShortcutIcon.getShortcutInfo().getPackageName()
    // 获取（链上已有：thisObject → getShortcutInfo → getPackageName）。
    // ═══════════════════════════════════════════════════════════════

    private fun installSetIconDrawable(cl: ClassLoader) {
        val method = cl.loadClass("com.miui.home.launcher.ShortcutIcon")
            .getDeclaredMethod("setIconDrawable", Drawable::class.java, Bitmap::class.java)
        deoptimize(method)

        HookRegistry.intercept(this, method) { chain: Chain ->
                val start = System.nanoTime()

                // Phase 4.1: runtime switch — disabled = original launcher behavior
                if (!ConfigManager.isEnabled()) return@intercept chain.proceed()

                // Phase 4.0-B: lazy package-change receiver registration
                ensurePackageChangeReceiver(chain.thisObject)

                // Phase 2.7: 生成逻辑整体 try/catch，任何异常回落原始 drawable
                val replacementPair = try {
                    processIconReplacement(chain)
                } catch (t: Throwable) {
                    // 绝不 crash launcher：记录后回落原始行为
                    android.util.Log.e(TAG, "[setIconDrawable] process failed, falling back: ${t.message}")
                    null
                }

                val replacement = replacementPair?.first
                    ?: (chain.getArg(0) as? ColoredMonochromeDrawable)
                val result = if (replacement != null) {
                    // HyperOS 3 ShortcutIcon ignores its Bitmap parameter. Keep
                    // it unchanged; never expose the renderer's shared mask.
                    // BigShortcutIcon may opt out of roundedIcon(), so attach
                    // its actual layout geometry here, before either path.
                    val sized = LauncherLargeIconHooks.forView(chain.thisObject, replacement)
                    chain.proceed(arrayOf(sized, chain.getArg(1)))
                } else {
                    chain.proceed()
                }
                val elapsed = (System.nanoTime() - start) / 1_000_000L
                // Phase 2.7: 降噪 — 仅记录替换与否，完整描述交给 HookStats 统计
                logd(TAG) { "[setIconDrawable] replaced=${replacementPair != null} cost=${elapsed}ms" }
                stats.record("setIconDrawable", elapsed)
                result
            }
    }

    // ═══════════════════════════════════════════════════════════════
    // ═══════════════════════════════════════════════════════════════
    // Hook 6: FolderPreviewIconView.refreshIconDrawable(Drawable)
    //
    // Phase 3.10: 直接替换参数 → chain.proceed(replacement)
    // ═══════════════════════════════════════════════════════════════

    private fun installFolderSetImageDrawable(cl: ClassLoader) {
        val method = cl.loadClass("com.miui.home.folder.FolderPreviewIconView")
            .getDeclaredMethod("refreshIconDrawable", Drawable::class.java)
        deoptimize(method)

        HookRegistry.intercept(this, method) { chain: Chain ->
                processFolderIcon(chain, "Folder6", "folderSetImageDrawable")
            }
    }

    // ═══════════════════════════════════════════════════════════════
    // Hook 8: FolderIconPreviewContainer1X1$PreviewIconView.refreshIconDrawable
    //
    // 小文件夹预览（1x1 容器内的 PreviewIconView）。
    // 与 FolderPreviewIconView 共用相同的处理管线。
    // ═══════════════════════════════════════════════════════════════

    private fun installFolderSmallIconDrawable(cl: ClassLoader) {
        val method = cl.loadClass(
            "com.miui.home.folder.FolderIconPreviewContainer1X1\$PreviewIconView"
        ).getDeclaredMethod("refreshIconDrawable", Drawable::class.java)
        deoptimize(method)

        HookRegistry.intercept(this, method) { chain: Chain ->
                processFolderIcon(chain, "Folder8", null)
            }
    }

    // Phase 4.0-B: package change receiver (lazy, one-time registration)
    private val packageReceiverLock = Any()
    @Volatile
    private var packageReceiverRegistered = false

    /**
     * Lazily registers [PackageChangeReceiver] using the first available
     * view context. No context exists at onPackageLoaded time, so the
     * registration piggybacks on the first view-based hook invocation.
     * Silent no-op when the hook target is not a View (e.g. Hook 7).
     */
    private fun ensurePackageChangeReceiver(view: Any?) {
        if (packageReceiverRegistered) return
        val context = try {
            (view as? android.view.View)?.context
        } catch (_: Throwable) {
            null
        } ?: return
        initializeLauncherResources(context)
    }

    private fun initializeLauncherResources(context: Context) {
        synchronized(packageReceiverLock) {
            if (packageReceiverRegistered) return
            try {
                val appContext = context.applicationContext
                PackageChangeReceiver.register(appContext)
                LauncherPaletteSnapshot.initialize(
                    appContext,
                    runCatching { getRemotePreferences("monoicon_config") }.getOrNull(),
                )
                com.jerrey.monoicon.theme.mask.LawniconsAssetSource.init(appContext)
                com.jerrey.monoicon.theme.mask.AospMonochromeMaskStrategy.initialize(appContext)
                packageReceiverRegistered = true
            } catch (_: Throwable) {
                // isolation — registration must never crash the launcher
            }
        }
    }

    /**
     * Returns "set" / "null" / "err" for the view's mBuddyInfo presence
     * (diagnostic log only). Method handle cached per view class.
     */
    private fun buddyInfoState(view: Any?): String {
        if (view == null) return "null"
        val clazz = view.javaClass
        val method = buddyMethodCache[clazz.name] ?: run {
            val m = try {
                clazz.getMethod("getMBuddyInfo")
            } catch (_: Throwable) {
                null
            } ?: return "err"
            buddyMethodCache[clazz.name] = m
            m
        }
        return try {
            if (method.invoke(view) != null) "set" else "null"
        } catch (_: Throwable) {
            "err"
        }
    }

    /**
     * Shared folder preview processing for Hook 6 (FolderPreviewIconView)
     * and Hook 8 (FolderIconPreviewContainer1X1$PreviewIconView).
     *
     * Phase 3.18-A: extracted from the two identical intercept bodies.
     * - identity resolution order: mBuddyInfo → drawable constantState → viewIdentityMap.remove
     * - Phase 6.5: the drawable arrives unchanged from Hooks 9/10
     *   (LayerAdaptiveIconDrawable, same as the desktop path), so folder
     *   masks now come from the SAME AospMonochromeMaskStrategy pipeline
     *   as the MonoIcon-processed desktop icon.
     * - already-mono inputs (recycled view re-binds) pass through untouched.
     * - null-safe passthrough on failure.
     *
     * @param logPrefix Log tag prefix for debug output ("Folder6" / "Folder8").
     * @param statsName HookStats entry name; null disables stats recording (Hook 8).
     */
    private fun processFolderIcon(chain: Chain, logPrefix: String, statsName: String?): Any? {
        val start = if (statsName != null) System.nanoTime() else 0L
        val tMs = relMs()
        val viewHash = System.identityHashCode(chain.thisObject)

        // Phase 4.1: runtime switch — disabled = original launcher behavior
        if (!ConfigManager.isEnabled()) return chain.proceed()

        // Phase 4.0-B: lazy package-change receiver registration
        ensurePackageChangeReceiver(chain.thisObject)

        try {
            val d = chain.getArg(0) as? Drawable
            val dClass = d?.javaClass?.simpleName ?: "null"

            // Fix (Phase 3.17-class regression, Phase 6.5): recycled
            // folder-preview views re-bind with the ColoredMonochromeDrawable
            // we installed on the previous pass. Re-processing an
            // already-monochrome icon collapses it (the luminance mask of a
            // mono glyph is ~0 alpha → invisible folder icons, e.g.
            // googlequicksearchbox / kernelsu). Keep the existing
            // replacement unchanged — the view already shows the correct icon.
            if (isMonoAnimationDrawable(d)) {
                logd(TAG_FOLDER,
                    "[${logPrefix}Keep] t=$tMs vh=@${Integer.toHexString(viewHash)} " +
                    "dClass=$dClass already_mono")
                return chain.proceed()
            }

            // Phase 3.17: try mBuddyInfo → drawable constantState → viewIdentityMap (from Hook 9/10)
            val identity = IdentityResolver.resolveView(chain.thisObject)
                ?: d?.let { IdentityResolver.resolveDrawable(it) }
                ?: IdentityResolver.consumeView(viewHash)
            val cacheHit = if (identity != null) IconDrawableCache.get(identity) != null else false
            val mBuddyInfoNow = buddyInfoState(chain.thisObject)

            logd(TAG_FOLDER,
                "[${logPrefix}Enter] t=$tMs vh=@${Integer.toHexString(viewHash)} " +
                "dClass=$dClass identity=${identity ?: "NULL"} " +
                "cacheHit=$cacheHit mBuddyInfo=$mBuddyInfoNow")

            if (d == null) {
                logd(TAG_FOLDER, "[${logPrefix}Pass] t=$tMs vh=@${Integer.toHexString(viewHash)} reason=drawable_null")
                return chain.proceed()
            }

            // Phase 6.0: combined mask + color (IconColorCache hit → app-specific hue)
            val iconResult = ThemeManager.currentTheme.generateIcon(d, identity, IconContext.FOLDER_PREVIEW)
            val mask = iconResult.mask
            if (mask == null) {
                logw(TAG_FOLDER,
                    "[${logPrefix}Fail] t=$tMs vh=@${Integer.toHexString(viewHash)} " +
                    "identity=${identity ?: "NULL"} reason=mask_null")
                return chain.proceed()
            }

            // Phase 6.0: ColoredMonochromeDrawable renders mask with SRC_IN color;
            // Phase 3.18-D: hand the launcher a private copy (cache bitmap never shared)
            val safeMask = mask.copy(Bitmap.Config.ARGB_8888, false) ?: mask
            val preferences = ConfigManager.getEffectiveIconStyle(identity)
            val replacement = ColoredMonochromeDrawable(
                safeMask,
                iconResult.color,
                iconResult.plate,
                roundnessPercent = preferences.roundnessPercent,
                sizePercent = preferences.sizePercent,
                generatedBorderRatio = preferences.generatedBorderRatio,
                generatedArtworkRadiusFraction = preferences.generatedArtworkRadiusFraction,
                adjustGeneratedBorder = com.jerrey.monoicon.theme.render.adjustsGeneratedBorder(iconResult.source),
                tonal = iconResult.tonal,
                identity = identity,
            )

            logd(TAG_FOLDER,
                "[${logPrefix}Replace] t=$tMs vh=@${Integer.toHexString(viewHash)} " +
                "identity=${identity ?: "NULL"} " +
                "original=$dClass " +
                "replacement=${replacement.javaClass.simpleName} " +
                "rawCached=${iconResult.rawUsed} " +
                "maskW=${mask.width} maskH=${mask.height}")
            return chain.proceed(arrayOf<Any>(replacement))
        } catch (t: Throwable) {
            loge(TAG_FOLDER,
                "[${logPrefix}Crash] t=$tMs vh=@${Integer.toHexString(viewHash)} " +
                "error=${t.message}", t)
            return chain.proceed()
        } finally {
            if (statsName != null) {
                val elapsed = (System.nanoTime() - start) / 1_000_000L
                stats.record(statsName, elapsed)
            }
        }
    }

    // ═══════════════════════════════════════════════════════════════
    // Hook 9: BaseFolderIconPreviewContainer2X2.setViewDrawable
    //
    // Phase 3.17: identity pre-resolution for the folder preview lifecycle.
    // setViewDrawable receives IShortcutInfo BEFORE calling setImageDrawable,
    // but the internal sequence is:
    //   1. drawable.setColorFilter(iShortcutInfo.getColorFilter())
    //   2. folderPreviewIconView.setImageDrawable(drawable)  ← our hook 6/8 fires
    //   3. folderPreviewIconView.setMBuddyInfo(iShortcutInfo)
    //
    // Phase 6.5: this hook now ONLY binds view→identity (the timing bridge
    // for Hook 6/8) and passes the drawable through unchanged. Previously it
    // swapped in the raw APK AdaptiveIconDrawable, which made the folder mask
    // pipeline diverge from the desktop one (native monochrome layers, no
    // launcher icon mask → square / washed-out / inconsistent folder icons).
    // With the pass-through, folder and desktop consume the SAME
    // LayerAdaptiveIconDrawable through the SAME AospMonochromeMaskStrategy,
    // so folder previews match the MonoIcon-processed desktop icon.
    // ═══════════════════════════════════════════════════════════════

    private fun installSetViewDrawable(cl: ClassLoader) {
        val iShortcutInfoClass = cl.loadClass("com.miui.home.data.IShortcutInfo")
        val folderPreviewIconViewClass = cl.loadClass("com.miui.home.folder.FolderPreviewIconView")
        val method = cl.loadClass("com.miui.home.folder.BaseFolderIconPreviewContainer2X2")
            .getDeclaredMethod("setViewDrawable",
                iShortcutInfoClass,
                folderPreviewIconViewClass,
                Drawable::class.java)
        deoptimize(method)

        HookRegistry.intercept(this, method) { chain: Chain ->
                val tMs = relMs()

                // Phase 4.1: runtime switch — disabled = original launcher behavior
                if (!ConfigManager.isEnabled()) return@intercept chain.proceed()

                try {
                    // Phase 4.0-B: lazy package-change receiver registration
                    ensurePackageChangeReceiver(chain.thisObject)

                    val si = chain.getArg(0)  // IShortcutInfo
                    val d = chain.getArg(2) as? Drawable
                    val dClass = d?.javaClass?.simpleName ?: "null"
                    val identity = IdentityResolver.resolveShortcutInfo(si)

                    // Phase 3.17: store identity for Hook 6/8 to find before
                    // setMBuddyInfo runs. Drawable is passed through untouched
                    // (Phase 6.5: unified desktop/folder mask pipeline).
                    val view = chain.getArg(1)
                    if (view != null && identity != null) {
                        IdentityResolver.bindView(System.identityHashCode(view), identity)
                    }
                    logd(TAG_FOLDER,
                        "[ViewDrawable] t=$tMs identity=${identity ?: "NULL"} " +
                        "originalDrawable=$dClass passThrough=true")

                    chain.proceed()
                } catch (t: Throwable) {
                    loge(TAG_FOLDER,
                        "[ViewDrawableCrash] t=$tMs error=${t.message}", t)
                    chain.proceed()
                }
            }
    }

    // ═══════════════════════════════════════════════════════════════
    // Hook 10: FolderIconPreviewContainer1X1.loadItemIcons$lambda$0
    //
    // Phase 3.17: 1x1 (small folder) equivalent of Hook 9.
    // The 1x1 container does NOT use setViewDrawable — it calls
    // refreshIconDrawable directly on PreviewIconView items.
    // loadItemIcons$lambda$0 is the Kotlin synthetic that receives
    // IShortcutInfo (identity) + Drawable before refreshIconDrawable.
    //
    // Phase 6.5: identity binding only, drawable passes through unchanged —
    // same unified desktop/folder pipeline as Hook 9.
    //
    // Signature: (IShortcutInfo, FolderIconPreviewContainer1X1, int, Drawable)
    //   arg 0 = IShortcutInfo → identity source
    //   arg 1 = container → to access mItemIcons[i]
    //   arg 2 = index i
    //   arg 3 = Drawable (passed through)
    // ═══════════════════════════════════════════════════════════════

    private fun installSetViewDrawable1x1(cl: ClassLoader) {
        val iShortcutInfoClass = cl.loadClass("com.miui.home.data.IShortcutInfo")
        val containerClass = cl.loadClass("com.miui.home.folder.FolderIconPreviewContainer1X1")
        // Synthetic method: loadItemIcons$lambda$0 — escape $ for Kotlin string interpolation
        val methodName = "loadItemIcons\$lambda\$0"
        val method = containerClass.getDeclaredMethod(methodName,
            iShortcutInfoClass, containerClass, Integer.TYPE, Drawable::class.java)
        deoptimize(method)

        HookRegistry.intercept(this, method) { chain: Chain ->
                val tMs = relMs()

                // Phase 4.1: runtime switch — disabled = original launcher behavior
                if (!ConfigManager.isEnabled()) return@intercept chain.proceed()

                try {
                    // Phase 4.0-B: lazy package-change receiver registration
                    ensurePackageChangeReceiver(chain.thisObject)

                    val si = chain.getArg(0)  // IShortcutInfo
                    val container = chain.getArg(1)
                    val idx = chain.getArg(2) as? Int ?: 0
                    val d = chain.getArg(3) as? Drawable
                    val dClass = d?.javaClass?.simpleName ?: "null"
                    val identity = IdentityResolver.resolveShortcutInfo(si)

                    // Phase 3.17: bind the target PreviewIconView's identity
                    // for Hook 8; the drawable passes through unchanged
                    // (Phase 6.5: unified desktop/folder mask pipeline).
                    try {
                        val itemIconsField = cachedItemIconsField ?: run {
                            containerClass.getDeclaredField("mItemIcons").also {
                                it.isAccessible = true
                                cachedItemIconsField = it
                            }
                        }
                        val itemIcons = itemIconsField.get(container) as? Array<*>
                        if (itemIcons != null && idx < itemIcons.size) {
                            val view = itemIcons[idx]
                            if (view != null && identity != null) {
                                IdentityResolver.bindView(System.identityHashCode(view), identity)
                            }
                        }
                    } catch (_: Throwable) { }

                    logd(TAG_FOLDER,
                        "[ViewDrawable1x1] t=$tMs idx=$idx identity=${identity ?: "NULL"} " +
                        "originalDrawable=$dClass passThrough=true")

                    chain.proceed()
                } catch (t: Throwable) {
                    loge(TAG_FOLDER,
                        "[ViewDrawable1x1Crash] t=$tMs error=${t.message}", t)
                    chain.proceed()
                }
            }
    }

    // ═══════════════════════════════════════════════════════════════
    // Hook: ShortcutIcon.resetBackAnim — prevent the "revert to colored"
    //
    // resetBackAnim's non-adaptive branch posts a runnable that re-sets the
    // icon drawable from ShortcutInfo.getIconDrawable() — the ORIGINAL colored
    // icon (see ShortcutIcon.lambda$new$5). It bypasses setIconDrawable (our
    // Hook 5) via setOriginalDrawableAndRoundedDrawable when the icon is
    // invisible. Skip resetBackAnim while our ColoredMonochromeDrawable is
    // installed so the icon stays monochrome after the back-home animation.
    // (Fixes: launching the same app repeatedly then exiting made the desktop
    // icon revert to the app's original colored icon.)
    // ═══════════════════════════════════════════════════════════════

    private fun installResetBackAnim(cl: ClassLoader) {
        val method = cl.loadClass("com.miui.home.launcher.ShortcutIcon")
            .getDeclaredMethod("resetBackAnim")
        deoptimize(method)

        HookRegistry.intercept(this, method) { chain: Chain ->
                try {
                    val icon = chain.thisObject
                    val drawable = icon.javaClass.getMethod("getIconDrawable").invoke(icon) as? Drawable
                    if (drawable is ColoredMonochromeDrawable) {
                        return@intercept null
                    }
                } catch (_: Throwable) { }
                chain.proceed()
            }
    }

    // ═══════════════════════════════════════════════════════════════
    // Launch / back-home animation fixes (default-theme stretch)
    //
    // Root cause (verified against the decompiled launcher 7.00.00.2259,
    // outer_res/res_apk_decoded/original):
    //
    // With the DEFAULT icon theme `DeviceConfigs.isDefaultMiuiIcon()` is
    // true, so for non-adaptive drawables (our ColoredMonochromeDrawable)
    // the launcher enables its "clamp/extend" branches:
    //
    // 1. SfAnim surface path — `FloatingIconLayer2.createLayerSurface()`
    //    calls `getMIsClamp()`, which returns true under the default theme
    //    (target.isCrop() defaults to true). `setupStretchType()` then
    //    selects `StretchType.HMatchVTopExtend` for the BACKGROUND layer,
    //    and `setMatrixAndClip()` scales the square icon surface
    //    NON-uniformly into the tall app-window rect via
    //    `Matrix.setRectToRect(..., Matrix.ScaleToFit.START)` — the mono
    //    glyph is vertically stretched to the full window height during
    //    the launch animation. Custom icon themes return false from
    //    `getMIsClamp()` and take the uniform `VMatchHCenter` branch,
    //    which is exactly why custom themes render correctly.
    //
    // 2. Classic view path — `FloatingIconView2` / `FloatingIconAnimHelper`
    //    take the CLAMP `BitmapShader` branch (`extendImage`) under the
    //    default theme instead of `cuttingImage` (uniform scale by width,
    //    the branch custom-theme icons take via isCrop()==false). Note that
    //    `centerImage` (uniform by height) would fill the whole tall window
    //    rect and visually reads as a vertical stretch, so the hook below
    //    forces mIsCutting=true instead.
    //
    // 3. Verified on device (bitmap dumps): the real corruption is earlier —
    //    `FloatingIconUtils.fillDrawable` converts our drawable to a bitmap
    //    and `JNIHelper.processBitmap` stretches the glyph vertically INSIDE
    //    that bitmap under the default theme. `FillDrawableSkipJni` returns
    //    our drawable directly so the conversion/JNI never runs (same path
    //    custom themes take via isNotFill).
    //
    // The hooks below force the same branches that custom themes use,
    // whenever the animated icon is a MonoIcon drawable/bitmap.
    // ═══════════════════════════════════════════════════════════════

    private fun installDrawableToBitmapHook(cl: ClassLoader) {
        val method = cl.loadClass("com.miui.home.launcher.anim.util.FloatingIconAnimHelper")
            .getDeclaredMethod("drawableToBitmap", Drawable::class.java, Integer.TYPE, Integer.TYPE)
        deoptimize(method)

        HookRegistry.intercept(this, method) { chain: Chain ->
                val drawable = chain.getArg(0) as? Drawable
                val result = chain.proceed() as? Bitmap
                if (isMonoAnimationDrawable(drawable) && result != null) {
                    monoBitmapIds.add(result)
                    logd(TAG, "[DrawableToBitmap] marked mono bitmap ${result.width}x${result.height}")
                }
                result
            }
    }

    private fun installDrawBackgroundHook(cl: ClassLoader) {
        val method = cl.loadClass("com.miui.home.launcher.anim.util.FloatingIconAnimHelper")
            .getDeclaredMethod("drawBackground",
                Canvas::class.java,
                android.graphics.Path::class.java,
                android.widget.FrameLayout.LayoutParams::class.java,
                Integer.TYPE)
        deoptimize(method)

        HookRegistry.intercept(this, method) { chain: Chain ->
                try {
                    val helper = chain.thisObject
                    val bgField = helper.javaClass.getDeclaredField("mBackgroundBitmapDrawable")
                    bgField.isAccessible = true
                    val bg = bgField.get(helper) as? Drawable
                    if (isMonoAnimationDrawable(bg)) {
                        // Force the cuttingImage branch (uniform scale by WIDTH,
                        // icon size follows the animating rect width — the same
                        // branch custom-theme icons take via isCrop()==false).
                        // centerImage scales by HEIGHT, which fills the whole
                        // tall window rect and looks like a vertical stretch.
                        val cuttingField = helper.javaClass.getDeclaredField("mIsCutting")
                        cuttingField.isAccessible = true
                        cuttingField.setBoolean(helper, true)
                        // Belt-and-braces: also keep the CLAMP shader branch off.
                        val clampField = helper.javaClass.getDeclaredField("mIsClamp")
                        clampField.isAccessible = true
                        clampField.setBoolean(helper, false)
                        logd(TAG, "[DrawBackground] mono bg=${bg?.javaClass?.simpleName ?: "?"} → forced mIsCutting=true, mIsClamp=false")
                    }
                } catch (_: Throwable) {
                    // isolation — a failed inspection must never break the animation
                }
                chain.proceed()
            }
    }

    /**
     * SfAnim layer path — the core fix for the folder-preview launch
     * stretch under the default theme.
     *
     * `FloatingIconLayer2.getMIsClamp()` feeds two decisions:
     * - `isNotFill()`: false → `FloatingIconUtils.fillDrawable` converts the
     *   drawable into a bitmap (true → the original drawable is used);
     * - `getStretchTypeByLayerType(BACKGROUND)`: true →
     *   `StretchType.HMatchVTopExtend` → `Matrix.setRectToRect(...,
     *   ScaleToFit.START)` stretches the square icon surface non-uniformly
     *   into the tall window rect (vertical stretch of the mono glyph);
     *   false → `VMatchHCenter` → uniform scaling (custom-theme behavior).
     *
     * For MonoIcon layers we force `false`, so the SF launch animation
     * renders our icon exactly like a custom-theme icon: uniform scaling,
     * horizontally centered, no bitmap conversion.
     */
    private fun installFloatingIconLayerClampHook(cl: ClassLoader) {
        val method = cl.loadClass("com.miui.home.recents.views.FloatingIconLayer2")
            .getDeclaredMethod("getMIsClamp")
        deoptimize(method)

        HookRegistry.intercept(this, method) { chain: Chain ->
                try {
                    if (isMonoFloatingLayer(chain.thisObject)) {
                        logd(TAG, "[LayerIconClamp] mono layer → forced getMIsClamp=false")
                        return@intercept java.lang.Boolean.FALSE
                    }
                } catch (_: Throwable) { }
                chain.proceed()
            }
    }

    /**
     * Core fix for the remaining launch-animation stretch (verified on
     * device by dumping the actual bitmaps).
     *
     * `FloatingIconUtils.fillDrawable` runs for non-adaptive drawables
     * under the DEFAULT icon theme and converts the drawable into a bitmap,
     * then calls `JNIHelper.processBitmap(bitmap, w, h, alpha)` which
     * stretches the icon glyph VERTICALLY to fill the whole bitmap height
     * (the launcher's "clamp/extend" preprocessing). The stretched pixels
     * are therefore baked in BEFORE any draw branch runs — switching
     * mIsClamp/mIsCutting afterwards cannot undo it.
     *
     * Custom icon themes take the `isNotFill` early-return path and never
     * reach the conversion, which is why they render correctly. Returning
     * our drawable directly makes MonoIcon take the same no-conversion
     * path: mBackground stays our ColoredMonochromeDrawable (which draws
     * the glyph FIT-centered and never distorts), and the
     * DrawBackgroundUniform hook routes rendering through `cuttingImage`
     * (uniform scaling), exactly like custom-theme icons.
     */
    private fun installFillDrawableSkipJniHook(cl: ClassLoader) {
        // fillDrawable is a Kotlin Companion method: it lives on the
        // FloatingIconUtils$Companion nested class, not on FloatingIconUtils.
        val method = cl.loadClass("com.miui.home.recents.views.FloatingIconUtils\$Companion")
            .getDeclaredMethod("fillDrawable",
                Drawable::class.java,
                java.lang.Boolean.TYPE, java.lang.Integer.TYPE, java.lang.Integer.TYPE,
                java.lang.Boolean.TYPE, java.lang.Boolean.TYPE, java.lang.Integer.TYPE)
        deoptimize(method)

        HookRegistry.intercept(this, method) { chain: Chain ->
                val drawable = chain.getArg(0) as? Drawable
                if (drawable is ColoredMonochromeDrawable) {
                    logd(TAG, "[FillDrawable] mono drawable → skip bitmap/JNI conversion")
                    return@intercept drawable
                }
                chain.proceed()
            }
    }

    /** True when [drawable] is a MonoIcon drawable or a bitmap produced from one. */
    private fun isMonoAnimationDrawable(drawable: Drawable?): Boolean {
        if (drawable is ColoredMonochromeDrawable) return true
        if (drawable is BitmapDrawable) {
            val bm = drawable.bitmap
            if (bm != null && monoBitmapIds.contains(bm)) return true
        }
        return false
    }

    /** True when an SfAnim [com.miui.home.recents.views.FloatingIconLayer2] carries a MonoIcon icon. */
    private fun isMonoFloatingLayer(layer: Any?): Boolean {
        if (layer == null) return false
        try {
            val cls = layer.javaClass
            val dField = floatingLayerDrawableField ?: cls.getDeclaredField("mDrawable").also {
                it.isAccessible = true
                floatingLayerDrawableField = it
            }
            if (isMonoAnimationDrawable(dField.get(layer) as? Drawable)) return true
            val bField = floatingLayerBackgroundField ?: cls.getDeclaredField("mBackground").also {
                it.isAccessible = true
                floatingLayerBackgroundField = it
            }
            if (isMonoAnimationDrawable(bField.get(layer) as? Drawable)) return true
        } catch (_: Throwable) { }
        return false
    }

    // ═══════════════════════════════════════════════════════════════
    // App-drawer search suggestions (ZeroMaskAdapter)
    //
    // `RecommendAppsViewHolder.onBindHolder(AppInfo, int)` copies
    // `AppInfo.getIconDrawable()` — the launcher's original colored icon — into
    // the holder's `icon` ImageView; `lambda$onBindHolder$0(AppInfo, Drawable)`
    // does the same later when the icon had to be fetched first. Neither goes
    // through ShortcutIcon, so after either returns the ImageView is re-themed
    // with the same raw-APK pipeline the desktop uses.
    // ═══════════════════════════════════════════════════════════════

    private fun installDrawerSearchSuggestions(cl: ClassLoader) {
        val holderClass = cl.loadClass(
            "com.miui.home.launcher.allapps.search.ZeroMaskAdapter\$RecommendAppsViewHolder"
        )
        val appInfoClass = cl.loadClass("com.miui.home.launcher.AppInfo")
        val iconField = holderClass.getDeclaredField("icon").apply { isAccessible = true }
        val bind = holderClass.getDeclaredMethod("onBindHolder", appInfoClass, Integer.TYPE)
        deoptimize(bind)
        HookRegistry.intercept(this, bind) { chain: Chain ->
            val result = chain.proceed()
            themeSuggestionIcon(iconField, chain.thisObject, chain.getArg(0))
            result
        }
        // Synthetic lambda name can change between launcher builds: best effort.
        runCatching {
            val late = holderClass.getDeclaredMethod(
                "lambda\$onBindHolder\$0", appInfoClass, Drawable::class.java,
            )
            deoptimize(late)
            HookRegistry.intercept(this, late) { chain: Chain ->
                val result = chain.proceed()
                themeSuggestionIcon(iconField, chain.thisObject, chain.getArg(0))
                result
            }
        }
    }

    private fun themeSuggestionIcon(iconField: java.lang.reflect.Field, holder: Any?, info: Any?) {
        if (!ConfigManager.isEnabled()) return
        try {
            val image = iconField.get(holder) as? android.widget.ImageView ?: return
            if (image.drawable is ColoredMonochromeDrawable) return
            val identity = IdentityResolver.resolveLauncherInfo(info) ?: return
            ConfigManager.refreshIconPreferences()
            val request = LauncherIconRequest(
                identity.component, identity.user, image.resources.displayMetrics.densityDpi,
                image.resources.configuration.hashCode(),
            )
            val raw = LauncherLargeIconSource.capture(image.context, request) { captured, drawable ->
                extractEarlyIconColor(captured, drawable, "RawAPKResource")
            } ?: return
            val themed = LauncherIconRenderer.build(request, raw) ?: return
            image.setImageDrawable(themed.drawable)
        } catch (t: Throwable) {
            // never break the suggestion panel: it keeps the original icon
            logd(TAG) { "[DrawerSearch] theming failed: ${t.message}" }
        }
    }

    // ═══════════════════════════════════════════════════════════════
    // Hook 7: IconProvider.getActivityIcon(LauncherActivityInfo)
    //
    // Capture the activity's APK resource during icon loading. OEM icon
    // getters can return a theme override even before this provider runs.
    // ═══════════════════════════════════════════════════════════════

    private fun installGetActivityIcon(cl: ClassLoader) {
        val providerClass = cl.loadClass("com.miui.home.icon.IconProvider")
        val method = providerClass.getDeclaredMethod("getActivityIcon", LauncherActivityInfo::class.java)
        val contextField = runCatching {
            providerClass.getDeclaredField("mContext").apply { isAccessible = true }
        }.getOrNull()
        deoptimize(method)

        HookRegistry.intercept(this, method) { chain: Chain ->
                // Phase 4.1: runtime switch — disabled = original launcher behavior
                if (!ConfigManager.isEnabled()) return@intercept chain.proceed()

                val info = chain.getArg(0) as? LauncherActivityInfo
                val context = runCatching { contextField?.get(chain.thisObject) as? Context }.getOrNull()
                // IconCache.cacheLocked / ShortcutInfo.getIconDrawable assert
                // a worker thread in HyperOS 3. Finish preparation before their
                // existing async result is posted back to the UI thread.
                if (info != null && context != null) {
                    try {
                        initializeLauncherResources(context)
                        val component = info.componentName
                        val identity = "${component.packageName}/${component.className}"
                        val request = LauncherIconRequest(
                            identity, info.user, context.resources.displayMetrics.densityDpi,
                            context.resources.configuration.hashCode(),
                        )
                        // OEM icon getters can already apply the user's theme.
                        // Read the activity's APK resource through the same
                        // profile/density-aware capture used for large icons.
                        LauncherLargeIconSource.capture(context, request) { capturedInfo, raw ->
                            extractEarlyIconColor(capturedInfo, raw, "RawAPKResource")
                        }
                    } catch (t: Throwable) {
                        logd(TAG) { "[RawIconProvider] preparation failed: ${t.message}" }
                    }
                }
                chain.proceed()
            }
    }

    // ═══════════════════════════════════════════════════════════════
    // Phase 3.15: 早期颜色提取（IconProvider 加载阶段）
    // ═══════════════════════════════════════════════════════════════

    /**
     * 从刚加载完成的图标 drawable 中提取代表色并存入 [IconColorCache]。
     *
     * 此时 [drawable] 可能是：
     * - AdaptiveIconDrawable（保留完整色彩，尚未被 HyperOS theme 覆盖）
     * - BitmapDrawable
     * - 其他
     *
     * @param info LauncherActivityInfo（用于获取组件名）。
     * @param drawable 刚加载的图标（完整色彩）。
     */
    private fun extractEarlyIconColor(info: LauncherActivityInfo, drawable: Drawable, sourceLabel: String = "Adaptive") {
        val previousBounds = android.graphics.Rect(drawable.bounds)
        try {
            val cn = info.componentName ?: return
            val component = "${cn.packageName}/${cn.className}"

            val (colorBitmap, srcLabel) = when {
                drawable is AdaptiveIconDrawable -> {
                    val w = drawable.intrinsicWidth.coerceAtLeast(1)
                    val h = drawable.intrinsicHeight.coerceAtLeast(1)
                    val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
                    val canvas = Canvas(bmp)
                    drawable.setBounds(0, 0, w, h)
                    drawable.draw(canvas)
                    Pair(bmp, sourceLabel)
                }
                drawable is BitmapDrawable -> {
                    Pair(drawable.bitmap, "Bitmap")
                }
                else -> {
                    val w = drawable.intrinsicWidth.coerceAtLeast(1)
                    val h = drawable.intrinsicHeight.coerceAtLeast(1)
                    val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
                    val canvas = Canvas(bmp)
                    drawable.setBounds(0, 0, w, h)
                    drawable.draw(canvas)
                    Pair(bmp, "Canvas")
                }
            }

            if (!colorBitmap.isRecycled) {
                val extractedColor = colorExtractor.extractDominantColor(colorBitmap)
                IconColorCache.put(component, extractedColor)
                logd(TAG_COLOR,
                    "[EarlyColorExtract] component=$component " +
                    "drawable=${drawable.javaClass.simpleName} " +
                    "color=0x${extractedColor.toUInt().toString(16).uppercase().padStart(8, '0')} " +
                    "source=$srcLabel " +
                    "width=${colorBitmap.width} " +
                    "height=${colorBitmap.height}")
                if (drawable !is BitmapDrawable) {
                    colorBitmap.recycle()
                }
            }
        } catch (t: Throwable) {
            logw(TAG_COLOR, "[EarlyColorExtractFail] component=${info.componentName} reason=${t.message}")
        } finally {
            drawable.bounds = previousBounds
        }
    }

    // ═══════════════════════════════════════════════════════════════
    // Phase 3.16: Mask input diagnostics
    // ═══════════════════════════════════════════════════════════════

    /** 记录生成的 mask bitmap 质量信息。 */
    private fun diagMaskRender(mask: Bitmap, identity: String, source: Int) {
        // Phase 3.18-A: 诊断采样成本较高，日志关闭时整体跳过
        if (!LogcatLogger.isDebugEnabled) return
        val w = mask.width
        val h = mask.height
        var alpha255 = 0
        var nonZeroAlpha = 0
        var rgbNonZero = 0
        var lumSum = 0L
        val step = maxOf(1, minOf(w, h) / 16)
        var sampleCount = 0
        var y = 0
        while (y < h) {
            var x = 0
            while (x < w) {
                val p = mask.getPixel(x, y)
                val a = (p shr 24) and 0xFF
                if (a == 255) alpha255++
                if (a > 0) {
                    nonZeroAlpha++
                    val r = (p shr 16) and 0xFF
                    val g = (p shr 8) and 0xFF
                    val b = p and 0xFF
                    if ((r or g or b) != 0) rgbNonZero++
                    lumSum += ((0.299 * r + 0.587 * g + 0.114 * b).toInt())
                }
                sampleCount++
                x += step
            }
            y += step
        }
        val avgLum = if (nonZeroAlpha > 0) lumSum / nonZeroAlpha else 0L
        val center = mask.getPixel(w / 2, h / 2)
        val corner = mask.getPixel(0, 0)
        val srcLabel = when (source) {
            SOURCE_NATIVE -> "NATIVE"
            SOURCE_FOREGROUND -> "FOREGROUND"
            SOURCE_AOSP_ADAPTIVE -> "AOSP_ADAPTIVE"
            SOURCE_AOSP_ADAPTIVE_SILHOUETTE -> "AOSP_ADAPTIVE_SILHOUETTE"
            SOURCE_AOSP_LEGACY -> "AOSP_LEGACY"
            SOURCE_LAWNICONS -> "LAWNICONS"
            com.jerrey.monoicon.theme.mask.MaskStrategy.SOURCE_PERFECT_ICONS -> "PERFECT_ICONS"
            else -> "LUMA"
        }
        logd(TAG_MASK,
            "[MaskRender] package=$identity source=$srcLabel " +
            "w=$w h=$h alpha255=$alpha255 nonZeroAlpha=$nonZeroAlpha " +
            "rgbNonZero=$rgbNonZero avgLum=$avgLum " +
            "center=0x${Integer.toHexString(center)} " +
            "corner=0x${Integer.toHexString(corner)} " +
            "sampleCount=$sampleCount")
    }

    /** 记录进入 mask 生成管线的 drawable 结构信息。 */
    private fun diagMaskInput(drawable: Drawable, identity: String) {
        // Phase 3.18-A: 诊断反射成本较高，日志关闭时整体跳过
        if (!LogcatLogger.isDebugEnabled) return
        try {
            val cls = drawable.javaClass.name
            val bounds = drawable.bounds
            val sb = StringBuilder()
            sb.append("[MaskInput] package=$identity ")
            sb.append("drawable=$cls ")
            sb.append("intrinsicW=${drawable.intrinsicWidth} intrinsicH=${drawable.intrinsicHeight} ")
            sb.append("bounds=[${bounds.left},${bounds.top},${bounds.right},${bounds.bottom}] ")

            if (drawable is AdaptiveIconDrawable) {
                val bg = drawable.background
                val fg = drawable.foreground
                sb.append("bg=${bg?.javaClass?.simpleName ?: "null"} ")
                sb.append("fg=${fg?.javaClass?.simpleName ?: "null"} ")
                if (bg != null) {
                    sb.append("bgW=${bg.intrinsicWidth} bgH=${bg.intrinsicHeight} ")
                }
                if (fg != null) {
                    sb.append("fgW=${fg.intrinsicWidth} fgH=${fg.intrinsicHeight} ")
                }

                // LayerAdaptiveIconDrawable specific diagnostics
                val lcls = "com.miui.home.common.drawable.LayerAdaptiveIconDrawable"
                if (cls == lcls) {
                    try {
                        val getBgLayer = drawable.javaClass.getMethod("getBackgroundLayer")
                        val bgLayer = getBgLayer.invoke(drawable)
                        if (bgLayer != null) {
                            val getBgDrawable = bgLayer.javaClass.getMethod("getDrawable")
                            val bgLayerDrawable = getBgDrawable.invoke(bgLayer) as? Drawable
                            sb.append("layerBg=${bgLayerDrawable?.javaClass?.simpleName ?: "null"} ")
                        }
                        val getFgLayers = drawable.javaClass.getMethod("getForegroundLayers")
                        val fgLayers = getFgLayers.invoke(drawable) as? List<*>
                        sb.append("fgLayerCount=${fgLayers?.size ?: 0} ")
                    } catch (_: Throwable) { }
                }
            }

            logd(TAG_MASK, sb.toString())
        } catch (_: Throwable) { }
    }

    private fun processIconReplacement(chain: Chain): Pair<Drawable, Bitmap>? {
        val d = chain.getArg(0) as? Drawable ?: return null

        // Fix (Phase 6.5): some launcher re-set flows pass back the
        // ColoredMonochromeDrawable we installed earlier. Re-generating a
        // mask from a finished drawable or its marked bitmap degrades it;
        // keep the existing replacement unchanged (same as the folder path).
        if (isMonoAnimationDrawable(d)) {
            logd(TAG, "[setIconDrawable] already mono → keep existing replacement")
            return null
        }

        val launcherIdentity = IdentityResolver.resolveLauncher(chain.thisObject)
        val identity = launcherIdentity?.component ?: IdentityResolver.resolve(chain.thisObject)
        val view = chain.thisObject as? android.view.View
        if (launcherIdentity != null && view != null) {
            ConfigManager.refreshIconPreferences()
            val request = LauncherIconRequest(
                identity, launcherIdentity.user, view.resources.displayMetrics.densityDpi,
                view.resources.configuration.hashCode(),
            )
            // A normal icon can bypass IconProvider too, and its display
            // drawable may already be OEM-themed. Capture the APK source for
            // every exact component/profile before trusting the raw cache.
            val raw = LauncherLargeIconSource.capture(view.context, request) { info, raw ->
                extractEarlyIconColor(info, raw, "RawAPKResource")
            } ?: return null // Do not use a themed display or another profile's raw cache.
            return LauncherIconRenderer.build(request, raw)?.let { themed ->
                Pair(themed.drawable, themed.mask)
            }
        }

        // Phase 3.16: Mask quality diagnostics — log drawable structure before conversion
        diagMaskInput(d, identity)

        // Phase 3.12-A: 在 mask 生成之前提取原始图标颜色 → IconColorCache
        extractOriginalIconColor(d, identity)

        // Phase 6.0: combined mask + color (IconColorCache hit → app-specific hue)
        // Phase 10: shared builder — recents (Hook 11) renders identically.
        val themed = ThemedIconBuilder.build(d, identity) ?: return null

        // Phase 3.16: log mask bitmap quality
        diagMaskRender(themed.mask, identity, themed.source)
        return Pair(themed.drawable, themed.mask)
    }

    // ═══════════════════════════════════════════════════════════════
    // Hook 11: recents task icons (Phase 10)
    //
    // HyperOS recents loads its per-task icons through
    // `com.android.systemui.shared.recents.model.IconLoader` (packaged inside
    // the launcher APK), which composes MIUI icons via IconCustomizer — the
    // reason the task switcher showed raw app icons that were merely clipped
    // round by the Phase 9 shape hijack.
    //
    // Three points are needed, because MIUI has *two* ways to obtain an icon:
    //  1. `IconLoader.getAndInvalidateIfModified()` / `getIcon()` return value —
    //     consumed by `Task.setIconForTask()` (icon / cti1Icon / cti2Icon).
    //  2. `TaskKeyLruCache.put()` — MIUI stores its *own* drawable inside those
    //     methods (via `mTempCachingList` → `updateTempToCache()`), and
    //     `RecentsTaskLoader.loadTaskData()` binds `task.icon` straight from the
    //     cache (`mIconCache.getAndInvalidateIfModified(task.key)`, L266).
    //     Without theming the write, that path kept showing the raw app icon.
    // The cache is shared with thumbnails / labels / content descriptions, so
    // only `Drawable` values are rewritten.
    //
    // Badge policy (Phase 10 decision C): the drawable is replaced
    // unconditionally, so work-profile / dual-app badges are dropped — the same
    // trade-off the desktop hook already makes.
    // ═══════════════════════════════════════════════════════════════

    private fun installRecentsIcon(cl: ClassLoader) {
        val loaderClass = cl.loadClass("com.android.systemui.shared.recents.model.IconLoader")
        val cacheClass = cl.loadClass("com.android.systemui.shared.recents.model.TaskKeyLruCache")
        val taskKeyClass = cl.loadClass("com.android.systemui.shared.recents.model.Task\$TaskKey")
        var installed = 0

        val invalidate = try {
            loaderClass.getDeclaredMethod(
                "getAndInvalidateIfModified",
                taskKeyClass,
                android.app.ActivityManager.TaskDescription::class.java,
                android.content.res.Resources::class.java,
                Boolean::class.javaPrimitiveType,
            )
        } catch (t: Throwable) {
            HookRegistry.discoveryFailed("RecentsInvalidate", t)
            null
        }
        if (invalidate != null) {
            hookRecentsIconMethod(invalidate, "getAndInvalidateIfModified")
            installed++
        }

        val getIcon = try {
            loaderClass.getDeclaredMethod(
                "getIcon",
                taskKeyClass,
                android.app.ActivityManager.TaskDescription::class.java,
            )
        } catch (t: Throwable) {
            HookRegistry.discoveryFailed("RecentsGetIcon", t)
            null
        }
        if (getIcon != null) {
            hookRecentsIconMethod(getIcon, "getIcon")
            installed++
        }

        val put = try {
            cacheClass.getDeclaredMethod("put", taskKeyClass, Any::class.java)
        } catch (t: Throwable) {
            HookRegistry.discoveryFailed("RecentsCachePut", t)
            null
        }
        if (put != null) {
            hookRecentsIconCachePut(put)
            installed++
        }

        if (installed == 0) {
            throw NoSuchMethodException("IconLoader exposes no icon entry point")
        }
        android.util.Log.i(TAG, "  ✓ RecentsIcon methods=$installed")
    }

    /**
     * Themes the drawable *before* MIUI caches it, so every reader of the
     * recents icon cache (including `RecentsTaskLoader.loadTaskData()`, which
     * bypasses the loader) gets MonoIcon's icon.
     */
    private fun hookRecentsIconCachePut(method: java.lang.reflect.Method) {
        deoptimize(method)

        HookRegistry.intercept(this, method) { chain: Chain ->
                if (!ConfigManager.isEnabled()) return@intercept chain.proceed()

                val key: Any = chain.getArg(0) ?: return@intercept chain.proceed()
                // Thumbnails / labels / descriptions share this cache.
                val icon = chain.getArg(1) as? Drawable ?: return@intercept chain.proceed()
                if (isMonoAnimationDrawable(icon)) return@intercept chain.proceed()

                val identity = RecentsIconCompat.identity(key)
                val themed = try {
                    ThemedIconBuilder.build(RecentsIconCompat.sourceDrawable(identity, icon), identity)
                } catch (t: Throwable) {
                    loge(TAG, "[Recents:cachePut] generate failed: ${t.message}", t)
                    null
                } ?: return@intercept chain.proceed()

                logd(
                    TAG,
                    "[Recents:cachePut] replaced=true identity=${identity ?: "NULL"} src=${themed.source}",
                )
                chain.proceed(arrayOf(key, themed.drawable))
            }
    }

    private fun hookRecentsIconMethod(method: java.lang.reflect.Method, label: String) {
        deoptimize(method)

        HookRegistry.intercept(this, method) { chain: Chain ->
                // Phase 4.1: master switch — disabled = untouched recents
                if (!ConfigManager.isEnabled()) return@intercept chain.proceed()

                val start = System.nanoTime()
                val original = try {
                    chain.proceed()
                } catch (t: Throwable) {
                    logw(TAG, "[Recents:$label] proceed threw: ${t.message}")
                    null
                }
                val icon = original as? Drawable ?: return@intercept original
                if (isMonoAnimationDrawable(icon)) return@intercept icon

                val identity = RecentsIconCompat.identity(chain.getArg(0))
                val themed = try {
                    ThemedIconBuilder.build(RecentsIconCompat.sourceDrawable(identity, icon), identity)
                } catch (t: Throwable) {
                    loge(TAG, "[Recents:$label] generate failed: ${t.message}", t)
                    null
                } ?: return@intercept icon

                logd(
                    TAG,
                    "[Recents:$label] replaced=true identity=${identity ?: "NULL"} " +
                        "src=${themed.source} " +
                        "cost=${(System.nanoTime() - start) / 1_000_000L}ms",
                )
                themed.drawable
            }
    }

    // ═══════════════════════════════════════════════════════════════
    // ═══════════════════════════════════════════════════════════════
    // Phase 3.14: 从 LayerAdaptiveIconDrawable 背景层提取原始色彩
    // ═══════════════════════════════════════════════════════════════

    /**
     * 当背景层为透明 ColorDrawable（monochrome 模式覆盖）时，
     * 从 LayerState 获取构造时保存的原始背景 drawable。
     * LayerState 在 LayerAdaptiveIconDrawable 构造时保存了原始 drawable 引用。
     */
    private fun extractFromLayerState(drawable: Drawable, identity: String): ExtractResult? {
        try {
            val cs = drawable.constantState ?: return null
            // LayerState 保存了 mBackground / mForeground / mBadge
            val bgField = cs.javaClass.getDeclaredField("mBackground")
            bgField.isAccessible = true
            val origBg = bgField.get(cs) as? Drawable ?: return null

            val w = origBg.intrinsicWidth.coerceAtLeast(1)
            val h = origBg.intrinsicHeight.coerceAtLeast(1)
            val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
            val canvas = Canvas(bmp)
            origBg.setBounds(0, 0, w, h)
            origBg.draw(canvas)
            val color = colorExtractor.extractDominantColor(bmp)
            bmp.recycle()

            logd(TAG_COLOR,
                "[LayerAdaptiveColor] package=$identity " +
                "layerStateBg=${origBg.javaClass.simpleName} " +
                "color=0x${color.toUInt().toString(16).uppercase().padStart(8, '0')} " +
                "source=LayerState renderWidth=$w renderHeight=$h")

            return ExtractResult(color, "LayerState", w, h)
        } catch (t: Throwable) {
            logw(TAG_COLOR, "[LayerAdaptiveColor] LayerState extraction failed: ${t.message}")
            return null
        }
    }

    /**
     * 从 [LayerAdaptiveIconDrawable] 的背景层提取图标代表色。
     *
     * HyperOS 将原始 AdaptiveIconDrawable 存入 LayerAdaptiveIconDrawable 的
     * mBackgroundLayer。渲染整个 LayerAdaptiveIconDrawable 会产生黑色（因为
     * monochrome foreground mask 覆盖在背景之上），所以必须直接访问背景层。
     *
     * @return ARGB color int，或 null 表示不是 LayerAdaptiveIconDrawable。
     */
    private fun extractLayerAdaptiveColor(drawable: Drawable, identity: String): Int? {
        // 通过类名字符串检测（避免 instanceof，因为类在 launcher 私有 classloader 中）
        val className = drawable.javaClass.name
        if (className != LAYER_ADAPTIVE_CLASS) return null

        try {
            // 反射获取 backgroundLayer（public API: getBackgroundLayer()）
            val getBgMethod = drawable.javaClass.getMethod("getBackgroundLayer")
            val bgLayer = getBgMethod.invoke(drawable) ?: return null

            // 反射获取原始 drawable（public API: Layer.getDrawable()）
            val getDrawableMethod = bgLayer.javaClass.getMethod("getDrawable")
            val bgDrawable = getDrawableMethod.invoke(bgLayer) as? Drawable ?: return null

            // 根据背景 drawable 类型提取颜色
            val result: ExtractResult = when {
                bgDrawable is AdaptiveIconDrawable -> {
                    // 原始彩色 AdaptiveIconDrawable — 完整渲染获取色彩
                    val w = bgDrawable.intrinsicWidth.coerceAtLeast(1)
                    val h = bgDrawable.intrinsicHeight.coerceAtLeast(1)
                    val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
                    val canvas = Canvas(bmp)
                    bgDrawable.setBounds(0, 0, w, h)
                    bgDrawable.draw(canvas)
                    val color = colorExtractor.extractDominantColor(bmp)
                    bmp.recycle()
                    ExtractResult(color, "Adaptive", w, h)
                }
                bgDrawable is ColorDrawable && (bgDrawable.color ushr 24) == 0 -> {
                    // ColorDrawable 背景透明 → monochrome 模式覆盖了颜色
                    // 尝试从 LayerState 获取原始背景（保存于构造时）
                    extractFromLayerState(drawable, identity)
                        ?: ExtractResult(bgDrawable.color, "ColorDrawable", 0, 0)
                }
                bgDrawable is ColorDrawable -> {
                    // ColorDrawable 有不透明颜色 → 系统主题色或 adaptive 背景色
                    ExtractResult(bgDrawable.color, "ColorDrawable", 0, 0)
                }
                else -> {
                    // 其他类型 — 尝试 Canvas 渲染
                    val w = bgDrawable.intrinsicWidth.coerceAtLeast(1)
                    val h = bgDrawable.intrinsicHeight.coerceAtLeast(1)
                    val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
                    val canvas = Canvas(bmp)
                    bgDrawable.setBounds(0, 0, w, h)
                    bgDrawable.draw(canvas)
                    val color = colorExtractor.extractDominantColor(bmp)
                    bmp.recycle()
                    ExtractResult(color, "Fallback", w, h)
                }
            }

            logd(TAG_COLOR,
                "[LayerAdaptiveColor] package=$identity " +
                "layerBg=${bgDrawable.javaClass.simpleName} " +
                "color=0x${result.color.toUInt().toString(16).uppercase().padStart(8, '0')} " +
                "source=${result.source}" +
                (if (result.renderWidth > 0) " renderWidth=${result.renderWidth} renderHeight=${result.renderHeight}" else ""))

            return result.color
        } catch (t: Throwable) {
            logw(TAG_COLOR, "[LayerAdaptiveColor] failed for $identity: ${t.message}")
            return null
        }
    }

    /** 颜色提取结果数据类。 */
    private data class ExtractResult(
        val color: Int,
        val source: String,
        val renderWidth: Int,
        val renderHeight: Int
    )

    /**
     * 从原始 [Drawable]（未经掩码管线处理）中提取代表色。
     * 优先尝试 LayerAdaptive 背景层，回退到通用渲染。
     *
     * @param drawable 原始图标 Drawable（色彩未被销毁）。
     * @param identity 组件标识（用于日志）。
     */
    private fun extractOriginalIconColor(drawable: Drawable, identity: String) {
        try {
            // Phase 3.15 优先: 检查早期提取缓存
            val cachedColor = IconColorCache.get(identity)
            if (cachedColor != null) {
                logd(TAG_COLOR,
                    "[ColorCacheHit] component=$identity " +
                    "color=0x${cachedColor.toUInt().toString(16).uppercase().padStart(8, '0')}")
                return
            }

            // Phase 3.14: 从 LayerAdaptiveIconDrawable 背景层提取
            val layerColor = extractLayerAdaptiveColor(drawable, identity)
            if (layerColor != null) return

            // 回退: 通用渲染 → PixelStyleColorExtractor
            val (colorBitmap, sourceLabel) = when {
                drawable is AdaptiveIconDrawable -> {
                    val w = drawable.intrinsicWidth.coerceAtLeast(1)
                    val h = drawable.intrinsicHeight.coerceAtLeast(1)
                    val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
                    val canvas = Canvas(bmp)
                    drawable.setBounds(0, 0, w, h)
                    drawable.draw(canvas)
                    Pair(bmp, "Adaptive")
                }
                drawable is BitmapDrawable -> {
                    Pair(drawable.bitmap, "Bitmap")
                }
                else -> {
                    val w = drawable.intrinsicWidth.coerceAtLeast(1)
                    val h = drawable.intrinsicHeight.coerceAtLeast(1)
                    val bmp = Bitmap.createBitmap(w, h, Bitmap.Config.ARGB_8888)
                    val canvas = Canvas(bmp)
                    drawable.setBounds(0, 0, w, h)
                    drawable.draw(canvas)
                    Pair(bmp, "Canvas")
                }
            }

            if (!colorBitmap.isRecycled) {
                val extractedColor = colorExtractor.extractDominantColor(colorBitmap)
                logd(TAG_COLOR,
                    "[ColorExtract] package=$identity " +
                    "drawable=${drawable.javaClass.simpleName} " +
                    "color=0x${extractedColor.toUInt().toString(16).uppercase().padStart(8, '0')} " +
                    "source=$sourceLabel " +
                    "width=${colorBitmap.width} " +
                    "height=${colorBitmap.height}")
                if (drawable !is BitmapDrawable) {
                    colorBitmap.recycle()
                }
            }
        } catch (t: Throwable) {
            logw(TAG_COLOR, "[ColorExtract] failed for $identity: ${t.message}")
        }
    }

    // ═══════════════════════════════════════════════════════════════
    // Utility
    // ═══════════════════════════════════════════════════════════════

    companion object {
        // Phase 3 source constants (synced with MaskStrategy / MonochromeCache)
        const val SOURCE_NATIVE = 1
        const val SOURCE_FOREGROUND = 2
        const val SOURCE_LUMINANCE = 3
        const val SOURCE_AOSP_ADAPTIVE = 4
        const val SOURCE_AOSP_LEGACY = 5
        const val SOURCE_AOSP_ADAPTIVE_SILHOUETTE = 6
        const val SOURCE_LAWNICONS = 7

        // Phase 3.14: HyperOS LayerAdaptiveIconDrawable 全限定类名
        const val LAYER_ADAPTIVE_CLASS = "com.miui.home.common.drawable.LayerAdaptiveIconDrawable"
    }
}

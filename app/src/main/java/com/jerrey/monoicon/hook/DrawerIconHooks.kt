package com.jerrey.monoicon.hook

import android.content.Context
import android.content.pm.LauncherApps
import android.graphics.drawable.Drawable
import android.os.Process
import android.view.View
import android.widget.ImageView
import com.jerrey.monoicon.config.ConfigManager
import com.jerrey.monoicon.identity.IdentityResolver
import com.jerrey.monoicon.logging.logd
import com.jerrey.monoicon.theme.render.LauncherIconRenderer
import com.jerrey.monoicon.theme.render.LauncherIconRequest
import com.jerrey.monoicon.theme.render.LauncherPaletteSnapshot
import io.github.libxposed.api.XposedInterface
import java.lang.reflect.Method
import java.util.concurrent.atomic.AtomicBoolean

/** Adapted from fitudao3788's MonoIcon PR #3 (prewarming) and PR #4 (search suggestions). */
internal object DrawerIconHooks {
    private const val TAG = "MonoIcon.Drawer"
    private val pending = AtomicBoolean(ConfigManager.launcherExperiments.prewarm)

    fun prewarmPending(): Boolean = pending.get()

    fun startPrewarm(viewContext: Context) {
        if (!pending.compareAndSet(true, false)) return
        runCatching {
            // The view has the correct cache key. Keep only the application context on the worker.
            val app = viewContext.applicationContext
            val density = viewContext.resources.displayMetrics.densityDpi
            val config = viewContext.resources.configuration.hashCode()
            // Never join wallpaper IO through a shared icon cache entry. The first
            // seed notification clears that cache before releasing this callback.
            LauncherPaletteSnapshot.prewarmStart?.afterReady { launchPrewarm(app, density, config) }
        }.onFailure { logd(TAG) { "Cannot schedule prewarm: ${it.message}" } }
    }

    private fun launchPrewarm(app: Context, density: Int, config: Int) {
        runCatching {
            Thread({
                runCatching {
                    Process.setThreadPriority(Process.THREAD_PRIORITY_BACKGROUND)
                    prewarm(app, density, config)
                }.onFailure { logd(TAG) { "Prewarm stopped: ${it.message}" } }
            }, "MonoIcon-Prewarm").apply { isDaemon = true }.start()
        }.onFailure { logd(TAG) { "Cannot start prewarm: ${it.message}" } }
    }

    private fun prewarm(context: Context, density: Int, config: Int) {
        val launcher = context.getSystemService(LauncherApps::class.java) ?: return
        for (user in launcher.profiles) {
            val apps = runCatching { launcher.getActivityList(null, user) }.getOrNull() ?: continue
            for (info in apps) {
                if (!ConfigManager.isEnabled()) return
                try {
                    ConfigManager.refreshIconPreferences()
                    val request = LauncherIconRequest(info.componentName.flattenToString(), user, density, config)
                    val raw = LauncherLargeIconSource.capture(
                        context, request, providerInfo = info, publishToComponentCache = false,
                    ) ?: continue
                    // Rendering changes bounds temporarily. Leave the shared capture untouched.
                    val isolated = raw.constantState?.newDrawable()?.mutate() ?: continue
                    isolated.bounds = raw.bounds
                    LauncherIconRenderer.capturedRecipe(request, isolated)
                } catch (e: Exception) {
                    logd(TAG) { "Skipping unavailable activity: ${e.message}" }
                }
            }
        }
    }

    /** ZeroMaskAdapter binds a plain ImageView both directly and after an asynchronous fetch. */
    fun installSuggestions(
        api: XposedInterface,
        cl: ClassLoader,
        build: (ImageView, IdentityResolver.LauncherIdentity) -> Drawable?,
    ) {
        val holder = cl.loadClass("com.miui.home.launcher.allapps.search.ZeroMaskAdapter\$RecommendAppsViewHolder")
        val appInfo = cl.loadClass("com.miui.home.launcher.AppInfo")
        val icon = holder.getDeclaredField("icon").apply { isAccessible = true }
        val root = runCatching { holder.getDeclaredField("root").apply { isAccessible = true } }.getOrNull()

        fun hookBind(method: Method, late: Boolean) {
            api.deoptimize(method)
            HookRegistry.intercept(api, method) { chain ->
                if (!ConfigManager.isEnabled()) return@intercept chain.proceed()
                val info = chain.getArg(0)
                if (late && root != null) {
                    // A recycled holder already has its new icon. The original late
                    // callback would overwrite it even if that app has no themed mask.
                    val tag = runCatching { (root.get(chain.thisObject) as? View)?.tag }.getOrNull()
                    if (isStaleSuggestion(appInfo, info, tag)) return@intercept null
                }
                val result = chain.proceed()
                runCatching {
                    val image = icon.get(chain.thisObject) as? ImageView ?: return@runCatching
                    val identity = IdentityResolver.resolveLauncherInfo(info) ?: return@runCatching
                    build(image, identity)?.let(image::setImageDrawable)
                }.onFailure { logd(TAG) { "Suggestion unchanged: ${it.message}" } }
                result
            }
        }
        hookBind(holder.getDeclaredMethod("onBindHolder", appInfo, Integer.TYPE), late = false)
        HookRegistry.install("DrawerSearchSuggestionsAsync", required = false) {
            val callback = holder.getDeclaredMethod("lambda\$onBindHolder\$0", appInfo, Drawable::class.java)
            require(callback.returnType == Void.TYPE && !java.lang.reflect.Modifier.isStatic(callback.modifiers))
            hookBind(callback, late = true)
        }
    }
}

internal fun isStaleSuggestion(appInfo: Class<*>, original: Any?, currentTag: Any?): Boolean =
    original !== currentTag && appInfo.isInstance(original) && appInfo.isInstance(currentTag)

package com.jerrey.monoicon.identity

import android.graphics.drawable.Drawable
import android.content.ComponentName
import android.os.UserHandle
import com.jerrey.monoicon.logging.loge
import java.util.concurrent.ConcurrentHashMap

/** Resolves launcher identities as package/class, package alone, or "unknown" when unavailable. */
object IdentityResolver {

    private const val TAG = "MonoIcon.Identity"

    /** HyperOS LayerAdaptiveIconDrawable full class name. */
    private const val LAYER_ADAPTIVE_CLASS = "com.miui.home.common.drawable.LayerAdaptiveIconDrawable"

    data class LauncherIdentity(val component: String, val user: UserHandle)

    //
    // ShortcutIcon.setIconDrawable runs for every icon on every bind. The
    // [methodOf] cache removes the reflective getMethod call, but each lookup
    // still builds a "Class#method" key and probes the map — three times per
    // bind, on the thread that animates the app drawer. Resolving the whole
    // accessor set once per target class leaves that path with a single read.

    /** Per-target-class accessor plan, resolved on the first successful bind. */
    private val launcherAccessorCache =
        ConcurrentHashMap<Class<*>, LauncherAccessors>()

    private class LauncherAccessors(
        val shortcutInfo: java.lang.reflect.Method,
        val componentName: java.lang.reflect.Method,
        val user: java.lang.reflect.Method,
    )

    /** HyperOS 3 ItemInfo exposes getUser(); never guess a profile on failure. */
    fun resolveLauncher(target: Any?): LauncherIdentity? {
        if (target == null) return null
        val targetClass = target.javaClass
        return try {
            val accessors = launcherAccessorCache[targetClass]
                ?: resolveLauncherAccessors(target, targetClass)
                ?: return null
            val info = accessors.shortcutInfo.invoke(target) ?: return null
            val component = accessors.componentName.invoke(info) as? ComponentName
                ?: return null
            val user = accessors.user.invoke(info) as? UserHandle ?: return null
            LauncherIdentity("${component.packageName}/${component.className}", user)
        } catch (_: Throwable) {
            null
        }
    }

    /** Drawer search binds AppInfo directly, with no ShortcutIcon view to query. */
    fun resolveLauncherInfo(info: Any?): LauncherIdentity? {
        if (info == null) return null
        return runCatching {
            val component = methodOf(info.javaClass, "getComponentName")?.invoke(info) as? ComponentName
                ?: return null
            val user = methodOf(info.javaClass, "getUser")?.invoke(info) as? UserHandle ?: return null
            LauncherIdentity(component.flattenToString(), user)
        }.getOrNull()
    }

    /**
     * Slow path: the ShortcutInfo class is only discoverable from a live
     * instance, so the plan is built on the first bind that reaches one.
     *
     * Failures are deliberately not recorded — a target that is not yet bound
     * may resolve on a later call, and repeating the lookup costs no more than
     * the pre-cache behavior did.
     */
    private fun resolveLauncherAccessors(target: Any, targetClass: Class<*>): LauncherAccessors? {
        val shortcutInfo = methodOf(targetClass, "getShortcutInfo") ?: return null
        val info = try {
            shortcutInfo.invoke(target)
        } catch (_: Throwable) {
            null
        } ?: return null
        val componentName = methodOf(info.javaClass, "getComponentName") ?: return null
        val user = methodOf(info.javaClass, "getUser") ?: return null
        return LauncherAccessors(shortcutInfo, componentName, user).also {
            launcherAccessorCache[targetClass] = it
        }
    }

    // Folder views can be recycled without consuming their bindings, so entries expire.
    private val views = FolderViewBindings(android.os.SystemClock::elapsedRealtime)

    fun bindView(viewHash: Int, identity: String) = views.bind(viewHash, identity)

    fun consumeView(viewHash: Int): String? = views.consume(viewHash)

    fun clearViews() = views.clear()

    /** Method handle cache keyed by `"ClassName#methodName"`. */
    private val methodCache = ConcurrentHashMap<String, java.lang.reflect.Method>()

    /**
     * ComponentName field cache keyed by ConstantState subclass.
     * HyperOS LayerState classes store the original ComponentName in a
     * declared field; the field differs per class, so it is cached per class.
     */
    private val componentFieldCache =
        ConcurrentHashMap<Class<*>, java.lang.reflect.Field>()

    /** ConstantState classes verified to have no ComponentName field. */
    private val noComponentFieldClasses =
        ConcurrentHashMap.newKeySet<Class<*>>()

    private fun methodOf(clazz: Class<*>, name: String): java.lang.reflect.Method? {
        val key = clazz.name + "#" + name
        val cached = methodCache[key]
        if (cached != null) return cached
        val method = try {
            clazz.getMethod(name)
        } catch (_: Throwable) {
            null
        } ?: return null
        methodCache[key] = method
        return method
    }

    /** Finds the declared ComponentName field of a ConstantState class. */
    private fun componentFieldOf(csClass: Class<*>): java.lang.reflect.Field? {
        if (noComponentFieldClasses.contains(csClass)) return null
        val cached = componentFieldCache[csClass]
        if (cached != null) return cached
        for (f in csClass.declaredFields) {
            if (f.type.name == "android.content.ComponentName") {
                componentFieldCache[csClass] = f
                return f
            }
        }
        noComponentFieldClasses.add(csClass)
        return null
    }

    /**
     * Extracts `"pkg/cls"` from a ConstantState holding a ComponentName.
     */
    private fun scanComponentField(cs: Any?): String? {
        if (cs == null) return null
        val field = componentFieldOf(cs.javaClass) ?: return null
        return try {
            field.isAccessible = true
            val cn = field.get(cs) as? android.content.ComponentName
            if (cn != null) "${cn.packageName}/${cn.className}" else null
        } catch (_: Throwable) {
            null
        }
    }

    /**
     * Resolves a hook target object (e.g. ShortcutIcon) to `"pkg/cls"`.
     *
     * Priority:
     * 1. getShortcutInfo() → getComponentName() → `"pkg/cls"`
     * 2. getShortcutInfo() → getClassName() → class name
     * 3. getShortcutInfo() → getPackageName() → `"pkg"`
     * 4. `"unknown"` — never null
     */
    fun resolve(target: Any?): String {
        if (target == null) return "unknown"
        return try {
            val shortcutInfo = methodOf(target.javaClass, "getShortcutInfo")
                ?.invoke(target) ?: return "unknown"

            // 1. getComponentName() → "$pkg/$cls"
            val component = methodOf(shortcutInfo.javaClass, "getComponentName")
                ?.invoke(shortcutInfo)
            if (component != null) {
                val cls = methodOf(component.javaClass, "getClassName")
                    ?.invoke(component) as? String ?: ""
                val pkg = methodOf(component.javaClass, "getPackageName")
                    ?.invoke(component) as? String ?: ""
                return "$pkg/$cls"
            }

            // 2. getClassName() (full class name)
            val className = methodOf(shortcutInfo.javaClass, "getClassName")
                ?.invoke(shortcutInfo) as? String
            if (!className.isNullOrBlank()) return className

            // 3. getPackageName()
            val pkg = methodOf(shortcutInfo.javaClass, "getPackageName")
                ?.invoke(shortcutInfo) as? String
            pkg ?: "unknown"
        } catch (t: Throwable) {
            loge(TAG, "[setIconDrawable] resolveIdentity failed: ${t.message}")
            "unknown"
        }
    }

    /**
     * Resolves identity from an IShortcutInfo argument.
     *
     * Priority:
     * 1. getPackageName() + getComponentName().getClassName() → `"pkg/cls"`
     * 2. getPackageName() only → `"pkg"`
     * 3. null if even the package name is unavailable
     */
    fun resolveShortcutInfo(info: Any?): String? {
        if (info == null) return null
        return try {
            val pkg = methodOf(info.javaClass, "getPackageName")
                ?.invoke(info) as? String ?: return null
            val component = try {
                methodOf(info.javaClass, "getComponentName")?.invoke(info)
            } catch (_: Throwable) {
                null
            }
            if (component != null) {
                val cls = methodOf(component.javaClass, "getClassName")
                    ?.invoke(component) as? String
                if (cls != null) return "$pkg/$cls"
            }
            pkg
        } catch (_: Throwable) {
            null
        }
    }

    /**
     * Resolves identity from a folder preview view.
     *
     * Priority:
     * 1. getMBuddyInfo() → getPackageName() + getIntent().getComponent().getClassName()
     * 2. getDrawable() → LayerAdaptiveIconDrawable constantState ComponentName
     *
     * Returns null when the caller needs the pending [consumeView] binding.
     */
    fun resolveView(view: Any?): String? {
        if (view == null) return null

        // Primary: getMBuddyInfo()
        try {
            val buddy = methodOf(view.javaClass, "getMBuddyInfo")?.invoke(view)
            if (buddy != null) {
                val pkg = methodOf(buddy.javaClass, "getPackageName")
                    ?.invoke(buddy) as? String
                if (pkg != null) {
                    // intent/component may be null → fall back to "pkg"
                    val intent = methodOf(buddy.javaClass, "getIntent")?.invoke(buddy)
                    val component = intent?.let { methodOf(it.javaClass, "getComponent")?.invoke(it) }
                    val cls = component?.let {
                        methodOf(it.javaClass, "getClassName")?.invoke(it) as? String
                    }
                    return if (cls != null) "$pkg/$cls" else pkg
                }
            }
        } catch (_: Throwable) { /* fall through to drawable identity */ }

        // Fallback: ComponentName in LayerAdaptiveIconDrawable constantState
        try {
            val d = methodOf(view.javaClass, "getDrawable")?.invoke(view) as? Drawable
                ?: return null
            val className = d.javaClass.name
            if (className != LAYER_ADAPTIVE_CLASS) return null
            return scanComponentField(d.constantState)
        } catch (_: Throwable) { }

        return null
    }

    /** Uses the drawable’s constant state when its view has no usable identity. */
    fun resolveDrawable(d: Drawable?): String? {
        if (d == null) return null
        return try {
            scanComponentField(d.constantState)
        } catch (_: Throwable) {
            null
        }
    }
}

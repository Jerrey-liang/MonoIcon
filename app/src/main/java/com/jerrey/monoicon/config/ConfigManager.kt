package com.jerrey.monoicon.config

import android.content.Context
import android.content.SharedPreferences
import android.os.SystemClock
import com.jerrey.monoicon.cache.CacheManager
import com.jerrey.monoicon.logging.LogcatLogger
import com.jerrey.monoicon.logging.logd
import com.jerrey.monoicon.logging.logi
import com.jerrey.monoicon.logging.logw
import com.jerrey.monoicon.theme.color.dynamic.CustomIconColors
import com.jerrey.monoicon.theme.color.dynamic.IconColorEngineId
import com.jerrey.monoicon.theme.mask.MiuiIconShapeCompat
import com.jerrey.monoicon.theme.render.IconShape
import com.jerrey.monoicon.theme.wallpaper.WallpaperColorMode
import com.jerrey.monoicon.theme.wallpaper.WallpaperSourceRepository
import io.github.libxposed.api.XposedInterface
import io.github.libxposed.service.XposedService
import io.github.libxposed.service.XposedServiceHelper
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.concurrent.CopyOnWriteArraySet
import java.util.concurrent.atomic.AtomicBoolean
import java.util.concurrent.atomic.AtomicInteger
import java.util.concurrent.atomic.AtomicLong
import java.util.concurrent.atomic.AtomicReferenceArray
import kotlin.math.roundToInt

/**
 * Shares runtime configuration between the settings UI and the hook processes.
 *
 * ## Process model
 * The settings UI runs in the module's own process; the hooks run inside the
 * HyperOS launcher process. Both sides access the same remote preferences
 * managed by the LSPosed framework:
 *
 * - **UI process**: [init] registers an [XposedServiceHelper] listener.
 *   When the framework delivers the binder (SEND_BINDER), [setEnabled]
 *   writes through `service.getRemotePreferences(...).edit()`.
 * - **Launcher process**: [initForHooks] reads via
 *   [XposedInterface.getRemotePreferences] — the framework provides a
 *   read-only view of the same store.
 *
 * ## Hot-path strategy
 * [isEnabled] is called on every hook invocation. The launcher side caches
 * the value in an [AtomicBoolean] and refreshes at most once per
 * [REFRESH_INTERVAL_MS]. A settings change takes effect within one refresh
 * interval — no launcher restart required.
 *
 * Ordinary preference failures retain the default; the startup safety latch
 * always takes precedence over the master switch.
 */
object ConfigManager {

    private const val TAG = "MonoIcon.Config"
    private const val PREFS_NAME = "monoicon_config"
    private const val KEY_ENABLED = "enabled"
    private const val KEY_SAFETY_BLOCKED = "safety_blocked"
    private const val KEY_THEME_ID = "theme_id"
    private const val KEY_VARIANT_ID = "variant_id"
    private const val KEY_LAWNICONS_ENABLED = "lawnicons_enabled"
    private const val KEY_LAWNICONS_DISABLED_PACKAGES = "lawnicons_disabled_packages"
    private const val KEY_DEFAULT_ICON_SOURCE_STYLE = "default_icon_source_style"
    internal const val KEY_DEFAULT_ICON_SOURCE_CHAIN = "default_icon_source_chain"
    internal const val KEY_MAINLAND_ICON_SOURCE_CHAIN = "mainland_icon_source_chain"
    internal const val KEY_GAME_ICON_SOURCE_CHAIN = "game_icon_source_chain"
    private const val KEY_APP_ICON_OVERRIDES = "app_icon_overrides"
    private const val KEY_PENDING_APP_PACKAGES = "pending_app_icon_packages"
    internal const val KEY_COLOR_ENGINE_ID = "color_engine_id"
    internal const val KEY_WALLPAPER_COLOR_MODE = "wallpaper_color_mode"
    internal const val KEY_CUSTOM_ICON_COLORS = "custom_icon_colors"
    private const val KEY_CIRCLE_ICONS = "circle_icons"
    private const val KEY_ICON_ROUNDNESS = "icon_roundness_percent"
    private const val KEY_ICON_SIZE = "icon_size_percent"
    private const val KEY_GENERATED_ICON_BORDER = "generated_icon_border_percent"
    private const val KEY_GENERATED_ARTWORK_ROUNDNESS = "generated_artwork_roundness_percent"
    private const val KEY_GENERATED_ARTWORK_FOLLOW_ICON_ROUNDNESS = "generated_artwork_follow_icon_roundness"
    internal const val KEY_ARTWORK_CUTOUT = "artwork_cutout"
    internal const val KEY_ARTWORK_CUTOUT_TARGET = "artwork_cutout_target"
    internal const val KEY_ARTWORK_CUTOUT_TRANSPARENCY = "artwork_cutout_transparency"
    private const val KEY_NOTIFICATION_ICONS = "notification_icons"
    private const val KEY_LANGUAGE = "ui_language"
    private const val KEY_VERBOSE_LOGGING = "verbose_logging"
    private const val KEY_PENDING_REMOTE = "pending_remote_keys"
    private val uiKeys = setOf(
        KEY_ENABLED, KEY_SAFETY_BLOCKED, KEY_THEME_ID, KEY_VARIANT_ID,
        KEY_CIRCLE_ICONS, KEY_NOTIFICATION_ICONS, KEY_LANGUAGE, KEY_VERBOSE_LOGGING,
        DrawerExperiments.PREWARM, DrawerExperiments.SUGGESTIONS,
        KEY_COLOR_ENGINE_ID, KEY_WALLPAPER_COLOR_MODE, KEY_CUSTOM_ICON_COLORS,
        KEY_ICON_ROUNDNESS, KEY_ICON_SIZE, KEY_GENERATED_ICON_BORDER,
        KEY_MAINLAND_ICON_SOURCE_CHAIN, KEY_GAME_ICON_SOURCE_CHAIN,
        KEY_GENERATED_ARTWORK_ROUNDNESS, KEY_GENERATED_ARTWORK_FOLLOW_ICON_ROUNDNESS,
        KEY_ARTWORK_CUTOUT, KEY_ARTWORK_CUTOUT_TARGET, KEY_ARTWORK_CUTOUT_TRANSPARENCY,
    )

    /** Language ids: system default / Simplified Chinese / English. */
    private const val LANGUAGE_SYSTEM = "system"

    /** Launcher-side refresh cadence (ms). */
    private const val REFRESH_INTERVAL_MS = 1_000L

    private val mutableServiceState = MutableStateFlow<XposedService?>(null)
    @Volatile private var uiWallpaperColorSettings = WallpaperColorSettings()
    private val mutableWallpaperColorMode = MutableStateFlow(WallpaperColorMode.DEFAULT)
    val wallpaperColorMode: StateFlow<WallpaperColorMode> = mutableWallpaperColorMode.asStateFlow()
    private val mutableCustomIconColors = MutableStateFlow(CustomIconColors())
    val customIconColors: StateFlow<CustomIconColors> = mutableCustomIconColors.asStateFlow()

    internal data class WallpaperColorSettings(
        val mode: WallpaperColorMode = WallpaperColorMode.DEFAULT,
        val engine: IconColorEngineId = IconColorEngineId.DEFAULT,
        val customColors: CustomIconColors = CustomIconColors(),
    )

    /** The current service, updated by framework bind/death events without polling. */
    val serviceState: StateFlow<XposedService?> = mutableServiceState.asStateFlow()

    private val remoteService: XposedService? get() = mutableServiceState.value
    @Volatile
    private var fallbackPrefs: SharedPreferences? = null
    @Volatile
    private var uiRemotePrefs: SharedPreferences? = null
    private val uiPrefsLock = Any()
    private val configListeners = CopyOnWriteArraySet<(String?) -> Unit>()

    /** App-process changes; null means the framework preference source changed. */
    fun addOnConfigChangedListener(listener: (String?) -> Unit) {
        configListeners.add(listener)
    }

    fun removeOnConfigChangedListener(listener: (String?) -> Unit) {
        configListeners.remove(listener)
    }

    private fun notifyConfigChanged(key: String?) {
        // These two options are applied on launcher restart, without regenerating any theme.
        if (key == DrawerExperiments.PREWARM || key == DrawerExperiments.SUGGESTIONS) return
        if (key == null || key == KEY_VERBOSE_LOGGING) {
            LogcatLogger.setDebugEnabled(readUiBoolean(KEY_VERBOSE_LOGGING, true))
            logi(TAG, "Detailed logging enabled=${LogcatLogger.isDebugEnabled}")
            if (key == KEY_VERBOSE_LOGGING) return // Logging must not trigger a new theme sync.
        }
        logd(TAG) { "Notify key=${key ?: "service"} listeners=${configListeners.size} bound=${remoteService != null}" }
        if (key == null || key == KEY_WALLPAPER_COLOR_MODE || key == KEY_COLOR_ENGINE_ID || key == KEY_CUSTOM_ICON_COLORS) {
            updateUiWallpaperColorSettings()
        }
        if (key != KEY_LANGUAGE) {
            runCatching { CacheManager.clearAll() }
        }
        configListeners.forEach { listener ->
            runCatching { listener(key) }
                .onFailure { logw(TAG, "config listener failed", it) }
        }
    }

    /** Guards the one-shot UI-side initialization (MainActivity may be recreated). */
    private val uiInitDone = AtomicBoolean(false)

    /** Number of framework listener registrations performed (test/diagnostic). */
    private val uiInitRegistrations = AtomicInteger(0)

    /**
     * Registers for the framework service binder and binds the module
     * SharedPreferences as fallback. Call from Application/MainActivity.
     *
     * Idempotent: the activity is recreated on configuration changes, and each
     * call would otherwise register another [XposedServiceHelper.OnServiceListener]
     * that the framework keeps forever.
     */
    fun init(context: Context) {
        if (!uiInitDone.compareAndSet(false, true)) return
        try {
            IconSourceGroups.initialize(context)
            fallbackPrefs = localPreferences(context).also {
                if (!runCatching { it.getBoolean(KEY_NOTIFICATION_ICONS, false) }.getOrDefault(false)) {
                    it.edit().putBoolean(KEY_NOTIFICATION_ICONS, true).apply()
                }
            }
            LogcatLogger.setDebugEnabled(readUiBoolean(KEY_VERBOSE_LOGGING, true))
            updateUiWallpaperColorSettings()
            XposedServiceHelper.registerListener(object : XposedServiceHelper.OnServiceListener {
                override fun onServiceBind(service: XposedService) {
                    synchronized(uiPrefsLock) {
                        uiRemotePrefs = try {
                            service.getRemotePreferences(PREFS_NAME).also(::reconcileUiPreferences)
                        } catch (t: Throwable) {
                            logw(TAG, "preference sync failed", t)
                            null
                        }
                        mutableServiceState.value = service
                    }
                    notifyConfigChanged(null)
                    logi(TAG, "XposedService bound")
                }

                override fun onServiceDied(service: XposedService) {
                    val changed = synchronized(uiPrefsLock) {
                        mutableServiceState.compareAndSet(service, null).also {
                            if (it) uiRemotePrefs = null
                        }
                    }
                    if (changed) {
                        notifyConfigChanged(null)
                        logi(TAG, "XposedService died")
                    }
                }
            })
            uiInitRegistrations.incrementAndGet()
        } catch (t: Throwable) {
            logw(TAG, "init failed", t)
        }
    }

    /** Test/diagnostic hook: how many times the framework listener was registered. */
    internal fun uiInitRegistrationCount(): Int = uiInitRegistrations.get()

    /**
     * The framework service bound in this (settings) process, or null when the
     * module is not activated in LSPosed. Used by the overview status card.
     */
    fun xposedService(): XposedService? = remoteService

    private fun uiRemotePreferences(): SharedPreferences? =
        uiRemotePrefs ?: remoteService?.getRemotePreferences(PREFS_NAME)

    private fun pendingRemoteKeys(): Set<String> =
        fallbackPrefs?.getStringSet(KEY_PENDING_REMOTE, emptySet()).orEmpty()

    private fun readUiBoolean(key: String, default: Boolean): Boolean = synchronized(uiPrefsLock) {
        val local = fallbackPrefs?.getBoolean(key, default) ?: default
        if (key in pendingRemoteKeys()) return@synchronized local
        try {
            uiRemotePreferences()?.getBoolean(key, local) ?: local
        } catch (_: Throwable) {
            local
        }
    }

    private fun readUiString(key: String, default: String): String = synchronized(uiPrefsLock) {
        val local = fallbackPrefs?.getString(key, default) ?: default
        if (key in pendingRemoteKeys()) return@synchronized local
        try {
            uiRemotePreferences()?.getString(key, local) ?: local
        } catch (_: Throwable) {
            local
        }
    }

    private fun readUiInt(key: String, default: Int): Int = synchronized(uiPrefsLock) {
        val local = runCatching { fallbackPrefs?.getInt(key, default) }.getOrNull() ?: default
        if (key in pendingRemoteKeys()) return@synchronized local
        runCatching { uiRemotePreferences()?.getInt(key, local) }.getOrNull() ?: local
    }

    private fun readUiStringSet(key: String): Set<String> = synchronized(uiPrefsLock) {
        val local = fallbackPrefs?.getStringSet(key, emptySet()).orEmpty().toSet()
        if (key in pendingRemoteKeys()) return@synchronized local
        try {
            uiRemotePreferences()?.getStringSet(key, local)?.toSet() ?: local
        } catch (_: Throwable) {
            local
        }
    }

    /** Mirror every setting locally, including writes made while LSPosed is bound. */
    private fun writeUiPreference(
        key: String, value: Any, editedPackage: String? = null, initializeCutout: Boolean = false,
        pairedSetting: Pair<String, String>? = null,
    ) {
        logd(TAG) {
            val summary = if (key == KEY_APP_ICON_OVERRIDES) "package=$editedPackage" else "value=$value"
            "Saving $key $summary remoteBound=${remoteService != null}"
        }
        synchronized(uiPrefsLock) {
            val local = fallbackPrefs
            // Save the effective target with the switch. Its implicit default must
            // never override a choice discovered when the service reconnects.
            val initialTarget = if (initializeCutout && readUiString(KEY_ARTWORK_CUTOUT_TARGET, "").isEmpty()) {
                storedCutoutTarget(null, getArtworkCutoutFromUi(), ::getAllAppIconOverridesFromUi).id
            } else null
            try {
                if (local != null) {
                    val pending = pendingRemoteKeys()
                    val editor = local.edit().putValue(key, value)
                    pairedSetting?.let { (name, other) -> editor.putString(name, other) }
                    val changed = if (pairedSetting == null) pending + key else pending + key + pairedSetting.first
                    editor.putStringSet(KEY_PENDING_REMOTE, changed)
                    if (initialTarget != null) editor.putString(KEY_ARTWORK_CUTOUT_TARGET, initialTarget)
                    // An old version may already have a pending replacement of the entire table.
                    if (editedPackage != null && (key !in pending || local.contains(KEY_PENDING_APP_PACKAGES))) {
                        val packages = local.getStringSet(KEY_PENDING_APP_PACKAGES, emptySet()).orEmpty()
                        editor.putStringSet(KEY_PENDING_APP_PACKAGES, packages + editedPackage)
                    }
                    editor.apply()
                }
            } catch (t: Throwable) {
                logw(TAG, "Local setting write failed for $key", t)
            }
            try {
                uiRemotePreferences()?.let { remote ->
                    val syncedValue = if (editedPackage != null && local != null && key in pendingRemoteKeys()) {
                        reconcileAppIconOverrides(local.all, remote.all, pendingRemoteKeys()) ?: value
                    } else value
                    val editor = remote.edit().putValue(key, syncedValue)
                    pairedSetting?.let { (name, other) -> editor.putString(name, other) }
                    if (initialTarget != null) editor.putString(KEY_ARTWORK_CUTOUT_TARGET, initialTarget)
                    editor.apply()
                    logd(TAG) { "Remote preference saved key=$key" }
                    local?.edit()?.apply {
                        if (editedPackage != null) {
                            putValue(key, syncedValue)
                            remove(KEY_PENDING_APP_PACKAGES)
                        }
                        val remaining = pendingRemoteKeys() - key
                        putStringSet(KEY_PENDING_REMOTE, if (pairedSetting == null) remaining else remaining - pairedSetting.first)
                    }?.apply()
                }
            } catch (t: Throwable) {
                // Keep the local pending marker so a later service bind can replay it.
                logw(TAG, "Remote setting write failed for $key, retry on bind", t)
            }
        }
        notifyConfigChanged(key)
    }

    /** Preserve offline edits; otherwise the established framework store wins on bind. */
    private fun reconcileUiPreferences(remote: SharedPreferences) {
        val local = fallbackPrefs ?: return
        val localValues = local.all
        val remoteValues = remote.all
        val pending = pendingRemoteKeys()
        logd(TAG) { "Synchronizing preferences pending=$pending localKeys=${localValues.size} remoteKeys=${remoteValues.size}" }
        val remoteEditor = remote.edit()
        val localEditor = local.edit()
        for (key in uiKeys) {
            // The notification switch was removed; migrate both stores even if
            // an older installation explicitly disabled it.
            if (key == KEY_NOTIFICATION_ICONS) {
                remoteEditor.putBoolean(key, true)
                localEditor.putBoolean(key, true)
                continue
            }
            val localValue = localValues[key]
            val remoteValue = remoteValues[key]
            // An offline switch edit may meet a switch-only installation on
            // first bind. Honor that installation unless an effect was chosen.
            if (key == KEY_ARTWORK_CUTOUT_TARGET && key !in pending && remoteValue == null &&
                localValue == ArtworkCutoutTarget.DEFAULT.id) {
                val target = storedCutoutTarget(null, remoteValues[KEY_ARTWORK_CUTOUT] == true) {
                    AppIconOverridesCodec.decode(remoteValues[KEY_APP_ICON_OVERRIDES] as? String ?: "")
                }
                remoteEditor.putString(key, target.id)
                localEditor.putString(key, target.id)
                continue
            }
            if ((key in pending || remoteValue == null) && localValue != null) {
                remoteEditor.putValue(key, localValue)
            } else if (remoteValue != null) {
                localEditor.putValue(key, remoteValue)
            }
        }
        val localSource = storedSourceSelection(localValues)
        val remoteSource = storedSourceSelection(remoteValues)
        val selection = if (KEY_DEFAULT_ICON_SOURCE_CHAIN in pending || KEY_DEFAULT_ICON_SOURCE_STYLE in pending)
            localSource ?: remoteSource else remoteSource ?: localSource
        val oldFlag = if (KEY_LAWNICONS_ENABLED in pending) localValues[KEY_LAWNICONS_ENABLED]
            else remoteValues[KEY_LAWNICONS_ENABLED] ?: localValues[KEY_LAWNICONS_ENABLED]
        val source = selection ?: (oldFlag as? Boolean)?.let(::legacyLawniconsChain)
        val overrides = reconcileAppIconOverrides(localValues, remoteValues, pending)
        for (editor in listOf(remoteEditor, localEditor)) {
            if (source != null) editor.putString(KEY_DEFAULT_ICON_SOURCE_CHAIN, source.encode())
            if (overrides != null) editor.putString(KEY_APP_ICON_OVERRIDES, overrides)
            editor.remove(KEY_DEFAULT_ICON_SOURCE_STYLE).remove(KEY_LAWNICONS_ENABLED).remove(KEY_LAWNICONS_DISABLED_PACKAGES)
        }
        // Do not discard pending edits if the remote write fails.
        remoteEditor.apply()
        localEditor.remove(KEY_PENDING_REMOTE).remove(KEY_PENDING_APP_PACKAGES).apply()
        logd(TAG) { "Synchronized preferences sourceChain=${source != null} overrides=${overrides != null}" }
    }

    /** Replay offline edits per package, retaining other applications discovered at service bind. */
    private fun reconcileAppIconOverrides(local: Map<String, *>, remote: Map<String, *>, pending: Set<String>): String? {
        val localTable = local[KEY_APP_ICON_OVERRIDES] as? String
        val remoteTable = remote[KEY_APP_ICON_OVERRIDES] as? String
        val localExcluded = local[KEY_LAWNICONS_DISABLED_PACKAGES] as? Set<*>
        val remoteExcluded = remote[KEY_LAWNICONS_DISABLED_PACKAGES] as? Set<*>
        if (localTable == null && remoteTable == null && localExcluded == null && remoteExcluded == null) return null
        val editedPackages = (local[KEY_PENDING_APP_PACKAGES] as? Set<*>).orEmpty().filterIsInstance<String>()
        val excluded = if (KEY_LAWNICONS_DISABLED_PACKAGES in pending) localExcluded else remoteExcluded ?: localExcluded
        val pendingWholeTable = KEY_APP_ICON_OVERRIDES in pending && editedPackages.isEmpty()
        val table = if (pendingWholeTable) localTable else remoteTable ?: localTable
        val excludedPackages = excluded.orEmpty().filterIsInstance<String>().toSet()
        val merged = AppIconOverridesCodec.decode(table.orEmpty(), excludedPackages).toMutableMap()
        // An older framework store may have only exclusions. Keep local geometry and explicit source chains.
        if (!pendingWholeTable && remoteTable == null && remoteExcluded != null && AppIconOverridesCodec.isComplete(table)) {
            for ((pkg, exclusion) in AppIconOverridesCodec.decode("", excludedPackages)) {
                val value = merged[pkg] ?: AppIconOverrides()
                if (value.sourceChain == null) merged[pkg] = value.copy(sourceChain = exclusion.sourceChain)
            }
        }
        if (editedPackages.isNotEmpty()) {
            val edits = AppIconOverridesCodec.decode(localTable.orEmpty())
            for (pkg in editedPackages) {
                val edit = edits[pkg]
                if (edit == null) merged.remove(pkg) else merged[pkg] = edit
            }
        }
        return AppIconOverridesCodec.encode(merged)
    }

    private fun SharedPreferences.Editor.putValue(key: String, value: Any): SharedPreferences.Editor =
        when (value) {
            is Boolean -> putBoolean(key, value)
            is Int -> putInt(key, value)
            is String -> putString(key, value)
            is Set<*> -> putStringSet(key, value.filterIsInstance<String>().toSet())
            else -> this
        }

    internal fun localPreferences(context: Context) =
        context.applicationContext.getSharedPreferences(PREFS_NAME, Context.MODE_PRIVATE)

    /**
     * Reads the UI language **directly from the module shared preferences**.
     *
     * Must work before [init] runs (it is called from
     * `MainActivity.attachBaseContext`, i.e. before `onCreate`), so it does not
     * use the framework service.
     */
    fun languageFromPrefs(context: Context): String = try {
        localPreferences(context).getString(KEY_LANGUAGE, LANGUAGE_SYSTEM) ?: LANGUAGE_SYSTEM
    } catch (_: Throwable) {
        LANGUAGE_SYSTEM
    }

    /** UI side: the selected language id (`system` / `zh` / `en`). */
    fun getLanguageFromUi(): String = readUiString(KEY_LANGUAGE, LANGUAGE_SYSTEM)

    /**
     * Persists the language both in the module shared preferences (read by
     * `attachBaseContext`) and, when available, in the framework remote
     * preferences so the hook processes see the same value.
     */
    fun setLanguage(languageId: String) = writeUiPreference(KEY_LANGUAGE, languageId)

    fun setVerboseLogging(enabled: Boolean) = writeUiPreference(KEY_VERBOSE_LOGGING, enabled)

    internal fun drawerExperimentsFromUi() = DrawerExperiments.load(true) { readUiBoolean(it, false) }

    internal fun setDrawerPrewarm(enabled: Boolean) = writeUiPreference(DrawerExperiments.PREWARM, enabled)

    internal fun setDrawerSuggestions(enabled: Boolean) = writeUiPreference(DrawerExperiments.SUGGESTIONS, enabled)

    @Volatile
    internal var launcherExperiments = DrawerExperiments()
        private set

    /** Reads the toggle (UI side; falls back to shared prefs). */
    fun isEnabledFromUi(): Boolean = !isSafetyBlockedFromUi() && readUiBoolean(KEY_ENABLED, true)

    fun isSafetyBlockedFromUi(): Boolean = readUiBoolean(KEY_SAFETY_BLOCKED, false)

    /** Only the safety bridge clears this after committing an explicit retry token. */
    internal fun setSafetyBlocked(blocked: Boolean) {
        writeUiPreference(KEY_SAFETY_BLOCKED, blocked)
        if (blocked) setEnabled(false)
    }

    /** Writes the toggle via the framework remote preferences. Falls back to module shared prefs. */
    fun setEnabled(enabled: Boolean) = writeUiPreference(KEY_ENABLED, enabled)

    @Volatile
    private var remotePrefsProvider: (() -> SharedPreferences?)? = null
    private val cachedEnabled = AtomicBoolean(true)
    private val hookSafetyBlocked = AtomicBoolean(false)

    internal fun disableForHooks() { hookSafetyBlocked.set(true) }
    private val lastRefreshMs = AtomicLong(0L)

    private val hookWallpaperColorSettingsLock = Any()
    @Volatile private var cachedWallpaperColorSettings = WallpaperColorSettings()
    private val lastWallpaperColorSettingsRefreshMs = AtomicLong(0L)
    internal data class IconSourceSettings(
        val defaultChain: IconSourceChain = IconSourceChain.DEFAULT,
        val overrides: Map<String, AppIconOverrides> = emptyMap(),
        val artworkCutout: Boolean = false,
        val artworkCutoutTarget: ArtworkCutoutTarget = ArtworkCutoutTarget.DEFAULT,
        val artworkCutoutTransparency: Int = DEFAULT_ARTWORK_CUTOUT_TRANSPARENCY,
        val mainlandChain: IconSourceChain = IconSourceChain.MAINLAND_DEFAULT,
        val gameChain: IconSourceChain = IconSourceChain.GAME_DEFAULT,
    )

    @Volatile private var cachedIconSourceSettings = IconSourceSettings()
    private val lastIconOverridesRefreshMs = AtomicLong(0L)

    // Default OFF: the shape feature changes the desktop look globally, so it
    // stays opt-in and the code is a no-op until the user enables it.
    private val cachedCircleIconsEnabled = AtomicBoolean(false)
    private val lastCircleRefreshMs = AtomicLong(0L)
    @Volatile
    private var lastCircleValue = false
    private val cachedIconRoundness = AtomicInteger(0)
    private val cachedIconSize = AtomicInteger(0)
    private val cachedGeneratedIconBorder = AtomicInteger(100)
    private val lastGeneratedIconBorderRefreshMs = AtomicLong(0L)
    private val cachedGeneratedArtworkRoundness = AtomicInteger(0)
    private val cachedGeneratedArtworkFollowIconRoundness = AtomicBoolean(false)
    private val lastGeneratedArtworkAppearanceRefreshMs = AtomicLong(0L)

    /**
     * Binds the framework's read-only remote preferences (call from
     * PackageLoadedParam handling, before installing hooks).
     */
    fun initForHooks(api: XposedInterface, hyperOs3Launcher: Boolean = false) {
        try {
            remotePrefsProvider = { getRemotePrefs(api) }
            val startupPreferences = getRemotePrefs(api)
            launcherExperiments = DrawerExperiments.load(hyperOs3Launcher) { key ->
                startupPreferences?.getBoolean(key, false) == true
            }
            cachedEnabled.set(readRemote(startupPreferences))
            val now = SystemClock.elapsedRealtime()
            lastRefreshMs.set(now)
            readRemoteIconSourceSettings()?.let { cachedIconSourceSettings = it }
            lastIconOverridesRefreshMs.set(now)
            synchronized(hookWallpaperColorSettingsLock) {
                updateHookWallpaperColorSettings()
                lastWallpaperColorSettingsRefreshMs.set(now)
            }
            val appearance = readRemoteIconAppearance()
            cachedIconRoundness.set(appearance.first)
            cachedIconSize.set(appearance.second)
            cachedGeneratedIconBorder.set(readRemoteGeneratedIconBorder())
            lastGeneratedIconBorderRefreshMs.set(now)
            val artworkAppearance = readRemoteGeneratedArtworkAppearance()
            cachedGeneratedArtworkRoundness.set(artworkAppearance.first)
            cachedGeneratedArtworkFollowIconRoundness.set(artworkAppearance.second)
            lastGeneratedArtworkAppearanceRefreshMs.set(now)
            cachedCircleIconsEnabled.set(appearance.first == 100)
            lastCircleValue = cachedCircleIconsEnabled.get()
            lastCircleRefreshMs.set(now)
            logi(
                TAG,
                "hook-side init, enabled=${cachedEnabled.get()} sources=${cachedIconSourceSettings.defaultChain} " +
                    "circle=${cachedCircleIconsEnabled.get()} notif=true",
            )
        } catch (t: Throwable) {
            logw(TAG, "initForHooks failed", t)
        }
    }

    /**
     * Hot-path check: cached flag, refreshed from the framework at most
     * once per [REFRESH_INTERVAL_MS]. Pure memory read on the fast path.
     */
    fun isEnabled(): Boolean {
        if (hookSafetyBlocked.get()) return false
        if (remotePrefsProvider == null) return isEnabledFromUi()
        if (claimRefresh(lastRefreshMs)) {
            cachedEnabled.set(readRemote())
        }
        return cachedEnabled.get()
    }

    /** Only one hook thread refreshes a given flag in each existing time window. */
    private fun claimRefresh(lastRefresh: AtomicLong): Boolean {
        val now = SystemClock.elapsedRealtime()
        val previous = lastRefresh.get()
        return now - previous >= REFRESH_INTERVAL_MS && lastRefresh.compareAndSet(previous, now)
    }

    private fun getRemotePrefs(api: XposedInterface): SharedPreferences? = try {
        api.getRemotePreferences(PREFS_NAME)
    } catch (t: Throwable) {
        null
    }

    private fun readRemote(startupPreferences: SharedPreferences? = null): Boolean = try {
        (startupPreferences ?: remotePrefsProvider?.invoke())?.let {
            LogcatLogger.setDebugEnabled(it.getBoolean(KEY_VERBOSE_LOGGING, true))
            !it.getBoolean(KEY_SAFETY_BLOCKED, false) && it.getBoolean(KEY_ENABLED, true)
        } ?: cachedEnabled.get()
    } catch (t: Throwable) {
        logw(TAG, "Hook setting read failed, retaining enabled=${cachedEnabled.get()}", t)
        cachedEnabled.get()
    }

    /** Launcher side: reads the persisted theme ID (defaults to pixel_default). */
    fun getThemeId(): String = try {
        val provider = remotePrefsProvider
        if (provider == null) getThemeIdFromUi()
        else provider()?.getString(KEY_THEME_ID, "pixel_default") ?: "pixel_default"
    } catch (t: Throwable) {
        "pixel_default"
    }

    /** UI side: reads the theme ID from remote preferences (falls back to shared prefs). */
    fun getThemeIdFromUi(): String = readUiString(KEY_THEME_ID, "pixel_default")

    /** Writes the theme ID via the framework remote preferences. */
    fun setThemeId(themeId: String) = writeUiPreference(KEY_THEME_ID, themeId)

    /** Launcher side: reads the selected Google 2025 Variant. */
    fun getVariantId(): String = try {
        val provider = remotePrefsProvider
        if (provider == null) getVariantIdFromUi()
        else provider()?.getString(KEY_VARIANT_ID, "tonal_spot") ?: "tonal_spot"
    } catch (_: Throwable) {
        "tonal_spot"
    }

    /** UI side: reads the selected Variant from remote preferences. */
    fun getVariantIdFromUi(): String = readUiString(KEY_VARIANT_ID, "tonal_spot")

    /** Persists the selected Google 2025 Variant. */
    fun setVariantId(variantId: String) {
        val normalized = variantId.trim().lowercase().ifBlank { "tonal_spot" }
        writeUiPreference(KEY_VARIANT_ID, normalized)
    }

    /** Selected color implementation; unknown/legacy values use the current default. */
    fun getColorEngineIdFromUi(): String = uiWallpaperColorSettings.engine.id

    fun setColorEngineId(id: String) = writeUiPreference(KEY_COLOR_ENGINE_ID, parseColorEngine(id).id)

    fun getColorEngineId(): String = getWallpaperColorSettings().engine.id

    private fun parseColorEngine(id: String?): IconColorEngineId =
        IconColorEngineId.fromId(id?.trim()?.lowercase())

    fun setWallpaperColorMode(mode: WallpaperColorMode) = writeUiPreference(KEY_WALLPAPER_COLOR_MODE, mode.id)

    /** Saving from the picker selects its source in the same edit, including offline edits. */
    fun setCustomIconColors(colors: CustomIconColors) = writeUiPreference(
        KEY_CUSTOM_ICON_COLORS, colors.encode(), pairedSetting = KEY_WALLPAPER_COLOR_MODE to WallpaperColorMode.CUSTOM.id,
    )

    fun getWallpaperColorMode(): WallpaperColorMode = getWallpaperColorSettings().mode

    internal fun getWallpaperColorSettings(): WallpaperColorSettings {
        if (remotePrefsProvider == null) return uiWallpaperColorSettings
        if (claimRefresh(lastWallpaperColorSettingsRefreshMs)) {
            val changed = synchronized(hookWallpaperColorSettingsLock) { updateHookWallpaperColorSettings() }
            if (changed) runCatching { CacheManager.clearAll() }
        }
        return cachedWallpaperColorSettings
    }

    private fun updateUiWallpaperColorSettings() = synchronized(uiPrefsLock) {
        val prior = uiWallpaperColorSettings
        val settings = readWallpaperColorSettings(prior, ::readUiString)
        WallpaperSourceRepository.setColorOptions(settings.mode, settings.engine)
        uiWallpaperColorSettings = settings
        mutableCustomIconColors.value = settings.customColors
        mutableWallpaperColorMode.value = settings.mode
    }

    private fun updateHookWallpaperColorSettings(): Boolean {
        val before = cachedWallpaperColorSettings
        val prefs = runCatching { remotePrefsProvider?.invoke() }.getOrNull() ?: return false
        val settings = readWallpaperColorSettings(before, prefs::getString)
        if (settings == before) return false
        WallpaperSourceRepository.setColorOptions(settings.mode, settings.engine)
        cachedWallpaperColorSettings = settings
        return true
    }

    private fun readWallpaperColorSettings(
        previous: WallpaperColorSettings,
        read: (String, String) -> String?,
    ): WallpaperColorSettings = WallpaperColorSettings(
        mode = runCatching { WallpaperColorMode.fromId(read(KEY_WALLPAPER_COLOR_MODE, WallpaperColorMode.DEFAULT.id)) }
            .getOrDefault(previous.mode),
        engine = runCatching { parseColorEngine(read(KEY_COLOR_ENGINE_ID, IconColorEngineId.DEFAULT.id)) }
            .getOrDefault(previous.engine),
        customColors = runCatching { CustomIconColors.decode(read(KEY_CUSTOM_ICON_COLORS, "")) }
            .getOrDefault(previous.customColors),
    )

    /** Call before a finished-icon cache lookup so changes cannot hide behind old recipes. */
    fun refreshIconPreferences() {
        refreshIconOverrides()
        getWallpaperColorSettings()
        getIconRoundnessPercent()
        refreshGeneratedIconBorder()
        refreshGeneratedArtworkAppearance()
    }

    /** Remote preference listeners bypass the polling TTL for an immediate redraw. */
    fun invalidateHookIconPreferences() {
        val expired = SystemClock.elapsedRealtime() - REFRESH_INTERVAL_MS
        lastWallpaperColorSettingsRefreshMs.set(expired)
        lastCircleRefreshMs.set(expired)
        lastGeneratedIconBorderRefreshMs.set(expired)
        lastGeneratedArtworkAppearanceRefreshMs.set(expired)
        lastIconOverridesRefreshMs.set(expired)
        refreshIconPreferences()
    }

    private fun normalizedPackage(identity: String): String? = identity.trim().substringBefore('/')
        .takeIf { it.isNotEmpty() && it != "unknown" }

    private fun storedSourceSelection(values: Map<String, *>): IconSourceChain? =
        IconSourceChain.decode(values[KEY_DEFAULT_ICON_SOURCE_CHAIN] as? String)
            ?: legacyIconSourceChain(values[KEY_DEFAULT_ICON_SOURCE_STYLE] as? String)

    private fun legacyLawniconsChain(enabled: Boolean): IconSourceChain =
        requireNotNull(legacyIconSourceChain(if (enabled) "lawnicons" else "native_generated"))

    fun getDefaultIconSourceChainFromUi(): IconSourceChain = synchronized(uiPrefsLock) {
        IconSourceChain.decode(readUiString(KEY_DEFAULT_ICON_SOURCE_CHAIN, ""))?.let { return@synchronized it }
        legacyIconSourceChain(readUiString(KEY_DEFAULT_ICON_SOURCE_STYLE, ""))?.let { return@synchronized it }
        // Earlier releases defaulted the Lawnicons switch to true. Migrate only an explicit choice.
        val hasLocalFlag = fallbackPrefs?.contains(KEY_LAWNICONS_ENABLED) == true
        val hasRemoteFlag = KEY_LAWNICONS_ENABLED !in pendingRemoteKeys() &&
            runCatching { uiRemotePreferences()?.contains(KEY_LAWNICONS_ENABLED) == true }.getOrDefault(false)
        if (hasLocalFlag || hasRemoteFlag) legacyLawniconsChain(readUiBoolean(KEY_LAWNICONS_ENABLED, true))
        else IconSourceChain.DEFAULT
    }

    fun setDefaultIconSourceChain(chain: IconSourceChain) =
        writeUiPreference(KEY_DEFAULT_ICON_SOURCE_CHAIN, chain.encode())

    fun getMainlandIconSourceChainFromUi(): IconSourceChain =
        IconSourceChain.decode(readUiString(KEY_MAINLAND_ICON_SOURCE_CHAIN, "")) ?: IconSourceChain.MAINLAND_DEFAULT

    fun setMainlandIconSourceChain(chain: IconSourceChain) =
        writeUiPreference(KEY_MAINLAND_ICON_SOURCE_CHAIN, chain.encode())

    fun getGameIconSourceChainFromUi(): IconSourceChain =
        IconSourceChain.decode(readUiString(KEY_GAME_ICON_SOURCE_CHAIN, "")) ?: IconSourceChain.GAME_DEFAULT

    fun setGameIconSourceChain(chain: IconSourceChain) =
        writeUiPreference(KEY_GAME_ICON_SOURCE_CHAIN, chain.encode())

    fun getIconSourceGroupFromUi(identity: String?): IconSourceGroup =
        IconSourceGroups.resolve(identity?.let(::normalizedPackage))

    fun getAllAppIconOverridesFromUi(): Map<String, AppIconOverrides> = synchronized(uiPrefsLock) {
        val encoded = readUiString(KEY_APP_ICON_OVERRIDES, "")
        val excluded = if (AppIconOverridesCodec.isComplete(encoded)) emptySet()
            else readUiStringSet(KEY_LAWNICONS_DISABLED_PACKAGES)
        AppIconOverridesCodec.decode(encoded, excluded)
    }

    fun getAppIconOverridesFromUi(packageName: String): AppIconOverrides =
        getAllAppIconOverridesFromUi()[normalizedPackage(packageName)] ?: AppIconOverrides()

    fun setAppIconOverrides(packageName: String, overrides: AppIconOverrides) {
        val pkg = normalizedPackage(packageName) ?: return
        synchronized(uiPrefsLock) {
            val saved = getAllAppIconOverridesFromUi().toMutableMap()
            val normalized = overrides.normalized()
            if (normalized.hasOverrides) saved[pkg] = normalized else saved.remove(pkg)
            writeUiPreference(KEY_APP_ICON_OVERRIDES, AppIconOverridesCodec.encode(saved), editedPackage = pkg,
                initializeCutout = normalized.artworkCutout == true && normalized.artworkCutoutTarget == null)
        }
    }

    fun getArtworkCutoutFromUi(): Boolean = readUiBoolean(KEY_ARTWORK_CUTOUT, false)

    fun setArtworkCutout(enabled: Boolean) =
        writeUiPreference(KEY_ARTWORK_CUTOUT, enabled, initializeCutout = true)

    // An enabled switch in the old format always revealed the wallpaper.
    private inline fun storedCutoutTarget(
        id: String?,
        enabled: Boolean,
        overrides: () -> Map<String, AppIconOverrides>,
    ): ArtworkCutoutTarget {
        if (!id.isNullOrEmpty()) return ArtworkCutoutTarget.fromId(id) ?: ArtworkCutoutTarget.WALLPAPER
        val legacy = enabled || overrides().values.any { it.artworkCutout == true && it.artworkCutoutTarget == null }
        return if (legacy) ArtworkCutoutTarget.WALLPAPER else ArtworkCutoutTarget.DEFAULT
    }

    fun getArtworkCutoutTargetFromUi(): ArtworkCutoutTarget =
        storedCutoutTarget(readUiString(KEY_ARTWORK_CUTOUT_TARGET, ""), getArtworkCutoutFromUi(), ::getAllAppIconOverridesFromUi)

    fun setArtworkCutoutTarget(target: ArtworkCutoutTarget) = writeUiPreference(KEY_ARTWORK_CUTOUT_TARGET, target.id)

    fun getArtworkCutoutTransparencyFromUi(): Int =
        readUiInt(KEY_ARTWORK_CUTOUT_TRANSPARENCY, DEFAULT_ARTWORK_CUTOUT_TRANSPARENCY).coerceIn(0, 100)

    fun setArtworkCutoutTransparency(transparency: Int) =
        writeUiPreference(KEY_ARTWORK_CUTOUT_TRANSPARENCY, transparency.coerceIn(0, 100))

    /** The group defaults are also the starting point when a user turns off inheritance. */
    fun getInheritedIconStyleFromUi(identity: String?): EffectiveIconStyle =
        inheritedIconStyle(getIconSourceGroupFromUi(identity))

    internal fun inheritedIconStyle(group: IconSourceGroup): EffectiveIconStyle {
        val chain = when (group) {
            IconSourceGroup.GAME -> getGameIconSourceChainFromUi()
            IconSourceGroup.MAINLAND -> getMainlandIconSourceChainFromUi()
            IconSourceGroup.OTHER -> getDefaultIconSourceChainFromUi()
        }
        return EffectiveIconStyle(chain, getIconRoundnessPercentFromUi(),
            getIconSizePercentFromUi(), (getGeneratedIconBorderRatioFromUi() * 100).roundToInt(),
            getGeneratedArtworkRoundnessPercentFromUi(), getGeneratedArtworkFollowIconRoundnessFromUi(),
            artworkCutout = getArtworkCutoutFromUi(), artworkCutoutTarget = getArtworkCutoutTargetFromUi(),
            artworkCutoutTransparency = getArtworkCutoutTransparencyFromUi())
    }

    fun getEffectiveIconStyleFromUi(identity: String?, allowPackageLookup: Boolean = true): EffectiveIconStyle {
        val defaults = inheritedIconStyle(IconSourceGroups.resolve(identity?.let(::normalizedPackage), allowPackageLookup))
        return identity?.let(::getAppIconOverridesFromUi)?.resolve(defaults) ?: defaults
    }

    // Immutable value reused by the common no-override draw path. Compare every
    // input after polling so a remote listener or TTL refresh takes effect immediately.
    private val lastDefaults = AtomicReferenceArray<EffectiveIconStyle?>(IconSourceGroup.entries.size)

    fun getEffectiveIconStyle(identity: String?, allowPackageLookup: Boolean = true): EffectiveIconStyle {
        if (remotePrefsProvider == null) return getEffectiveIconStyleFromUi(identity, allowPackageLookup)
        refreshIconOverrides()
        refreshIconAppearance()
        refreshGeneratedIconBorder()
        refreshGeneratedArtworkAppearance()
        val settings = cachedIconSourceSettings
        val pkg = identity?.let(::normalizedPackage)
        val group = IconSourceGroups.resolve(pkg, allowLookup = allowPackageLookup)
        val chain = when (group) {
            IconSourceGroup.GAME -> settings.gameChain
            IconSourceGroup.MAINLAND -> settings.mainlandChain
            IconSourceGroup.OTHER -> settings.defaultChain
        }
        val roundness = cachedIconRoundness.get()
        val size = cachedIconSize.get()
        val border = cachedGeneratedIconBorder.get()
        val radius = cachedGeneratedArtworkRoundness.get()
        val follow = cachedGeneratedArtworkFollowIconRoundness.get()
        val previous = lastDefaults.get(group.ordinal)
        val defaults = previous?.takeIf {
            it.sourceChain === chain && it.roundnessPercent == roundness &&
                it.sizePercent == size && it.borderPercent == border &&
                it.generatedArtworkRoundnessPercent == radius && it.generatedArtworkFollowIconRoundness == follow &&
                it.artworkCutout == settings.artworkCutout && it.artworkCutoutTarget == settings.artworkCutoutTarget &&
                it.artworkCutoutTransparency == settings.artworkCutoutTransparency
        } ?: EffectiveIconStyle(chain, roundness, size, border, radius, follow,
            artworkCutout = settings.artworkCutout, artworkCutoutTarget = settings.artworkCutoutTarget,
            artworkCutoutTransparency = settings.artworkCutoutTransparency).also {
            lastDefaults.set(group.ordinal, it)
        }
        if (pkg == null || settings.overrides.isEmpty()) return defaults
        return settings.overrides[pkg]?.resolve(defaults) ?: defaults
    }

    private fun readRemoteIconSourceSettings(): IconSourceSettings? = try {
        remotePrefsProvider?.invoke()?.all?.let { values ->
            val excluded = (values[KEY_LAWNICONS_DISABLED_PACKAGES] as? Set<*>).orEmpty().filterIsInstance<String>().toSet()
            val chain = storedSourceSelection(values) ?: (values[KEY_LAWNICONS_ENABLED] as? Boolean)?.let(::legacyLawniconsChain)
            val overrides = AppIconOverridesCodec.decode(values[KEY_APP_ICON_OVERRIDES] as? String ?: "", excluded)
            val cutout = values[KEY_ARTWORK_CUTOUT] as? Boolean ?: false
            IconSourceSettings(chain ?: IconSourceChain.DEFAULT, overrides,
                artworkCutout = cutout,
                artworkCutoutTarget = storedCutoutTarget(values[KEY_ARTWORK_CUTOUT_TARGET] as? String, cutout) { overrides },
                artworkCutoutTransparency = (values[KEY_ARTWORK_CUTOUT_TRANSPARENCY] as? Int)?.coerceIn(0, 100)
                    ?: DEFAULT_ARTWORK_CUTOUT_TRANSPARENCY,
                mainlandChain = IconSourceChain.decode(values[KEY_MAINLAND_ICON_SOURCE_CHAIN] as? String)
                    ?: IconSourceChain.MAINLAND_DEFAULT,
                gameChain = IconSourceChain.decode(values[KEY_GAME_ICON_SOURCE_CHAIN] as? String)
                    ?: IconSourceChain.GAME_DEFAULT)
        }
    } catch (_: Throwable) { null }

    private fun refreshIconOverrides() {
        if (remotePrefsProvider == null || !claimRefresh(lastIconOverridesRefreshMs)) return
        val settings = readRemoteIconSourceSettings() ?: return
        if (settings != cachedIconSourceSettings) {
            cachedIconSourceSettings = settings
            runCatching { CacheManager.clearAll() }
            runCatching { MiuiIconShapeCompat.invalidateMiuiCaches() }
        }
    }

    /**
     * Launcher side: whether icons are rendered with the circular silhouette
     * (MIUI `IconCustomizer` config hijack + MonoIcon drawable clip), without
     * installing an MTZ theme.
     *
     * Refresh cadence matches [isEnabled]. On a flip, MIUI's own icon caches
     * are cleared (which also resets the parsed `IconConfig`, so the next
     * composition picks up the new mask) together with MonoIcon's caches.
     * Icons already rendered keep their old shape until the launcher rebinds
     * them — the settings UI therefore shows the restart hint.
     */
    private fun refreshIconAppearance() {
        if (remotePrefsProvider == null) return
        if (claimRefresh(lastCircleRefreshMs)) {
            val (roundness, size) = readRemoteIconAppearance()
            val changed = roundness != cachedIconRoundness.get() || size != cachedIconSize.get()
            cachedIconRoundness.set(roundness)
            cachedIconSize.set(size)
            cachedCircleIconsEnabled.set(roundness == 100)
            lastCircleValue = roundness == 100
            if (changed) {
                try {
                    CacheManager.clearAll()
                    MiuiIconShapeCompat.invalidateMiuiCaches()
                    logi(TAG, "icon roundness=$roundness size=$size → icon caches cleared")
                } catch (t: Throwable) {
                    logw(TAG, "cache clear after geometry change failed", t)
                }
            }
        }
    }

    fun getIconRoundnessPercent(): Int {
        if (remotePrefsProvider == null) return getIconRoundnessPercentFromUi()
        refreshIconAppearance()
        return cachedIconRoundness.get()
    }

    fun getIconSizePercent(): Int {
        if (remotePrefsProvider == null) return getIconSizePercentFromUi()
        refreshIconAppearance()
        return cachedIconSize.get()
    }

    /** Missing percent preserves the previous circle switch; no destructive migration. */
    fun getIconRoundnessPercentFromUi(): Int = readUiInt(KEY_ICON_ROUNDNESS,
        if (readUiBoolean(KEY_CIRCLE_ICONS, false)) 100 else 0).coerceIn(0, 100)

    fun getIconSizePercentFromUi(): Int = readUiInt(KEY_ICON_SIZE, 0).coerceIn(0, 100)

    fun setIconRoundnessPercent(value: Int) = writeUiPreference(KEY_ICON_ROUNDNESS, value.coerceIn(0, 100))

    fun setIconSizePercent(value: Int) = writeUiPreference(KEY_ICON_SIZE, value.coerceIn(0, 100))

    /** Only automatically generated masks use this; authored/native masks retain their geometry. */
    val generatedIconBorderRatio: Float
        get() {
            if (remotePrefsProvider == null) return getGeneratedIconBorderRatioFromUi()
            refreshGeneratedIconBorder()
            return cachedGeneratedIconBorder.get() / 100f
        }

    fun getGeneratedIconBorderRatioFromUi(): Float =
        readUiInt(KEY_GENERATED_ICON_BORDER, 100).coerceIn(0, 100) / 100f

    fun setGeneratedIconBorderRatio(value: Float) {
        val ratio = if (value.isFinite()) value.coerceIn(0f, 1f) else 1f
        writeUiPreference(KEY_GENERATED_ICON_BORDER, (ratio * 100).roundToInt())
    }

    private fun refreshGeneratedIconBorder() {
        if (remotePrefsProvider == null || !claimRefresh(lastGeneratedIconBorderRefreshMs)) return
        val value = readRemoteGeneratedIconBorder()
        if (cachedGeneratedIconBorder.getAndSet(value) != value) {
            runCatching { CacheManager.clearAll() }
            runCatching { MiuiIconShapeCompat.invalidateMiuiCaches() }
        }
    }

    private fun readRemoteGeneratedIconBorder(): Int = try {
        remotePrefsProvider?.invoke()?.getInt(KEY_GENERATED_ICON_BORDER, 100)?.coerceIn(0, 100)
            ?: cachedGeneratedIconBorder.get()
    } catch (_: Throwable) {
        cachedGeneratedIconBorder.get()
    }

    fun getGeneratedArtworkRoundnessPercent(): Int {
        if (remotePrefsProvider == null) return getGeneratedArtworkRoundnessPercentFromUi()
        refreshGeneratedArtworkAppearance()
        return cachedGeneratedArtworkRoundness.get()
    }

    fun getGeneratedArtworkRoundnessPercentFromUi(): Int =
        readUiInt(KEY_GENERATED_ARTWORK_ROUNDNESS, 0).coerceIn(0, 100)

    fun setGeneratedArtworkRoundnessPercent(value: Int) =
        writeUiPreference(KEY_GENERATED_ARTWORK_ROUNDNESS, value.coerceIn(0, 100))

    fun getGeneratedArtworkFollowIconRoundness(): Boolean {
        if (remotePrefsProvider == null) return getGeneratedArtworkFollowIconRoundnessFromUi()
        refreshGeneratedArtworkAppearance()
        return cachedGeneratedArtworkFollowIconRoundness.get()
    }

    fun getGeneratedArtworkFollowIconRoundnessFromUi(): Boolean =
        readUiBoolean(KEY_GENERATED_ARTWORK_FOLLOW_ICON_ROUNDNESS, false)

    fun setGeneratedArtworkFollowIconRoundness(follow: Boolean) =
        writeUiPreference(KEY_GENERATED_ARTWORK_FOLLOW_ICON_ROUNDNESS, follow)

    private fun refreshGeneratedArtworkAppearance() {
        if (remotePrefsProvider == null || !claimRefresh(lastGeneratedArtworkAppearanceRefreshMs)) return
        val (roundness, followIconRoundness) = readRemoteGeneratedArtworkAppearance()
        val roundnessChanged = cachedGeneratedArtworkRoundness.getAndSet(roundness) != roundness
        val followChanged = cachedGeneratedArtworkFollowIconRoundness.getAndSet(followIconRoundness) != followIconRoundness
        val changed = roundnessChanged || followChanged
        if (changed) {
            runCatching { CacheManager.clearAll() }
            runCatching { MiuiIconShapeCompat.invalidateMiuiCaches() }
        }
    }

    private fun readRemoteGeneratedArtworkAppearance(): Pair<Int, Boolean> = try {
        remotePrefsProvider?.invoke()?.let { prefs ->
            prefs.getInt(KEY_GENERATED_ARTWORK_ROUNDNESS, 0).coerceIn(0, 100) to
                prefs.getBoolean(KEY_GENERATED_ARTWORK_FOLLOW_ICON_ROUNDNESS, false)
        } ?: (cachedGeneratedArtworkRoundness.get() to cachedGeneratedArtworkFollowIconRoundness.get())
    } catch (_: Throwable) {
        cachedGeneratedArtworkRoundness.get() to cachedGeneratedArtworkFollowIconRoundness.get()
    }

    fun isCircleIconsEnabled(): Boolean = getIconRoundnessPercent() == 100

    /** Silhouette to use for MonoIcon's own drawables right now. */
    fun iconShape(): IconShape =
        if (isCircleIconsEnabled()) IconShape.CIRCLE else IconShape.SQUIRCLE

    private fun readRemoteIconAppearance(): Pair<Int, Int> = try {
        remotePrefsProvider?.invoke()?.let { prefs ->
            val legacy = if (prefs.getBoolean(KEY_CIRCLE_ICONS, false)) 100 else 0
            prefs.getInt(KEY_ICON_ROUNDNESS, legacy).coerceIn(0, 100) to
                prefs.getInt(KEY_ICON_SIZE, 0).coerceIn(0, 100)
        } ?: (cachedIconRoundness.get() to cachedIconSize.get())
    } catch (_: Throwable) {
        cachedIconRoundness.get() to cachedIconSize.get()
    }

    /** Persists the circle-icon toggle via the framework remote preferences. */
    fun setCircleIconsEnabled(enabled: Boolean) {
        writeUiPreference(KEY_CIRCLE_ICONS, enabled)
        if (readUiInt(KEY_ICON_ROUNDNESS, -1) >= 0) setIconRoundnessPercent(if (enabled) 100 else 0)
    }

    /**
     * Notification app icons always use MonoIcon while the module is enabled.
     * Ignore legacy preferences in hook processes, which can start before the
     * manager has migrated the local and framework stores.
     */
    fun isNotificationIconsEnabled(): Boolean = true

    /** Compatibility accessor for the removed UI switch. */
    fun isNotificationIconsEnabledFromUi(): Boolean = true

    /** Legacy callers may still write this setting, but can no longer disable it. */
    @Suppress("UNUSED_PARAMETER")
    fun setNotificationIconsEnabled(enabled: Boolean) = writeUiPreference(KEY_NOTIFICATION_ICONS, true)
}

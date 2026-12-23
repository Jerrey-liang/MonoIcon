package com.jerrey.monoicon.theme.wallpaper

import android.annotation.SuppressLint
import android.app.WallpaperInfo
import android.app.WallpaperManager
import android.content.BroadcastReceiver
import android.content.ComponentName
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.database.ContentObserver
import android.graphics.Bitmap
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import com.jerrey.monoicon.logging.logd
import com.jerrey.monoicon.logging.logw
import com.jerrey.monoicon.theme.color.dynamic.IconColorEngineId
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.flow.updateAndGet
import java.util.concurrent.CompletableFuture
import java.util.concurrent.CopyOnWriteArraySet
import java.util.concurrent.Executors
import java.util.concurrent.TimeUnit

/** A published preview bitmap is repository owned. Consumers must never recycle it. */
data class WallpaperSnapshot(
    val bitmap: Bitmap?,
    val systemColor: Int?,
    val status: WallpaperStatus,
    val rootColor: Int? = null,
    val rootColorLoading: Boolean = false,
    val systemSecondaryColors: List<Int> = emptyList(),
    val rootSecondaryColors: List<Int> = emptyList(),
    val systemColorsResolved: Boolean = false,
    val rootColorsFromAndroid: Boolean = false,
) {
    val systemSeedColors: List<Int> get() = systemColor?.let { listOf(it) + systemSecondaryColors }.orEmpty()
    val rootSeedColors: List<Int> get() = rootColor?.let { listOf(it) + rootSecondaryColors }.orEmpty()
    val seedColor: Int get() = seedColor(WallpaperColorMode.DEFAULT)

    fun usesRootColors(mode: WallpaperColorMode): Boolean =
        mode == WallpaperColorMode.ROOT_ONLY ||
            (mode == WallpaperColorMode.SYSTEM_FIRST && systemColorsResolved && systemColor == null)

    fun seedColors(mode: WallpaperColorMode, engine: IconColorEngineId? = null): List<Int> = mode.select(
        systemSeedColors.takeIf { it.isNotEmpty() }, rootSeedColors.takeIf { matchesRootColors(mode, engine) },
    ).orEmpty()

    fun seedColor(mode: WallpaperColorMode, engine: IconColorEngineId? = null): Int =
        mode.select(systemColor, rootColor.takeIf { matchesRootColors(mode, engine) })
            ?: WallpaperImagePolicy.STABLE_FALLBACK_COLOR

    private fun matchesRootColors(mode: WallpaperColorMode, engine: IconColorEngineId?): Boolean =
        usesRootColors(mode) &&
            (engine == null || rootColorsFromAndroid == (engine == IconColorEngineId.ANDROID_WALLPAPER))
}

enum class WallpaperStatus { LOADING, READY, THUMBNAIL, UNAVAILABLE }

/** The module process reads Root wallpaper. Hook processes receive seed colors only. */
object WallpaperSourceRepository {
    internal const val MODULE = "com.jerrey.monoicon"
    private const val TAG = "MonoIcon.Wallpaper"
    private const val HOME = WallpaperManager.FLAG_SYSTEM
    private const val REFRESH_TTL_MS = 10_000L
    private const val ROOT_RETRY_MS = 5_000L
    private val lock = Any()
    private val rootLock = Any()
    private val listeners = CopyOnWriteArraySet<(WallpaperSnapshot) -> Unit>()
    @Volatile private var workerThread: Thread? = null
    private val worker = Executors.newSingleThreadExecutor { task ->
        Thread(task, "MonoIcon-Wallpaper").apply { isDaemon = true; workerThread = this }
    }
    private val previewWorker = Executors.newSingleThreadExecutor { task ->
        Thread(task, "MonoIcon-WallpaperPreview").apply { isDaemon = true }
    }
    private val mutableState = MutableStateFlow(WallpaperSnapshot(null, null, WallpaperStatus.LOADING))
    val state = mutableState.asStateFlow()
    @Volatile private var appContext: Context? = null
    @Volatile private var colorOptions = ColorOptions(WallpaperColorMode.DEFAULT, androidRootColors = false)
    private var pending: CompletableFuture<WallpaperSnapshot>? = null
    private var dirty = false
    private var lastRefreshAt = 0L
    private var previewOwner: Any? = null
    private var previewRequested = false
    private var previewRunning = false
    private var lastImage: SavedPreview? = null // Owned by previewWorker.
    private var lastRoot: RootRead? = null // Guarded by rootLock.
    private var lastNotifiedColorsInUse = ColorsInUse(emptyList(), androidRootColors = null) // Owned by worker.
    private var lastNotifiedColors = WallpaperColorProvider.Colors() // Owned by worker.

    private data class ColorOptions(val mode: WallpaperColorMode, val androidRootColors: Boolean)
    // A null method denotes the system path, which can produce the same seed as Root.
    private data class ColorsInUse(val seeds: List<Int>, val androidRootColors: Boolean?)
    private data class WallpaperIdentity(val id: Int?, val liveComponent: ComponentName?) {
        val canReuseImage: Boolean get() = id != null && (id >= 0 || liveComponent != null)
    }
    private data class HomeWallpaper(val identity: WallpaperIdentity, val liveInfo: WallpaperInfo?)
    private data class Preview(val bitmap: Bitmap, val status: WallpaperStatus = WallpaperStatus.READY)
    private data class SavedPreview(val identity: WallpaperIdentity, val preview: Preview)
    private data class RootSeeds(val fromAndroid: Boolean, val colors: List<Int>)
    private data class RootRead(
        val identity: WallpaperIdentity,
        val bitmap: Bitmap?,
        val seeds: RootSeeds?,
        val readAt: Long,
    )

    fun init(context: Context) {
        val app = context.applicationContext ?: context
        val first = synchronized(lock) {
            if (appContext != null) false else {
                appContext = app
                true
            }
        }
        if (first) {
            registerObservers(app)
            refresh()
        }
    }

    /** Burst events coalesce to one running read and at most one pending read. */
    fun refresh(force: Boolean = false) {
        requestRefresh(force)
        if (force) requestPreview()
    }

    fun invalidate() = refresh(force = true)

    fun setColorOptions(mode: WallpaperColorMode, engine: IconColorEngineId) {
        synchronized(lock) {
            val previous = colorOptions
            val options = ColorOptions(mode, engine == IconColorEngineId.ANDROID_WALLPAPER)
            if (previous == options) return
            logd(TAG) { "Color options $previous -> $options" }
            colorOptions = options
            mutableState.update { snapshot ->
                val keepSystem = mode != WallpaperColorMode.ROOT_ONLY
                val keepRoot = mode != WallpaperColorMode.SYSTEM_ONLY &&
                    options.androidRootColors == previous.androidRootColors
                snapshot.copy(
                    systemColor = snapshot.systemColor.takeIf { keepSystem },
                    systemSecondaryColors = snapshot.systemSecondaryColors.takeIf { keepSystem }.orEmpty(),
                    systemColorsResolved = keepSystem && snapshot.systemColorsResolved,
                    rootColor = snapshot.rootColor.takeIf { keepRoot },
                    rootSecondaryColors = snapshot.rootSecondaryColors.takeIf { keepRoot }.orEmpty(),
                    rootColorLoading = false,
                    rootColorsFromAndroid = options.androidRootColors,
                )
            }
            if (previous.mode == mode && !state.value.usesRootColors(mode) && pending == null) return
            requestRefresh(force = true)
            if (previous.mode != mode) requestPreview()
        }
    }

    /** Preview image retrieval runs only while the settings activity is visible. */
    fun setPreviewActive(owner: Any, active: Boolean) {
        synchronized(lock) {
            if (active) previewOwner = owner
            else if (previewOwner === owner) previewOwner = null
        }
        if (active) refresh(force = true)
    }

    fun onPreviewFocus() {
        val snapshot = state.value
        val needsRootSeeds = snapshot.usesRootColors(colorOptions.mode)
        if (snapshot.status != WallpaperStatus.READY || (needsRootSeeds && snapshot.rootColor == null)) {
            refresh(force = true)
        }
    }

    /** Loader workers can await the same request. The main thread reads the current snapshot. */
    fun refreshAndAwait(context: Context, force: Boolean = false): WallpaperSnapshot {
        init(context)
        val future = requestRefresh(force)
        if (Looper.myLooper() == Looper.getMainLooper() || Thread.currentThread() === workerThread) {
            logd(TAG) { "Nonblocking read, using current wallpaper snapshot" }
            return state.value
        }
        val start = SystemClock.elapsedRealtime()
        logd(TAG) { "Await wallpaper force=$force mode=${colorOptions.mode} completed=${future?.isDone}" }
        val snapshot = try {
            future?.get(12, TimeUnit.SECONDS) ?: state.value
        } catch (error: InterruptedException) {
            Thread.currentThread().interrupt()
            logw(TAG, "Wallpaper wait interrupted, using current snapshot", error)
            state.value
        } catch (error: Exception) {
            logw(TAG, "Wallpaper wait failed, using current snapshot", error)
            state.value
        }
        logd(TAG) {
            "Wallpaper ready system=${snapshot.systemSeedColors.size} root=${snapshot.rootSeedColors.size} " +
                "rootLoading=${snapshot.rootColorLoading} elapsedMs=${SystemClock.elapsedRealtime() - start}"
        }
        return snapshot
    }

    /** Notifies icon consumers on the worker when the effective seed colors change. */
    fun addListener(listener: (WallpaperSnapshot) -> Unit) { listeners.add(listener) }

    internal fun readColorsForProvider(context: Context): WallpaperColorProvider.Colors {
        if (colorOptions.mode != WallpaperColorMode.SYSTEM_ONLY) refreshAndAwait(context)
        return synchronized(lock) { colorsForProvider(state.value, colorOptions.mode) }
    }

    private fun requestRefresh(force: Boolean): CompletableFuture<WallpaperSnapshot>? = synchronized(lock) {
        if (appContext == null) return@synchronized null
        if (pending != null) {
            if (force) dirty = true
            logd(TAG) { "Coalesced wallpaper request force=$force dirty=$dirty" }
            return@synchronized pending
        }
        if (!force && lastRefreshAt != 0L && SystemClock.elapsedRealtime() - lastRefreshAt < REFRESH_TTL_MS) {
            logd(TAG) { "Reusing cached wallpaper colors ageMs=${SystemClock.elapsedRealtime() - lastRefreshAt}" }
            return@synchronized CompletableFuture.completedFuture(state.value)
        }
        dirty = true
        CompletableFuture<WallpaperSnapshot>().also {
            logd(TAG) { "Queued wallpaper read force=$force" }
            pending = it
            worker.execute(::drainRefreshes)
        }
    }

    private fun drainRefreshes() {
        while (true) {
            val (context, options) = synchronized(lock) {
                if (!dirty) {
                    pending?.complete(state.value)
                    pending = null
                    return
                }
                dirty = false
                appContext!! to colorOptions
            }
            try {
                refreshColors(context, options)
            } catch (failure: Exception) {
                logw(TAG, "Wallpaper colors unavailable", failure)
                updateColors(options) { it.copy(rootColorLoading = false) }?.let {
                    notifyConsumers(context, it, options)
                }
            }
            synchronized(lock) { lastRefreshAt = SystemClock.elapsedRealtime() }
        }
    }

    private fun refreshColors(context: Context, options: ColorOptions) {
        val manager = WallpaperManager.getInstance(context)
        val mode = options.mode
        val systemRead = mode != WallpaperColorMode.ROOT_ONLY
        val systemSeeds = if (systemRead) {
            runCatching { WallpaperPreviewImages.androidSeeds(manager.getWallpaperColors(HOME)) }
                .onFailure { logw(TAG, "System wallpaper color read failed", it) }
                .getOrDefault(emptyList())
        } else emptyList()
        val needsRoot = mode.needsRoot(systemSeeds.firstOrNull())
        logd(TAG) { "Color read mode=$mode system=${systemSeeds.size} needsRoot=$needsRoot module=${context.packageName == MODULE}" }
        if (!needsRoot) {
            publishColors(context, options, systemSeeds, emptyList())
            return
        }

        if (context.packageName != MODULE) {
            val ownerColors = WallpaperColorProvider.read(context)
            logd(TAG) { "Received owner colors available=${ownerColors != null}" }
            val system = ownerColors?.system.orEmpty().takeIf { systemRead }.orEmpty()
            val root = ownerColors?.takeIf { it.rootFromAndroid == options.androidRootColors }?.root.orEmpty()
            publishColors(context, options, system, root)
            return
        }

        // Publish a confirmed fallback before opening Root, which can wait for authorization.
        updateColors(options) {
            it.copy(
                systemColor = null,
                systemSecondaryColors = emptyList(),
                systemColorsResolved = systemRead,
                rootColorLoading = true,
            )
        } ?: return
        val home = readHomeWallpaper(manager)
        val root = resolveRoot(context, manager, home, androidSeedMethod = options.androidRootColors) {
            options === colorOptions
        }
        val rootSeeds = root?.takeIf { home.identity == readHomeWallpaper(manager).identity }?.seeds
        val colors = rootSeeds?.takeIf { it.fromAndroid == options.androidRootColors }?.colors.orEmpty()
        publishColors(context, options, systemSeeds, colors)
    }

    private fun updateColors(
        options: ColorOptions,
        update: (WallpaperSnapshot) -> WallpaperSnapshot,
    ): WallpaperSnapshot? = synchronized(lock) {
        if (options !== colorOptions) return@synchronized null
        mutableState.updateAndGet(update)
    }

    private fun publishColors(context: Context, options: ColorOptions, system: List<Int>, root: List<Int>) {
        val snapshot = updateColors(options) {
            it.copy(
                systemColor = system.firstOrNull(),
                systemSecondaryColors = system.drop(1),
                systemColorsResolved = options.mode != WallpaperColorMode.ROOT_ONLY,
                rootColor = root.firstOrNull(),
                rootSecondaryColors = root.drop(1),
                rootColorLoading = false,
                rootColorsFromAndroid = options.androidRootColors,
            )
        } ?: return
        logd(TAG) {
            "Published mode=${options.mode} system=${system.size} root=${root.size} " +
                "fallback=${snapshot.seedColors(options.mode).isEmpty()}"
        }
        notifyConsumers(context, snapshot, options)
    }

    private fun notifyConsumers(context: Context, snapshot: WallpaperSnapshot, options: ColorOptions) {
        val colorsInUse = ColorsInUse(
            snapshot.seedColors(options.mode),
            options.androidRootColors.takeIf { snapshot.usesRootColors(options.mode) },
        )
        if (lastNotifiedColorsInUse != colorsInUse) {
            lastNotifiedColorsInUse = colorsInUse
            logd(TAG) { "Effective colors changed, notifying ${listeners.size} listeners" }
            listeners.forEach { listener ->
                runCatching { listener(snapshot) }.onFailure { logw(TAG, "Color listener failed", it) }
            }
        }
        if (context.packageName == MODULE) {
            val colors = colorsForProvider(snapshot, options.mode)
            if (lastNotifiedColors != colors) {
                lastNotifiedColors = colors
                runCatching { context.contentResolver.notifyChange(WallpaperColorProvider.URI, null) }
                    .onFailure { logw(TAG, "Color provider notification failed", it) }
            }
        }
    }

    private fun colorsForProvider(snapshot: WallpaperSnapshot, mode: WallpaperColorMode): WallpaperColorProvider.Colors {
        if (mode == WallpaperColorMode.SYSTEM_ONLY) return WallpaperColorProvider.Colors()
        val usesRoot = snapshot.usesRootColors(mode)
        return WallpaperColorProvider.Colors(
            system = snapshot.systemSeedColors.takeIf { mode == WallpaperColorMode.SYSTEM_FIRST }.orEmpty(),
            root = snapshot.rootSeedColors.takeIf { usesRoot }.orEmpty(),
            rootFromAndroid = usesRoot && snapshot.rootColorsFromAndroid,
        )
    }

    private fun requestPreview() = synchronized(lock) {
        val context = appContext ?: return@synchronized
        if (previewOwner == null || context.packageName != MODULE) return@synchronized
        previewRequested = true
        if (!previewRunning) {
            previewRunning = true
            previewWorker.execute { drainPreviews(context) }
        }
    }

    private fun drainPreviews(context: Context) {
        while (true) {
            synchronized(lock) {
                if (!previewRequested || previewOwner == null) {
                    previewRequested = false
                    previewRunning = false
                    return
                }
                previewRequested = false
            }
            val preview = try {
                loadPreview(context)
            } catch (failure: Exception) {
                logw(TAG, "Wallpaper preview unavailable", failure)
                null
            }
            mutableState.update { it.copy(bitmap = preview?.bitmap, status = preview?.status ?: WallpaperStatus.UNAVAILABLE) }
        }
    }

    private fun loadPreview(context: Context): Preview? {
        val manager = WallpaperManager.getInstance(context)
        // Check around each read because the system can replace the image while root is running.
        repeat(2) {
            val wallpaper = readHomeWallpaper(manager)
            val cached = lastImage?.takeIf { wallpaper.identity.canReuseImage && it.identity == wallpaper.identity }
            if (cached == null) {
                mutableState.update { it.copy(bitmap = null, status = WallpaperStatus.LOADING) }
            }
            val preview = resolvePreview(context, manager, wallpaper, cached?.preview)
            if (wallpaper.identity == readHomeWallpaper(manager).identity) {
                lastImage = if (preview != null && wallpaper.identity.canReuseImage) {
                    SavedPreview(wallpaper.identity, preview)
                } else null
                return preview
            }
        }
        lastImage = null
        return null
    }

    private fun readHomeWallpaper(manager: WallpaperManager): HomeWallpaper {
        val id = runCatching { manager.getWallpaperId(HOME) }.getOrNull()
        val live = runCatching { manager.wallpaperInfo }.getOrNull()
        return HomeWallpaper(WallpaperIdentity(id, live?.component), live)
    }

    @SuppressLint("MissingPermission")
    private fun resolvePreview(
        context: Context,
        manager: WallpaperManager,
        wallpaper: HomeWallpaper,
        cached: Preview?,
    ): Preview? {
        val preferRoot = state.value.usesRootColors(colorOptions.mode)
        if (preferRoot) {
            rootPreview(context, manager, wallpaper)?.let { return it }
        }
        if (wallpaper.liveInfo == null) {
            // A matching static image can avoid another root operation until the wallpaper changes.
            if (cached != null) return cached
            val bitmap = runCatching { manager.getWallpaperFile(HOME)?.use(WallpaperPreviewImages::decode) }.getOrNull()
            if (bitmap != null) return Preview(bitmap)
        }
        if (!preferRoot && isPreviewActive()) {
            rootPreview(context, manager, wallpaper)?.let { return it }
        }
        if (cached != null) return cached
        if (wallpaper.liveInfo == null && wallpaper.identity.id?.let { it < 0 } == true) {
            return readBuiltInPreview(context, manager)?.let(::Preview)
        }
        val metrics = context.resources.displayMetrics
        return runCatching {
            wallpaper.liveInfo?.loadThumbnail(context.packageManager)?.let { drawable ->
                Preview(WallpaperPreviewImages.render(drawable, metrics.widthPixels.coerceAtLeast(1),
                    metrics.heightPixels.coerceAtLeast(1)), WallpaperStatus.THUMBNAIL)
            }
        }.getOrNull()
    }

    private fun isPreviewActive(): Boolean = synchronized(lock) { previewOwner != null }

    private fun rootPreview(context: Context, manager: WallpaperManager, wallpaper: HomeWallpaper): Preview? =
        resolveRoot(context, manager, wallpaper, androidSeedMethod = null, requested = ::isPreviewActive)
            ?.bitmap?.let(::Preview)

    private fun resolveRoot(
        context: Context,
        manager: WallpaperManager,
        wallpaper: HomeWallpaper,
        androidSeedMethod: Boolean?,
        requested: () -> Boolean,
    ): RootRead? = synchronized(rootLock) {
        if (!requested()) return@synchronized null
        val cached = lastRoot?.takeIf { it.identity == wallpaper.identity }
        val reuse = cached != null && (SystemClock.elapsedRealtime() - cached.readAt < ROOT_RETRY_MS ||
            (cached.bitmap != null && wallpaper.identity.canReuseImage && wallpaper.liveInfo == null))
        if (reuse && (androidSeedMethod == null || cached.seeds?.fromAndroid == androidSeedMethod ||
                cached.bitmap == null)) {
            logd(TAG) { "Reusing Root result image=${cached.bitmap != null} seeds=${cached.seeds?.colors?.size}" }
            return@synchronized cached
        }
        val bitmap = if (reuse) null else RootWallpaperPreview.read(context, liveWallpaper = wallpaper.liveInfo != null)
        logd(TAG) { "Root wallpaper live=${wallpaper.liveInfo != null} cached=$reuse imageRead=${bitmap != null}" }
        val image = bitmap ?: cached?.bitmap
        val previousSeeds = if (bitmap == null) cached?.seeds else null
        val seeds = if (image != null && androidSeedMethod != null && previousSeeds?.fromAndroid != androidSeedMethod &&
            requested()) {
            runCatching {
                if (androidSeedMethod) WallpaperPreviewImages.androidSeedsFromBitmap(image)
                else WallpaperPreviewImages.seedsFromBitmap(image)
            }.onFailure { logw(TAG, "Root wallpaper color extraction failed", it) }
                .getOrNull()?.let { RootSeeds(androidSeedMethod, it) }
        } else previousSeeds
        if (wallpaper.identity != readHomeWallpaper(manager).identity) {
            logd(TAG) { "Discarding stale Root read after wallpaper change" }
            bitmap?.recycle()
            return@synchronized null
        }
        val readAt = if (reuse) checkNotNull(cached).readAt else SystemClock.elapsedRealtime()
        RootRead(wallpaper.identity, image, seeds, readAt).also { lastRoot = it }
    }

    private fun readBuiltInPreview(context: Context, manager: WallpaperManager): Bitmap? = runCatching {
        val metrics = context.resources.displayMetrics
        val (width, height) = WallpaperImagePolicy.previewDimensions(metrics.widthPixels.coerceAtLeast(1),
            metrics.heightPixels.coerceAtLeast(1))
        manager.getBuiltInDrawable(width, height, true, 0.5f, 0.5f, HOME)?.let {
            WallpaperPreviewImages.render(it, width, height)
        }
    }.getOrNull()

    private fun registerObservers(context: Context) {
        val handler = Handler(Looper.getMainLooper())
        if (context.packageName != MODULE) {
            runCatching {
                context.contentResolver.registerContentObserver(WallpaperColorProvider.URI, false, object : ContentObserver(handler) {
                    override fun onChange(selfChange: Boolean) {
                        if (colorOptions.mode != WallpaperColorMode.SYSTEM_ONLY) invalidate()
                    }
                })
            }.onFailure { logw(TAG, "Cannot register color provider observer", it) }
        }
        runCatching {
            WallpaperManager.getInstance(context).addOnColorsChangedListener({ _, which ->
                if (which and HOME != 0) invalidate()
            }, handler)
        }.onFailure { logw(TAG, "Cannot register wallpaper colors listener", it) }
        runCatching {
            context.registerReceiver(object : BroadcastReceiver() {
                override fun onReceive(context: Context, intent: Intent) = invalidate()
            }, IntentFilter().apply {
                addAction(Intent.ACTION_WALLPAPER_CHANGED)
                addAction("miui.gallery.action.WALLPAPER_CHANGED")
                addAction("android.intent.action.UPDATE_DESKTOP_VIDEO_WALLPAPER")
            }, Context.RECEIVER_EXPORTED)
        }.onFailure { logw(TAG, "Cannot register wallpaper receiver", it) }
    }
}

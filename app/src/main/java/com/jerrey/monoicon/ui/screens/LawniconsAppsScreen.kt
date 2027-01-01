// App cards and controls follow KernelSU SuperUserMiuix and SettingsMiuix (GPL-3.0-or-later).
package com.jerrey.monoicon.ui.screens

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.graphics.Bitmap
import androidx.activity.compose.LocalActivity
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.Crossfade
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.Image
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.ime
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.FilterList
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.SideEffect
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.structuralEqualityPolicy
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.layout.positionInWindow
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.LifecycleOwner
import com.jerrey.monoicon.config.AppIconOverrides
import com.jerrey.monoicon.config.ConfigManager
import com.jerrey.monoicon.ui.LocalStrings
import com.jerrey.monoicon.ui.icons.MonoIcons
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.channels.Channel
import kotlinx.coroutines.currentCoroutineContext
import kotlinx.coroutines.delay
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.receiveAsFlow
import kotlinx.coroutines.withContext
import top.yukonga.miuix.kmp.basic.BasicComponent
import top.yukonga.miuix.kmp.basic.Card
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.Text
import com.jerrey.monoicon.ui.liquid.LiquidTextButton
import top.yukonga.miuix.kmp.icon.MiuixIcons
import top.yukonga.miuix.kmp.icon.extended.ExpandMore
import com.jerrey.monoicon.ui.liquid.LiquidArrowPreference
import com.jerrey.monoicon.ui.liquid.LiquidDropdownPreference
import top.yukonga.miuix.kmp.theme.MiuixTheme
import top.yukonga.miuix.kmp.utils.overScrollVertical
import top.yukonga.miuix.kmp.utils.scrollEndHaptic

@Composable
fun LawniconsAppsScreen(
    onBack: () -> Unit,
    modifier: Modifier = Modifier,
    onOpenApp: (LawniconsApp) -> Unit = {},
    loadApps: suspend (Context) -> List<LawniconsApp> = LawniconsAppsRepository::loadLauncherApps,
    loadOriginalIcon: suspend (Context, LawniconsApp) -> Bitmap? = LawniconsAppsRepository::loadOriginalIcon,
) {
    val strings = LocalStrings.current
    val words = rememberIconPreferencesStrings()
    val context = LocalContext.current
    val configuration = LocalConfiguration.current
    val activity = LocalActivity.current
    val density = LocalDensity.current
    var apps by remember(context) { mutableStateOf<List<LawniconsApp>>(emptyList()) }
    var loading by remember(context) { mutableStateOf(true) }
    var failed by remember(context) { mutableStateOf(false) }
    var reload by remember(context) { mutableIntStateOf(0) }
    var iconRevision by remember(context) { mutableIntStateOf(0) }
    var overrideRefresh by remember(context) { mutableIntStateOf(0) }

    var searchStatus by rememberSaveable(stateSaver = KernelSearchStatus.Saver) {
        mutableStateOf(KernelSearchStatus())
    }
    var searchTopPadding by remember { mutableStateOf(12.dp) }
    // The search anchor moves on every scroll frame. Only text changes affect the scan.
    val query = remember { derivedStateOf(structuralEqualityPolicy()) { searchStatus.searchText.trim() } }.value
    // Keep the original list visible behind the search field until the overlay covers it.
    val showList by remember { derivedStateOf(structuralEqualityPolicy()) { !searchStatus.isExpanded() } }
    var showFilters by rememberSaveable { mutableStateOf(false) }
    var sourcePriorityFilter by rememberSaveable { mutableIntStateOf(0) }
    var roundnessFilter by rememberSaveable { mutableIntStateOf(0) }
    var sizeFilter by rememberSaveable { mutableIntStateOf(0) }
    var borderFilter by rememberSaveable { mutableIntStateOf(0) }
    var artworkRoundnessFilter by rememberSaveable { mutableIntStateOf(0) }
    var artworkFollowRoundnessFilter by rememberSaveable { mutableIntStateOf(0) }
    var artworkCutoutFilter by rememberSaveable { mutableIntStateOf(0) }
    var hyperOsArtworkFilter by rememberSaveable { mutableIntStateOf(0) }
    var nativeFilter by rememberSaveable { mutableIntStateOf(0) }
    var lawniconsFilter by rememberSaveable { mutableIntStateOf(0) }
    var perfectIconsFilter by rememberSaveable { mutableIntStateOf(0) }
    val filters = AppIconFilters(
        sourcePriority = OverrideFilter.entries[sourcePriorityFilter],
        roundness = OverrideFilter.entries[roundnessFilter],
        size = OverrideFilter.entries[sizeFilter],
        border = OverrideFilter.entries[borderFilter],
        hyperOsArtwork = ResourceFilter.entries[hyperOsArtworkFilter],
        native = ResourceFilter.entries[nativeFilter],
        lawnicons = ResourceFilter.entries[lawniconsFilter],
        perfectIcons = ResourceFilter.entries[perfectIconsFilter],
        artworkRoundness = OverrideFilter.entries[artworkRoundnessFilter],
        artworkFollowRoundness = OverrideFilter.entries[artworkFollowRoundnessFilter],
        artworkCutout = OverrideFilter.entries[artworkCutoutFilter],
    )
    val filterApps = apps
    // Resource-only filters and ordinary browsing never need to decode per-app settings.
    var overrides by remember(context, overrideRefresh, filters.needsOverrides) {
        mutableStateOf<Map<String, AppIconOverrides>?>(null)
    }
    val filterOverrides = overrides
    // A new input gets fresh state: a canceled scan never drives the new result count or rows.
    var matches by remember(filterApps, filterOverrides, query, filters) {
        mutableStateOf<List<LawniconsApp>?>(null)
    }
    val waitsForOverrides = filters.needsOverrides && filterOverrides == null
    val needsScan = filterApps.isNotEmpty() && (filters.activeCount != 0 || query.isNotEmpty())
    LaunchedEffect(filterApps, filterOverrides, query, filters, loading) {
        if (!loading && needsScan && !waitsForOverrides) {
            matches = withContext(Dispatchers.Default) {
                filters.filterApps(filterApps, filterOverrides.orEmpty(), query)
            }
        }
    }
    val filteredApps = if (needsScan) matches else filterApps
    val filterRotation by animateFloatAsState(if (showFilters) 180f else 0f,
        animationSpec = spring(dampingRatio = 1f, stiffness = 631.65f),
        label = "filter-chevron")

    LaunchedEffect(context, overrideRefresh, filters.needsOverrides) {
        if (!filters.needsOverrides) return@LaunchedEffect
        val refreshes = Channel<Unit>(Channel.CONFLATED)
        val listener: (String?) -> Unit = { key ->
            if (key != "ui_language") refreshes.trySend(Unit)
        }
        ConfigManager.addOnConfigChangedListener(listener)
        try {
            refreshes.trySend(Unit)
            refreshes.receiveAsFlow().collectLatest {
                overrides = withContext(Dispatchers.IO) { ConfigManager.getAllAppIconOverridesFromUi() }
            }
        } finally {
            ConfigManager.removeOnConfigChangedListener(listener)
            refreshes.cancel()
        }
    }
    DisposableEffect(context, activity) {
        val lifecycle = (activity as? LifecycleOwner)?.lifecycle
        var firstResume = true
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_RESUME) {
                if (firstResume) firstResume = false else {
                    overrideRefresh++
                    reload++
                }
            }
        }
        lifecycle?.addObserver(observer)
        val receiver = object : BroadcastReceiver() {
            override fun onReceive(context: Context?, intent: Intent?) { reload++ }
        }
        val filter = IntentFilter().apply {
            addAction(Intent.ACTION_PACKAGE_ADDED)
            addAction(Intent.ACTION_PACKAGE_REMOVED)
            addAction(Intent.ACTION_PACKAGE_REPLACED)
            addAction(Intent.ACTION_PACKAGE_CHANGED)
            addDataScheme("package")
        }
        context.registerReceiver(receiver, filter, Context.RECEIVER_NOT_EXPORTED)
        onDispose {
            lifecycle?.removeObserver(observer)
            context.unregisterReceiver(receiver)
        }
    }
    LaunchedEffect(context, configuration, reload, loadApps) {
        if (reload > 0) delay(120)
        loading = true
        failed = false
        try {
            withContext(Dispatchers.Default) { LawniconsAppsRepository.invalidatePreviews() }
            val loaded = loadApps(context)
            apps = withContext(Dispatchers.Default) { loaded.distinctBy { it.packageName } }
            iconRevision++
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            currentCoroutineContext().ensureActive()
            failed = true
        }
        loading = false
    }

    fun LazyListScope.appListContent() {
        item(key = "search-filters") {
            Card(modifier = Modifier.padding(horizontal = PageSpacing.gutter, vertical = 12.dp)) {
                BasicComponent(
                    title = words.filters,
                    summary = if (filters.activeCount == 0) words.noFilters else filters.activeCount.toString(),
                    startAction = { IconStylePreferenceIcon(Icons.Rounded.FilterList) },
                    endActions = { Icon(MiuixIcons.Regular.ExpandMore, null, Modifier.graphicsLayer { rotationZ = filterRotation }) },
                    modifier = Modifier.testTag("app-icon-filters"),
                    onClick = { showFilters = !showFilters },
                )
                AnimatedIconSettingsContent(visible = showFilters) {
                    Column {
                        val overrideItems = listOf(words.all, words.defaultFilter, words.custom)
                        val resourceItems = listOf(words.all, words.available, words.unavailable)
                        FilterPreference(words.sourcePriority, "source-priority", overrideItems, sourcePriorityFilter) { sourcePriorityFilter = it }
                        FilterPreference(strings.iconRoundness, "roundness", overrideItems, roundnessFilter) { roundnessFilter = it }
                        FilterPreference(words.artworkRoundness, "artwork-roundness", overrideItems, artworkRoundnessFilter) { artworkRoundnessFilter = it }
                        FilterPreference(words.artworkFollowIconRoundness, "artwork-follow-roundness", overrideItems, artworkFollowRoundnessFilter) { artworkFollowRoundnessFilter = it }
                        FilterPreference(words.artworkCutout, "artwork-cutout", overrideItems, artworkCutoutFilter) { artworkCutoutFilter = it }
                        FilterPreference(strings.iconSize, "size", overrideItems, sizeFilter) { sizeFilter = it }
                        FilterPreference(strings.iconBorderSize, "border", overrideItems, borderFilter) { borderFilter = it }
                        FilterPreference(words.hyperOsArtwork, "hyperos-artwork", resourceItems, hyperOsArtworkFilter) { hyperOsArtworkFilter = it }
                        FilterPreference(words.hasNative, "native", resourceItems, nativeFilter) { nativeFilter = it }
                        FilterPreference(words.hasPerfectIcons, "perfect-icons", resourceItems, perfectIconsFilter) { perfectIconsFilter = it }
                        FilterPreference(words.hasLawnicons, "lawnicons", resourceItems, lawniconsFilter) { lawniconsFilter = it }
                        LiquidTextButton(
                            text = words.clearFilters,
                            onClick = {
                                sourcePriorityFilter = 0
                                roundnessFilter = 0
                                sizeFilter = 0
                                borderFilter = 0
                                hyperOsArtworkFilter = 0
                                nativeFilter = 0
                                lawniconsFilter = 0
                                perfectIconsFilter = 0
                                artworkRoundnessFilter = 0
                                artworkFollowRoundnessFilter = 0
                                artworkCutoutFilter = 0
                            },
                            modifier = Modifier.fillMaxWidth().padding(12.dp).testTag("app-icon-clear-filters"),
                        )
                    }
                }
            }
            Text(words.perAppHint, style = MiuixTheme.textStyles.footnote1,
                color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                modifier = Modifier.padding(horizontal = PageSpacing.titleStart).padding(bottom = 8.dp))
            if (!loading && !failed && filteredApps != null) Text(words.resultCount(filteredApps.size),
                style = MiuixTheme.textStyles.footnote1, color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
                modifier = Modifier.padding(horizontal = PageSpacing.titleStart).padding(bottom = 12.dp)
                    .testTag("app-icon-result-count"))
        }
        when {
            loading -> item(key = "loading") { AppListMessage(words.loading) }
            failed -> item(key = "error") {
                Card(modifier = Modifier.padding(horizontal = PageSpacing.gutter)) {
                    BasicComponent(title = words.error)
                    LiquidTextButton(text = strings.retry, onClick = { reload++ },
                        modifier = Modifier.fillMaxWidth().padding(12.dp))
                }
            }
            apps.isEmpty() -> item(key = "empty") { AppListMessage(words.noApps) }
            filteredApps == null -> item(key = "filtering") { AppListMessage(words.loading) }
            filteredApps.isEmpty() -> item(key = "no-match") { AppListMessage(words.noMatches) }
            else -> items(filteredApps, key = { it.packageName }, contentType = { "app-icon" }) { app ->
                AppIconCard(
                    app = app,
                    iconRevision = iconRevision,
                    modifier = Modifier.animateItem(
                        fadeInSpec = tween(180), fadeOutSpec = tween(120),
                        placementSpec = spring(dampingRatio = Spring.DampingRatioNoBouncy, stiffness = Spring.StiffnessMediumLow)),
                    onClick = { onOpenApp(app) },
                    loadOriginalIcon = loadOriginalIcon,
                )
            }
        }
    }

    KernelLazyPage(
        title = words.perAppTitle,
        modifier = modifier.testTag("app-icon-settings-page"),
        onBack = onBack,
        actions = { HomeTopBarActions(Modifier.testTag("app-icon-list-restart")) },
        topBarContent = { collapsedFraction ->
            val dynamicTopPadding = 12.dp * (1f - collapsedFraction)
            SideEffect { searchTopPadding = dynamicTopPadding }
            Box(Modifier.fillMaxWidth()
                .onGloballyPositioned { coordinates ->
                    val offset = with(density) { coordinates.positionInWindow().y.toDp() }
                    if (searchStatus.offsetY != offset) searchStatus = searchStatus.copy(offsetY = offset)
                }
                .alpha(if (searchStatus.isCollapsed()) 1f else 0f)
                .clickable(enabled = searchStatus.isCollapsed(), interactionSource = null, indication = null) {
                    searchStatus = searchStatus.copy(current = KernelSearchStatus.Status.EXPANDING)
                }.testTag("app-icon-search-open")) {
                KernelSearchBarFake(words.search, dynamicTopPadding)
            }
        },
        popupHost = {
            KernelSearchPager(searchStatus, { searchStatus = it }, words.clearSearch, searchTopPadding) {
                val bottomInset = maxOf(
                    WindowInsets.ime.asPaddingValues().calculateBottomPadding(),
                    WindowInsets.navigationBars.asPaddingValues().calculateBottomPadding(),
                )
                LazyColumn(Modifier.fillMaxSize().scrollEndHaptic().overScrollVertical(),
                    contentPadding = PaddingValues(top = 6.dp, bottom = bottomInset + 12.dp),
                    overscrollEffect = null) {
                    appListContent()
                }
            }
        },
    ) {
        if (showList) appListContent()
    }
}

@Composable
private fun FilterPreference(title: String, tag: String, items: List<String>, selected: Int, onChange: (Int) -> Unit) {
    LiquidDropdownPreference(title = title, items = items, selectedIndex = selected,
        modifier = Modifier.testTag("app-icon-filter-$tag"), onSelectedIndexChange = onChange)
}

@Composable
private fun AppListMessage(message: String) {
    Card(modifier = Modifier.padding(horizontal = PageSpacing.gutter)) { BasicComponent(title = message) }
}

@Composable
private fun AppIconCard(
    app: LawniconsApp,
    iconRevision: Int,
    modifier: Modifier,
    onClick: () -> Unit,
    loadOriginalIcon: suspend (Context, LawniconsApp) -> Bitmap?,
) {
    val context = LocalContext.current
    val configuration = LocalConfiguration.current
    val words = rememberIconPreferencesStrings()
    var original by remember(context, configuration, app.identity, iconRevision, loadOriginalIcon) { mutableStateOf<ImageBitmap?>(null) }
    LaunchedEffect(context, configuration, app.identity, iconRevision, loadOriginalIcon) {
        try {
            val bitmap = loadOriginalIcon(context, app)
            currentCoroutineContext().ensureActive()
            original = bitmap?.asImageBitmap()
        } catch (cancelled: CancellationException) {
            throw cancelled
        } catch (_: Exception) {
            currentCoroutineContext().ensureActive()
        }
    }
    Card(modifier = modifier.padding(horizontal = PageSpacing.gutter).padding(bottom = 12.dp)
        .fillMaxWidth().testTag("app-icon-card-${app.packageName}")) {
        LiquidArrowPreference(
            title = app.label,
            summary = app.packageName,
            modifier = Modifier.testTag("app-icon-edit-${app.packageName}"),
            startAction = {
                Crossfade(targetState = original, animationSpec = tween(180), label = "original-app-icon",
                    modifier = Modifier.padding(end = 12.dp).size(40.dp).testTag("app-original-icon-${app.packageName}")) { icon ->
                    val description = words.originalIconDescription(app.label)
                    if (icon != null) Image(icon, description, Modifier.size(40.dp))
                    else Icon(MonoIcons.IconStyle, description, modifier = Modifier.size(40.dp),
                        tint = MiuixTheme.colorScheme.onSurfaceVariantSummary)
                }
            },
            onClick = onClick,
        )
    }
}

/** Shared motion for filters, per-app custom sliders and reset controls. */
@Composable
internal fun AnimatedIconSettingsContent(visible: Boolean, content: @Composable () -> Unit) {
    AnimatedVisibility(
        visible = visible,
        enter = fadeIn(tween(150)) + expandVertically(spring(dampingRatio = 1f, stiffness = 631.65f)),
        exit = fadeOut(tween(100)) + shrinkVertically(spring(dampingRatio = 1f, stiffness = 631.65f)),
    ) { content() }
}

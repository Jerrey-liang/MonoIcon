// Adapted from KernelSU HomeMiuix.kt, GPL-3.0-or-later.
// Source revision: 2fe188310309bd7a7c9b5a80beed6f14469c6cd2.
package com.jerrey.monoicon.ui.screens

import android.widget.Toast
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.expandVertically
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.shrinkVertically
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.IntrinsicSize
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CheckCircleOutline
import androidx.compose.material.icons.rounded.Dashboard
import androidx.compose.material.icons.rounded.DeveloperBoard
import androidx.compose.material.icons.rounded.ErrorOutline
import androidx.compose.material.icons.rounded.Home
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material.icons.rounded.PowerSettingsNew
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Smartphone
import androidx.compose.material.icons.rounded.Tag
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalUriHandler
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.compose.LocalLifecycleOwner
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.repeatOnLifecycle
import com.jerrey.monoicon.BuildConfig
import com.jerrey.monoicon.config.ConfigManager
import com.jerrey.monoicon.hook.HyperOs4Environment
import com.jerrey.monoicon.hook.HyperOs4ThemeSync
import com.jerrey.monoicon.logging.logi
import com.jerrey.monoicon.safety.LauncherSafety
import com.jerrey.monoicon.ui.LocalStrings
import com.jerrey.monoicon.ui.XposedState
import com.jerrey.monoicon.ui.formatVersion
import com.jerrey.monoicon.ui.settings.AppUpdateChecker
import com.jerrey.monoicon.ui.UiLanguage
import com.jerrey.monoicon.ui.liquid.LiquidDialog
import com.jerrey.monoicon.ui.liquid.LiquidSwitchPreference
import com.jerrey.monoicon.ui.uiLanguage
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import top.yukonga.miuix.kmp.basic.BasicComponent
import top.yukonga.miuix.kmp.basic.Card
import top.yukonga.miuix.kmp.basic.CardDefaults
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.Text
import com.jerrey.monoicon.ui.liquid.LiquidTextButton
import com.jerrey.monoicon.ui.liquid.LiquidArrowPreference
import top.yukonga.miuix.kmp.theme.MiuixTheme
import top.yukonga.miuix.kmp.theme.MiuixTheme.colorScheme
import top.yukonga.miuix.kmp.theme.MiuixTheme.isDynamicColor
import top.yukonga.miuix.kmp.utils.PressFeedbackType


/** The navigation host owns the collapsing top bar and scrolling viewport. */
@Composable
fun OverviewScreen(
    @Suppress("UNUSED_PARAMETER") onOpenLogs: () -> Unit = {},
    @Suppress("UNUSED_PARAMETER") onOpenAbout: () -> Unit = {},
    modifier: Modifier = Modifier,
    @Suppress("UNUSED_PARAMETER") onTitleBottomPositioned: ((Int) -> Unit)? = null,
    isActive: Boolean = true,
) {
    val strings = LocalStrings.current
    val labels = homeLabels()
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    var status by remember { mutableStateOf(XposedState.UNAVAILABLE) }
    var enabled by remember { mutableStateOf(ConfigManager.isEnabledFromUi()) }
    var safetyBlocked by remember { mutableStateOf(ConfigManager.isSafetyBlockedFromUi()) }
    var safetyBusy by remember { mutableStateOf(false) }
    var safetyError by remember { mutableStateOf(false) }
    var restartHint by rememberSaveable { mutableStateOf(false) }
    val language = strings.uiLanguage
    val systemTheme = HyperOs4Environment.isVersion4()
    val scope = rememberCoroutineScope()
    DisposableEffect(Unit) {
        val listener: (String?) -> Unit = {
            scope.launch {
                enabled = ConfigManager.isEnabledFromUi()
                safetyBlocked = ConfigManager.isSafetyBlockedFromUi()
            }
        }
        ConfigManager.addOnConfigChangedListener(listener)
        onDispose { ConfigManager.removeOnConfigChangedListener(listener) }
    }
    var systemInfo by remember { mutableStateOf(HomeSystemInfo()) }
    var themeArchiveAvailable by remember(context) { mutableStateOf(false) }

    LaunchedEffect(context, lifecycleOwner, isActive) {
        if (!isActive) return@LaunchedEffect
        lifecycleOwner.lifecycle.repeatOnLifecycle(Lifecycle.State.STARTED) {
            enabled = ConfigManager.isEnabledFromUi()
            safetyBlocked = ConfigManager.isSafetyBlockedFromUi()
            launch {
                if (systemTheme) {
                    themeArchiveAvailable = withContext(Dispatchers.IO) { HyperOs4Environment.isSupported(context) }
                }
                systemInfo = withContext(Dispatchers.IO) { HomeSystemInfo.load(context.packageManager) }
            }
            ConfigManager.serviceState.collectLatest { service ->
                repeat(6) { attempt ->
                    val snapshot = withContext(Dispatchers.IO) { XposedState.snapshot(service) }
                    status = snapshot
                    if (service == null || snapshot.active || attempt == 5) return@collectLatest
                    delay(500)
                }
            }
        }
    }

    Column(
        modifier = modifier.padding(horizontal = 12.dp).padding(top = 12.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(12.dp),
    ) {
        HomeUpdateCard(labels)
        StatusHeroCard(status.active, enabled, labels)
        Card(modifier = Modifier.fillMaxWidth()) {
            LiquidSwitchPreference(
                title = strings.masterSwitch,
                summary = if (safetyBlocked && systemTheme) {
                    language.pick(
                        "启动保护曾停用模块。重新开启后将同步系统主题图标。",
                        "起動保護によって MonoIcon が無効になっていました。有効にするとシステムテーマのアイコンを同期します。",
                        "Startup protection previously disabled MonoIcon. Turn it on to sync theme icons.",
                    )
                } else if (safetyBlocked) {
                    language.pick(
                        "安全模式已自动停用模块：检测到桌面短命重启。重新开启主开关并重启作用域可重试。",
                        "セーフモードにより、ランチャーの短時間での再起動を検出したためモジュールが自動的に無効になりました。マスタースイッチを有効にしてスコープを再起動すると、再試行できます。",
                        "Safety mode disabled the module after an early launcher restart. Enable the master switch and restart the scope to retry.",
                    )
                } else strings.masterSwitchSummary,
                startAction = {
                    Icon(
                        Icons.Rounded.PowerSettingsNew,
                        contentDescription = null,
                        modifier = Modifier.padding(end = 6.dp),
                        tint = colorScheme.onBackground,
                    )
                },
                checked = enabled,
                enabled = !safetyBusy,
                onCheckedChange = { value ->
                    safetyBusy = true
                    safetyError = false
                    scope.launch {
                        try {
                            withContext(Dispatchers.IO) {
                                if (value) LauncherSafety.enable(context) else ConfigManager.setEnabled(false)
                            }
                            restartHint = true
                            logi("MonoIcon.Home", "master switch=$value")
                        } catch (cancelled: CancellationException) {
                            throw cancelled
                        } catch (_: Exception) {
                            safetyError = true
                        } finally {
                            enabled = ConfigManager.isEnabledFromUi()
                            safetyBlocked = ConfigManager.isSafetyBlockedFromUi()
                            safetyBusy = false
                        }
                    }
                },
            )
            if (!systemTheme) Text(
                text = language.pick(
                    "启动保护始终开启：启用后桌面未能存活 30 秒，将在下次启动时自动停用模块。",
                    "起動保護は常に有効です。有効化後 30 秒以内にランチャーが終了した場合、次回起動時にモジュールが自動的に無効になります。",
                    "Startup protection is always on: if the launcher exits within 30 seconds of activation, the module is disabled on the next start.",
                ),
                style = MiuixTheme.textStyles.footnote1,
                color = colorScheme.onSurfaceVariantSummary,
                modifier = Modifier.padding(horizontal = 16.dp).padding(bottom = 12.dp),
            )
            if (safetyError) Text(
                text = language.pick(
                    "无法安全恢复，请授予 MonoIcon root 权限后重试。",
                    "安全に復旧できません。MonoIcon に root 権限を付与してから、もう一度お試しください。",
                    "Unable to retry safely. Grant MonoIcon root access and try again.",
                ),
                color = colorScheme.error,
                modifier = Modifier.padding(horizontal = 16.dp).padding(bottom = 12.dp),
            )
            if (restartHint) Text(
                text = if (systemTheme) {
                    language.pick(
                        "桌面主题图标将自动同步。如果通知图标未更新，请重启系统界面。",
                        "ランチャーのテーマアイコンは自動的に同期されます。通知アイコンが更新されない場合は、System UI を再起動してください。",
                        "Launcher theme icons sync automatically. Restart System UI if notification icons have not updated.",
                    )
                } else strings.restartHint,
                style = MiuixTheme.textStyles.footnote1,
                color = colorScheme.primary,
                modifier = Modifier.padding(horizontal = 16.dp).padding(bottom = 12.dp),
            )
            if (themeArchiveAvailable) {
                LauncherIconRefreshPreference(enabled, safetyBusy, labels)
            }
        }
        SystemInfoCards(systemInfo, status.frameworkVersion, labels)
    }
}

@Composable
private fun LauncherIconRefreshPreference(moduleEnabled: Boolean, switching: Boolean, labels: HomeLabels) {
    val context = LocalContext.current.applicationContext
    val scope = rememberCoroutineScope()
    val service by ConfigManager.serviceState.collectAsStateWithLifecycle()
    val paused by HyperOs4ThemeSync.conflict.collectAsStateWithLifecycle()
    var requesting by remember { mutableStateOf(false) }
    LiquidArrowPreference(
        title = labels.refreshLauncherIcons,
        summary = when {
            service == null -> labels.refreshNeedsLsposed
            !moduleEnabled -> labels.refreshNeedsModule
            paused -> labels.refreshPaused
            else -> null
        },
        startAction = {
            Icon(
                Icons.Rounded.Refresh,
                contentDescription = null,
                modifier = Modifier.padding(end = 6.dp),
                tint = colorScheme.onBackground,
            )
        },
        modifier = Modifier.testTag("home-refresh-launcher-icons"),
        enabled = service != null && moduleEnabled && !switching && !paused && !requesting,
        onClick = {
            requesting = true
            scope.launch {
                try {
                    val accepted = withContext(Dispatchers.IO) { HyperOs4ThemeSync.requestIconRefresh(context) }
                    val message = if (accepted) labels.refreshRequested else labels.refreshFailed
                    Toast.makeText(context, message, Toast.LENGTH_SHORT).show()
                } finally {
                    requesting = false
                }
            }
        },
    )
}

/** KernelSU's intrinsic card, clipped corner icon and text offsets. */
@Composable
private fun StatusHeroCard(active: Boolean, enabled: Boolean, labels: HomeLabels) {
    val strings = LocalStrings.current
    val version = labels.version + formatVersion(BuildConfig.VERSION_NAME, BuildConfig.VERSION_CODE.toLong())
    val cardModifier = Modifier.fillMaxWidth().testTag("home-status-hero")
    if (!active) {
        Card(modifier = cardModifier) {
            BasicComponent(
                title = strings.inactive,
                summary = "${labels.activateHint}\n$version",
                startAction = {
                    Icon(
                        Icons.Rounded.ErrorOutline,
                        contentDescription = null,
                        modifier = Modifier.padding(end = 6.dp),
                        tint = colorScheme.onBackground,
                    )
                },
            )
        }
        return
    }
    Row(
        modifier = Modifier.fillMaxWidth().height(IntrinsicSize.Min),
        verticalAlignment = Alignment.CenterVertically,
    ) {
        Card(
            modifier = cardModifier,
            colors = CardDefaults.defaultColors(
                color = when {
                    isDynamicColor -> colorScheme.secondaryContainer
                    colorScheme.surface.luminance() < 0.5f -> Color(0xFF1A3825)
                    else -> Color(0xFFDFFAE4)
                },
            ),
        ) {
            Box {
                Box(
                    modifier = Modifier.fillMaxSize().offset(27.dp, 31.dp),
                    contentAlignment = Alignment.BottomEnd,
                ) {
                    Icon(
                        modifier = Modifier.size(110.dp),
                        imageVector = Icons.Rounded.CheckCircleOutline,
                        tint = if (isDynamicColor) colorScheme.primary.copy(alpha = 0.8f) else Color(0xFF36D167),
                        contentDescription = null,
                    )
                }
                Box(
                    modifier = Modifier.fillMaxSize().padding(16.dp, 10.dp),
                    contentAlignment = Alignment.BottomStart,
                ) {
                    Text(text = "MonoIcon", fontSize = 16.sp, fontWeight = FontWeight.Medium)
                }
                Box(
                    modifier = Modifier.fillMaxSize().padding(16.dp, 14.dp),
                    contentAlignment = Alignment.TopStart,
                ) {
                    Column {
                        Text(
                            text = if (enabled) labels.working else "${strings.active} [${labels.moduleDisabled}]",
                            fontSize = 22.sp,
                            fontWeight = FontWeight.SemiBold,
                        )
                        Spacer(Modifier.height(1.dp))
                        Text(text = version, fontSize = 15.sp)
                    }
                }
            }
        }
    }
}

@Composable
private fun SystemInfoCards(systemInfo: HomeSystemInfo, lsposedVersion: String, labels: HomeLabels) {
    val wallpaperColorMode by ConfigManager.wallpaperColorMode.collectAsStateWithLifecycle()
    val wallpaperColorStrings = rememberWallpaperColorSourceStrings()
    @Composable
    fun InfoText(icon: ImageVector, title: String, content: String, bottomPadding: Dp = 24.dp) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(bottom = bottomPadding),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            Icon(imageVector = icon, contentDescription = null, modifier = Modifier.padding(end = 12.dp).size(24.dp), tint = colorScheme.onSurface)
            Column {
                Text(text = title, fontSize = MiuixTheme.textStyles.headline1.fontSize, fontWeight = FontWeight.Medium, color = colorScheme.onSurface)
                Text(text = content, fontSize = MiuixTheme.textStyles.body2.fontSize, color = colorScheme.onSurfaceVariantSummary, modifier = Modifier.padding(top = 2.dp))
            }
        }
    }
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(16.dp)) {
            InfoText(Icons.Rounded.Tag, labels.lsposedVersion, lsposedVersion)
            InfoText(Icons.Rounded.Dashboard, labels.systemUiVersion, systemInfo.systemUiVersion)
            InfoText(Icons.Rounded.Home, labels.launcherVersion, systemInfo.launcherVersion)
            InfoText(Icons.Rounded.DeveloperBoard, labels.systemFrameworkVersion, systemInfo.systemFrameworkVersion)
            InfoText(Icons.Rounded.Smartphone, labels.deviceModel, systemInfo.deviceModel)
            InfoText(
                icon = Icons.Rounded.Palette,
                title = wallpaperColorStrings.title,
                content = wallpaperColorStrings.modeName(wallpaperColorMode),
                bottomPadding = 0.dp,
            )
        }
    }
}

/** KernelSU's update notice animation, warning colors and sink press feedback. */
@Composable
private fun HomeUpdateCard(labels: HomeLabels) {
    val update by AppUpdateChecker.state.collectAsState()
    val release = update.availableRelease
    var showDetails by remember { mutableStateOf(false) }
    val uriHandler = LocalUriHandler.current
    AnimatedVisibility(visible = release != null, enter = fadeIn() + expandVertically(), exit = shrinkVertically() + fadeOut()) {
        Card(
            colors = CardDefaults.defaultColors(
                color = when {
                    isDynamicColor -> colorScheme.tertiaryContainer
                    colorScheme.surface.luminance() < 0.5f -> Color(0xFF3E2F1B)
                    else -> Color(0xFFFFF0DB)
                },
                contentColor = if (isDynamicColor) colorScheme.onTertiaryContainer else Color(0xFFF5A623),
            ),
            onClick = { showDetails = true },
            pressFeedbackType = PressFeedbackType.Sink,
        ) {
            Row(modifier = Modifier.fillMaxWidth().padding(16.dp), horizontalArrangement = Arrangement.SpaceBetween, verticalAlignment = Alignment.CenterVertically) {
                Text(text = "${labels.updateAvailable}: ${release?.name.orEmpty()}", fontSize = 14.sp)
            }
        }
    }
    LiquidDialog(
        show = showDetails && release != null,
        title = release?.name.orEmpty(),
        onDismissRequest = { showDetails = false },
        actions = {
            LiquidTextButton(
                text = labels.update,
                modifier = Modifier.fillMaxWidth(),
                primary = true,
                onClick = {
                    release?.url?.let { runCatching { uriHandler.openUri(it) } }
                    showDetails = false
                },
            )
            LiquidTextButton(
                text = labels.close,
                modifier = Modifier.fillMaxWidth(),
                onClick = { showDetails = false },
            )
        },
    ) {
        Text(
            text = release?.notes.orEmpty(),
            modifier = Modifier.fillMaxWidth(),
        )
    }
}

@Composable
private fun homeLabels() = HomeLabels(LocalStrings.current.uiLanguage)

private class HomeLabels(private val language: UiLanguage) {
    private fun text(zh: String, ja: String, en: String) = language.pick(zh, ja, en)
    val working = text("工作中", "動作中", "Working")
    val version = text("版本：", "バージョン: ", "Version: ")
    val moduleDisabled = text("模块已关闭", "モジュール無効", "Module disabled")
    val refreshLauncherIcons = text("刷新桌面图标", "ランチャーアイコンを再読み込み", "Refresh launcher icons")
    val refreshNeedsLsposed = text(
        "请先在 LSPosed 中启用 MonoIcon。",
        "先に LSPosed で MonoIcon を有効にしてください。",
        "Enable MonoIcon in LSPosed first.",
    )
    val refreshNeedsModule = text("启用模块后可刷新", "モジュールを有効にすると再読み込みできます", "Enable MonoIcon to refresh icons")
    val refreshPaused = text(
        "图标同步已暂停，请查看运行诊断。",
        "アイコンの同期が一時停止しています。実行時診断を確認してください。",
        "Icon syncing is paused. See Diagnostics for details.",
    )
    val refreshRequested = text(
        "已请求刷新桌面图标",
        "ランチャーアイコンの再読み込みを受け付けました",
        "Launcher icon refresh requested",
    )
    val refreshFailed = text(
        "未能请求刷新，请查看运行诊断。",
        "再読み込みをリクエストできませんでした。実行時診断を確認してください。",
        "Could not request a refresh. See Diagnostics for details.",
    )
    val lsposedVersion = text("LSPosed版本", "LSPosed バージョン", "LSPosed version")
    val systemUiVersion = text("系统界面版本", "System UI バージョン", "System UI version")
    val launcherVersion = text("桌面版本", "ランチャーのバージョン", "Launcher version")
    val systemFrameworkVersion = text("系统框架版本", "システムフレームワークのバージョン", "System framework version")
    val deviceModel = text("设备型号", "端末機種", "Device model")
    val close = text("关闭", "閉じる", "Close")
    val activateHint = text(
        "在 LSPosed 中启用 MonoIcon 并激活作用域",
        "LSPosed で MonoIcon とそのスコープを有効にしてください",
        "Enable MonoIcon and its scope in LSPosed",
    )
    val updateAvailable = text("发现新版本", "新しいバージョンがあります", "New version available")
    val update = text("更新", "更新", "Update")
}

private fun UiLanguage.pick(zh: String, ja: String, en: String): String = when (this) {
    UiLanguage.CHINESE -> zh
    UiLanguage.JAPANESE -> ja
    UiLanguage.ENGLISH -> en
}

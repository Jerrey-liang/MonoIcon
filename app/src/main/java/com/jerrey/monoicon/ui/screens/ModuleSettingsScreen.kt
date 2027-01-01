// Adapted from KernelSU SettingsMiuix (GPL-3.0-or-later).
package com.jerrey.monoicon.ui.screens

import android.widget.Toast
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.BugReport
import androidx.compose.material.icons.rounded.Info
import androidx.compose.material.icons.rounded.Language
import androidx.compose.material.icons.rounded.Palette
import androidx.compose.material.icons.rounded.Science
import androidx.compose.material.icons.rounded.Search
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material.icons.rounded.VisibilityOff
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.unit.dp
import com.jerrey.monoicon.config.ConfigManager
import com.jerrey.monoicon.hook.HyperOs4Environment
import com.jerrey.monoicon.logging.LogcatLogger
import com.jerrey.monoicon.logging.logi
import com.jerrey.monoicon.logging.logw
import com.jerrey.monoicon.ui.AppLanguage
import com.jerrey.monoicon.ui.LocalStrings
import com.jerrey.monoicon.ui.liquid.LiquidSwitchPreference
import com.jerrey.monoicon.ui.settings.LauncherIconPreference
import com.jerrey.monoicon.ui.settings.SendLogDialog
import com.jerrey.monoicon.ui.settings.settingsText
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import top.yukonga.miuix.kmp.basic.BasicComponent
import top.yukonga.miuix.kmp.basic.Card
import top.yukonga.miuix.kmp.basic.Icon
import com.jerrey.monoicon.ui.liquid.LiquidArrowPreference
import com.jerrey.monoicon.ui.liquid.LiquidDropdownPreference
import top.yukonga.miuix.kmp.theme.MiuixTheme

@Composable
fun ModuleSettingsScreen(
    language: AppLanguage,
    onLanguageChange: (AppLanguage) -> Unit,
    modifier: Modifier = Modifier,
    onTitleBottomPositioned: ((Int) -> Unit)? = null,
    onOpenTheme: () -> Unit = {},
    onOpenAbout: () -> Unit = {},
    onOpenLogs: () -> Unit = {},
) {
    val strings = LocalStrings.current
    val context = LocalContext.current
    var hideLauncherIcon by remember(context) { mutableStateOf(LauncherIconPreference.isHidden(context)) }
    val launcherIconError = settingsText("settings_hide_launcher_icon_error")
    val verbose by LogcatLogger.verbose.collectAsStateWithLifecycle()
    var showSendLogDialog by rememberSaveable { mutableStateOf(false) }

    Column(modifier = modifier.padding(horizontal = 12.dp)) {
        Card(modifier = Modifier.padding(top = 12.dp).fillMaxWidth()) {
            LiquidArrowPreference(
                title = settingsText("settings_theme"),
                summary = settingsText("settings_theme_summary"),
                startAction = { SettingsIcon(Icons.Rounded.Palette) },
                onClick = onOpenTheme,
            )
            LiquidDropdownPreference(
                title = strings.language,
                summary = strings.languageSummary,
                items = listOf(strings.languageSystem, strings.languageChinese, strings.languageEnglish, strings.languageJapanese),
                startAction = { SettingsIcon(Icons.Rounded.Language) },
                selectedIndex = language.ordinal,
                onSelectedIndexChange = { index ->
                    val option = AppLanguage.entries[index]
                    ConfigManager.setLanguage(option.id)
                    onLanguageChange(option)
                    logi("MonoIcon.Settings", "language=${option.id}")
                },
            )
            LiquidSwitchPreference(
                title = settingsText("settings_hide_launcher_icon"),
                summary = settingsText("settings_hide_launcher_icon_summary"),
                startAction = { SettingsIcon(Icons.Rounded.VisibilityOff) },
                modifier = Modifier.testTag("hide-launcher-icon"),
                checked = hideLauncherIcon,
                onCheckedChange = { hidden ->
                    runCatching { LauncherIconPreference.setHidden(context, hidden) }
                        .onSuccess { hideLauncherIcon = hidden }
                        .onFailure {
                            logw("MonoIcon.Settings", "Launcher icon update failed: ${it.message}")
                            Toast.makeText(context, launcherIconError, Toast.LENGTH_SHORT).show()
                        }
                },
            )
        }
        Card(modifier = Modifier.padding(vertical = 12.dp).fillMaxWidth()) {
            LiquidSwitchPreference(
                title = settingsText("verbose_logging"),
                summary = settingsText("verbose_logging_summary"),
                startAction = { SettingsIcon(Icons.Rounded.BugReport) },
                modifier = Modifier.testTag("verbose-logging"),
                checked = verbose,
                onCheckedChange = ConfigManager::setVerboseLogging,
            )
            LiquidArrowPreference(
                title = settingsText("send_log"),
                startAction = { SettingsIcon(Icons.Rounded.BugReport) },
                onClick = { showSendLogDialog = true },
            )
            LiquidArrowPreference(
                title = strings.about,
                startAction = { SettingsIcon(Icons.Rounded.Info) },
                onClick = onOpenAbout,
            )
        }
        if (HyperOs4Environment.isVersion3()) DrawerExperimentSettings()
    }
    SendLogDialog(
        show = showSendLogDialog,
        onDismissRequest = { showSendLogDialog = false },
        onOpenLogs = onOpenLogs,
    )
}

@Composable
private fun DrawerExperimentSettings() {
    val service by ConfigManager.serviceState.collectAsStateWithLifecycle()
    var experiments by remember(service) { mutableStateOf(ConfigManager.drawerExperimentsFromUi()) }
    Card(modifier = Modifier.padding(bottom = 12.dp).fillMaxWidth().testTag("drawer-experiments")) {
        BasicComponent(
            title = settingsText("experiments"),
            summary = settingsText("experiments_summary"),
            startAction = { SettingsIcon(Icons.Rounded.Science) },
        )
        LiquidSwitchPreference(
            title = settingsText("drawer_prewarm"),
            summary = settingsText("drawer_prewarm_summary"),
            startAction = { SettingsIcon(Icons.Rounded.Speed) },
            modifier = Modifier.testTag("drawer-prewarm"),
            checked = experiments.prewarm,
            onCheckedChange = {
                ConfigManager.setDrawerPrewarm(it)
                experiments = experiments.copy(prewarm = it)
            },
        )
        LiquidSwitchPreference(
            title = settingsText("drawer_suggestions"),
            summary = settingsText("drawer_suggestions_summary"),
            startAction = { SettingsIcon(Icons.Rounded.Search) },
            modifier = Modifier.testTag("drawer-suggestions"),
            checked = experiments.suggestions,
            onCheckedChange = {
                ConfigManager.setDrawerSuggestions(it)
                experiments = experiments.copy(suggestions = it)
            },
        )
    }
}

@Composable
private fun SettingsIcon(icon: ImageVector) {
    Icon(icon, contentDescription = null, modifier = Modifier.padding(end = 6.dp), tint = MiuixTheme.colorScheme.onBackground)
}

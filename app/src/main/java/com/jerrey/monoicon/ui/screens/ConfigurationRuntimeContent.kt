// Cards and preference layout follow KernelSU SettingsMiuix, GPL-3.0-or-later.
package com.jerrey.monoicon.ui.screens

import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.selection.SelectionContainer
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Refresh
import androidx.compose.material.icons.rounded.Restore
import androidx.compose.material.icons.rounded.Wallpaper
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontFamily
import androidx.compose.ui.unit.dp
import com.jerrey.monoicon.hook.ThemeSyncReport
import com.jerrey.monoicon.hook.ThemeSyncStage
import com.jerrey.monoicon.ui.LocalStrings
import com.jerrey.monoicon.ui.UiLanguage
import com.jerrey.monoicon.ui.uiLanguage
import top.yukonga.miuix.kmp.basic.BasicComponent
import top.yukonga.miuix.kmp.basic.Card
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.Text
import com.jerrey.monoicon.ui.liquid.LiquidArrowPreference
import top.yukonga.miuix.kmp.theme.MiuixTheme
import java.text.DateFormat
import java.util.Date

@Composable
internal fun ConfigurationRuntimeContent(
    runtime: ConfigurationRuntime,
    loading: Boolean,
    error: String,
    onRefresh: () -> Unit,
    themeStatus: ThemeSyncReport,
    themeConflict: Boolean,
    onAcceptTheme: () -> Unit,
    canRecoverOriginal: Boolean,
    onRecoverOriginal: () -> Unit,
    themeUpdatedAt: Long = 0,
    themeHistorical: Boolean = false,
    archiveOnly: Boolean = false,
    progress: ThemeSyncStage? = null,
) {
    val language = LocalStrings.current.uiLanguage
    fun word(zh: String, ja: String, en: String) = language.pick(zh, ja, en)
    val environment = runtime.environment
    Card(Modifier.padding(top = 12.dp).fillMaxWidth().testTag("configuration-environment")) {
        BasicComponent(
            title = word("运行环境", "実行時環境", "Runtime environment"),
            summary = buildString {
                append(environment.system.ifBlank { word("系统版本未知", "システムバージョンが不明", "System version unavailable") })
                append("\n${word("系统桌面", "ランチャー", "Launcher")}: ${environment.launcher.ifBlank { "—" }}")
                append("\n${word("桌面类型", "ランチャーの種類", "Launcher type")}: ")
                append(when (environment.engine) {
                    LauncherEngine.JAVA -> "Java (ART)"
                    LauncherEngine.NATIVE -> word("原生", "ネイティブ", "Native")
                    LauncherEngine.UNKNOWN -> word("未知", "不明", "Unknown")
                })
                append("\nAndroid API ${environment.sdk}")
                append("\n${word("处理器架构", "ABI", "ABI")}: ${environment.abi}")
                append("\n${word("模块", "モジュール", "Module")}: ${if (runtime.enabled) word("已启用", "有効", "Enabled") else word("已停用", "無効", "Disabled")}")
                if (runtime.safetyBlocked) append("\n${word("启动保护已停用模块", "起動保護により無効", "Disabled by startup protection")}")
            },
        )
        LiquidArrowPreference(
            title = word("刷新运行信息", "実行時情報を更新", "Refresh runtime information"),
            summary = if (loading) word("正在请求宿主进程状态…", "ホストプロセスの状態を要求しています…", "Requesting host process reports…")
                else word("查看当前运行的 Hook 安装与触发情况", "インストール済みのフックと実行状況を確認します", "See which hooks are installed and which have run"),
            startAction = { Icon(Icons.Rounded.Refresh, null, Modifier.padding(end = 6.dp),
                tint = MiuixTheme.colorScheme.onBackground) },
            enabled = !loading,
            onClick = onRefresh,
        )
        if (error.isNotBlank()) Text(error, color = MiuixTheme.colorScheme.error,
            modifier = Modifier.padding(horizontal = 16.dp).padding(bottom = 12.dp))
    }

    if (environment.isHyperOs4) {
        val report = themeStatus.takeIf { environment.themeArchiveAvailable }
        Card(Modifier.padding(top = 12.dp).fillMaxWidth().testTag("hyperos4-icon-compatibility")) {
            BasicComponent(
                title = word("系统主题图标", "システムテーマのアイコン", "System theme icons"),
                summary = when {
                    report == null -> word("当前 Android 用户或运行环境不支持主题归档", "現在の Android ユーザーまたは実行環境ではテーマアーカイブを利用できません", "Theme archive unavailable in this Android user or environment")
                    progress != null -> word("正在同步主题图标", "テーマアイコンを同期中", "Syncing theme icons")
                    else -> buildString {
                        if (themeHistorical) append(word("上次运行 · ", "前回の実行 · ", "Previous session · "))
                        append(if (archiveOnly && report.state == "active")
                            word("已检查归档，当前已应用。此次未重新生成图标。", "適用中のアーカイブを確認しました。アイコンの再生成は行っていません。", "Active archive verified. No icons were regenerated.")
                        else themeStatusText(report.state, language))
                        if (themeUpdatedAt > 0) append("\n" + DateFormat.getDateTimeInstance().format(Date(themeUpdatedAt)))
                    }
                },
            )
            (if (report != null) progress ?: report.stage else null)?.let { stage ->
                BasicComponent(
                    title = word("同步阶段", "同期の段階", "Sync stage"),
                    summary = themeSyncStageText(stage, language),
                )
            }
            report?.cause?.takeIf { progress == null && it.isNotBlank() }?.let { cause ->
                SelectionContainer {
                    BasicComponent(title = word("原因", "原因", "Cause"), summary = cause)
                }
            }
            if (environment.themeArchiveAvailable && canRecoverOriginal) {
                LiquidArrowPreference(
                    title = word("恢复原主题图标", "元のテーマアイコンに戻す", "Restore original theme icons"),
                    summary = word("从备份恢复图标，并关闭 MonoIcon", "バックアップからアイコンを復元し、MonoIcon を無効にします", "Restore icons from the backup and turn off MonoIcon"),
                    startAction = { Icon(Icons.Rounded.Restore, null, Modifier.padding(end = 6.dp),
                        tint = MiuixTheme.colorScheme.onBackground) },
                    onClick = onRecoverOriginal,
                )
            }
            if (environment.themeArchiveAvailable && runtime.enabled && themeConflict && !canRecoverOriginal) {
                LiquidArrowPreference(
                    title = word("在当前主题上应用 MonoIcon", "現在のテーマに MonoIcon を適用", "Apply MonoIcon to the current theme"),
                    summary = word("停用 MonoIcon 时将恢复到这个主题", "MonoIcon を無効にすると、このテーマに戻ります", "Disabling MonoIcon will restore this theme"),
                    startAction = { Icon(Icons.Rounded.Wallpaper, null, Modifier.padding(end = 6.dp),
                        tint = MiuixTheme.colorScheme.onBackground) },
                    onClick = onAcceptTheme,
                )
            }
        }
    }

    ProcessReports(runtime.processes, language)
}

// Sync progress can update many times per job. Keep the much larger hook tree skippable.
@Composable
private fun ProcessReports(processes: List<RuntimeHookProcess>, language: UiLanguage) {
    fun word(zh: String, ja: String, en: String) = language.pick(zh, ja, en)
    processes.forEach { process ->
        Card(Modifier.padding(top = 12.dp).fillMaxWidth().testTag("configuration-process-${process.name}")) {
            BasicComponent(title = process.name,
                summary = buildString {
                    append(if (process.current) word("已收到本次运行报告", "今回の実行時レポートを受信しました", "Received a current runtime report")
                        else word("尚未收到本次运行报告，以下为历史记录或未知状态", "今回のレポートはまだ届いていません。以下は過去の記録または不明な状態です。", "No current reply. Entries below are historical or unknown."))
                    process.pid?.let { append("\nPID $it") }
                    if (process.capturedAtMillis > 0) append("\n${word("上报时间", "報告時刻", "Reported at")}: " +
                        DateFormat.getDateTimeInstance().format(Date(process.capturedAtMillis)))
                    if (process.detail.isNotBlank()) append("\n${process.detail}")
                })
            process.points.forEach { point ->
                val status = (if (!process.current && point.status.lowercase() != "unknown")
                    word("历史：", "過去: ", "Previous: ") else "") + hookStatusText(point.status, point.hit, language)
                val bad = point.status.equals("failed", ignoreCase = true)
                val successful = point.status.equals("installed", ignoreCase = true)
                val color = when {
                    !process.current -> MiuixTheme.colorScheme.onSurfaceVariantSummary
                    bad -> MiuixTheme.colorScheme.error
                    successful -> MiuixTheme.colorScheme.primary
                    else -> MiuixTheme.colorScheme.onSurfaceVariantSummary
                }
                Column(Modifier.testTag("configuration-hook-${process.name}-${point.group}-${point.id}")) {
                    BasicComponent(title = point.id,
                        summary = buildString {
                            append(point.group)
                            if (point.member.isNotBlank() && point.member != point.id) append("\n${point.member}")
                            if (point.detail.isNotBlank()) append("\n${point.detail}")
                        },
                        endActions = { Text(status, color = color, style = MiuixTheme.textStyles.footnote1) })
                    if (point.fields.isNotEmpty()) DiagnosticFields(point.fields, language)
                }
            }
        }
    }
}

private fun themeStatusText(state: String, language: UiLanguage): String {
    fun word(zh: String, ja: String, en: String) = language.pick(zh, ja, en)
    return when (state) {
        "active" -> word("主题图标已同步", "テーマアイコンを同期しました", "Theme icons synced")
        "inactive" -> word("当前未应用 MonoIcon 主题图标", "MonoIcon のテーマアイコンは適用されていません", "No MonoIcon theme icons are applied")
        "conflict" -> word("系统主题图标已变化，MonoIcon 已暂停同步", "システムテーマのアイコンが変更されたため、MonoIcon は同期を一時停止しました", "System theme icons changed. MonoIcon paused syncing.")
        "rejected" -> word("系统校验拒绝了主题归档，图标同步已暂停。",
            "HyperOS がテーマアーカイブを拒否したため、アイコンの同期を一時停止しました。",
            "HyperOS rejected the theme archive. Icon syncing is paused.")
        "refresh" -> word("未确认系统已刷新主题图标", "HyperOS によるテーマアイコンの更新を確認できませんでした", "HyperOS did not confirm the theme icon refresh")
        "interrupted" -> word("本次同步已中断，等待重试", "同期が中断され、再試行を待っています", "Sync interrupted, waiting for retry")
        "error" -> word("主题图标同步失败", "テーマアイコンの同期に失敗しました", "Theme icon sync failed")
        else -> word("正在等待主题图标同步", "テーマアイコンの同期を待機しています", "Waiting to sync theme icons")
    }
}

private fun themeSyncStageText(stage: ThemeSyncStage, language: UiLanguage): String {
    fun word(zh: String, ja: String, en: String) = language.pick(zh, ja, en)
    return when (stage) {
        ThemeSyncStage.SCHEDULE -> word("安排同步任务", "同期ジョブをスケジュールしています", "Scheduling sync")
        ThemeSyncStage.DELIVER_JOB -> word("处理同步任务", "同期ジョブを処理しています", "Processing the sync job")
        ThemeSyncStage.CHECK_ARCHIVE -> word("检查主题归档", "テーマアーカイブを確認しています", "Checking the theme archive")
        ThemeSyncStage.ADOPT_THEME -> word("确认当前主题", "現在のテーマを確定しています", "Accepting the current theme")
        ThemeSyncStage.READ_WALLPAPER -> word("读取壁纸配色", "壁紙の配色を読み取っています", "Reading wallpaper colors")
        ThemeSyncStage.PREPARE_RENDER -> word("准备生成图标", "アイコンの生成を準備しています", "Preparing to render icons")
        ThemeSyncStage.RENDER_ICONS -> word("生成普通图标", "通常のアイコンを生成しています", "Rendering standard icons")
        ThemeSyncStage.INSTALL_ICONS -> word("写入普通图标", "通常のアイコンを書き込んでいます", "Installing standard icons")
        ThemeSyncStage.REFRESH_ICONS -> word("刷新普通图标", "通常のアイコンを更新しています", "Refreshing standard icons")
        ThemeSyncStage.READ_LARGE_ICON_CATALOG -> word("读取大图标列表", "大型アイコンの一覧を読み取っています", "Reading the large icon catalog")
        ThemeSyncStage.RENDER_LARGE_ICONS -> word("生成大图标", "大型アイコンを生成しています", "Rendering large icons")
        ThemeSyncStage.INSTALL_LARGE_ICONS -> word("写入大图标", "大型アイコンを書き込んでいます", "Installing large icons")
        ThemeSyncStage.REFRESH_LARGE_ICONS -> word("刷新大图标", "大型アイコンを更新しています", "Refreshing large icons")
        ThemeSyncStage.RESTORE_ICONS -> word("恢复普通图标", "通常のアイコンを復元しています", "Restoring standard icons")
        ThemeSyncStage.RESTORE_LARGE_ICONS -> word("恢复大图标", "大型アイコンを復元しています", "Restoring large icons")
        ThemeSyncStage.RECOVER_ORIGINAL -> word("从备份恢复原主题图标", "バックアップから元のテーマアイコンを復元しています", "Recovering original theme icons from backup")
        ThemeSyncStage.VERIFY_SYSTEM_THEME -> word("系统校验主题归档", "HyperOS によるテーマアーカイブの検証", "HyperOS theme archive verification")
        ThemeSyncStage.SAVE_SYNC_STATE -> word("保存同步状态", "同期状態を保存しています", "Saving sync state")
    }
}

@Composable
private fun DiagnosticFields(fields: List<Pair<String, String>>, language: UiLanguage) {
    SelectionContainer {
        Text(fields.joinToString("\n") { (name, value) -> "${fieldLabel(name, language)}: $value" },
            style = MiuixTheme.textStyles.footnote1.copy(fontFamily = FontFamily.Monospace),
            color = MiuixTheme.colorScheme.onSurfaceVariantSummary,
            modifier = Modifier.padding(horizontal = 16.dp).padding(bottom = 12.dp))
    }
}

private fun fieldLabel(key: String, language: UiLanguage): String = when (language) {
    UiLanguage.ENGLISH -> key
    UiLanguage.CHINESE -> when (key) {
        "required" -> "必需点位"
        "firstHitElapsedMs" -> "首次触发（开机毫秒）"
        else -> key
    }
    UiLanguage.JAPANESE -> when (key) {
        "required" -> "必須ポイント"
        "firstHitElapsedMs" -> "初回トリガー（起動後ミリ秒）"
        else -> key
    }
}

internal fun hookStatusText(status: String, hit: Boolean?, language: UiLanguage): String {
    fun word(zh: String, ja: String, en: String) = language.pick(zh, ja, en)
    return when (status.lowercase()) {
        "installed" -> when (hit) {
            true -> word("已安装并触发", "実行確認済み", "Installed and observed")
            false -> word("已安装，尚未触发", "インストール済み、初回実行を待機中", "Installed, awaiting first hit")
            null -> word("已安装", "インストール済み", "Installed")
        }
        "failed" -> word("安装失败", "インストールに失敗", "Installation failed")
        "skipped" -> word("已跳过", "スキップ済み", "Skipped")
        else -> word("尚未上报", "未報告", "Not reported")
    }
}

private fun UiLanguage.pick(zh: String, ja: String, en: String): String = when (this) {
    UiLanguage.CHINESE -> zh
    UiLanguage.JAPANESE -> ja
    UiLanguage.ENGLISH -> en
}

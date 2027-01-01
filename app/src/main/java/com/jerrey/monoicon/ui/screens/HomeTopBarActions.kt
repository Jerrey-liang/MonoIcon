// Adapted from KernelSU RebootListPopupMiuix.
// GPL-3.0-or-later.
package com.jerrey.monoicon.ui.screens

import android.widget.Toast
import androidx.compose.foundation.layout.Box
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.RestartAlt
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import com.jerrey.monoicon.config.ConfigManager
import com.jerrey.monoicon.hook.HyperOs4Environment
import com.jerrey.monoicon.ui.LocalStrings
import com.jerrey.monoicon.ui.liquid.LiquidBarButton
import com.jerrey.monoicon.ui.liquid.LiquidOptionsPopup
import com.jerrey.monoicon.ui.liquid.MenuMotion
import com.jerrey.monoicon.ui.liquid.menuTrigger
import com.jerrey.monoicon.ui.restartScopedApps
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.theme.MiuixTheme

/** Restart menu for the launcher and System UI. */
@Composable
internal fun HomeTopBarActions(modifier: Modifier = Modifier) {
    val service by ConfigManager.serviceState.collectAsState()
    val strings = LocalStrings.current
    val context = LocalContext.current
    val coroutineScope = rememberCoroutineScope()
    var showMenu by remember { mutableStateOf(false) }
    var busy by remember { mutableStateOf(false) }
    val enabled = service != null && !busy
    LaunchedEffect(service) {
        if (service == null) showMenu = false
    }
    val restartBoth = if (HyperOs4Environment.isVersion4()) strings.restartLauncherAndSystemUi else strings.scopeRestart
    val options = listOf(
        restartBoth to listOf("com.miui.home", "com.android.systemui"),
        "${strings.restart} ${strings.scopeAppLauncher}" to listOf("com.miui.home"),
        "${strings.restart} ${strings.scopeAppSystemUi}" to listOf("com.android.systemui"),
    )
    fun launchRestart(packages: List<String>) {
        if (!enabled) return
        showMenu = false
        busy = true
        coroutineScope.launch {
            try {
                val success = withContext(Dispatchers.IO) {
                    runCatching { restartScopedApps(context.applicationContext, packages) }.getOrDefault(false)
                }
                Toast.makeText(
                    context,
                    if (success) strings.restartDone else strings.restartFailed,
                    Toast.LENGTH_SHORT,
                ).show()
            } finally {
                busy = false
            }
        }
    }
    Box {
        val menu = remember { MenuMotion() }
        LiquidBarButton(
            modifier = modifier.menuTrigger(menu),
            enabled = enabled,
            onClick = { showMenu = true },
            holdDownState = showMenu,
        ) {
            Icon(
                imageVector = Icons.Rounded.RestartAlt,
                contentDescription = if (busy) strings.restarting else restartBoth,
                tint = MiuixTheme.colorScheme.onBackground.copy(alpha = if (enabled) 1f else 0.5f),
            )
        }
        LiquidOptionsPopup(
            show = showMenu && enabled,
            motion = menu,
            items = options.map { it.first },
            onSelectedIndexChange = { index -> launchRestart(options[index].second) },
            onDismissRequest = { showMenu = false },
        )
    }
}

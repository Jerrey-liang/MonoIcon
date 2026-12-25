// Adapted from KernelSU (GPL-3.0-or-later), commit 2fe188310309bd7a7c9b5a80beed6f14469c6cd2.
package com.jerrey.monoicon.ui.settings

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.jerrey.monoicon.ui.liquid.LiquidDialog
import com.jerrey.monoicon.ui.liquid.LiquidTextButton
import com.jerrey.monoicon.ui.liquid.liquidGlass
import kotlin.math.roundToInt
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.basic.TextField
import top.yukonga.miuix.kmp.basic.TextFieldDefaults
import top.yukonga.miuix.kmp.theme.MiuixTheme.colorScheme

@Composable
fun ScaleDialog(
    show: Boolean,
    onDismissRequest: () -> Unit,
    volumeState: () -> Float,
    onVolumeChange: (Float) -> Unit,
) {
    val title = settingsText("settings_page_scale")
    val keyboard = LocalSoftwareKeyboardController.current
    var text by rememberSaveable { mutableStateOf((volumeState() * 100).roundToInt().toString()) }
    var wasOpen by rememberSaveable { mutableStateOf(show) }
    LaunchedEffect(show) {
        if (show && !wasOpen) text = (volumeState() * 100).roundToInt().toString()
        wasOpen = show
    }
    fun close() {
        keyboard?.hide()
        onDismissRequest()
    }
    fun applyScale() {
        val clamped = text.toIntOrNull()?.coerceIn(80, 110) ?: (volumeState() * 100).roundToInt()
        onVolumeChange(clamped / 100f)
        close()
    }
    LiquidDialog(
        show = show,
        title = title,
        summary = "80% - 110%",
        onDismissRequest = ::close,
        actions = {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                LiquidTextButton(settingsText("cancel"), onClick = ::close, modifier = Modifier.weight(1f))
                LiquidTextButton(settingsText("ok"), onClick = ::applyScale, modifier = Modifier.weight(1f), primary = true)
            }
        },
    ) {
        Box(Modifier.fillMaxWidth()) {
            Box(
                Modifier.matchParentSize().liquidGlass(
                    RoundedCornerShape(24.dp),
                    interactive = false,
                    tint = colorScheme.primary.copy(alpha = 0.05f),
                ),
            )
            TextField(
                value = text,
                onValueChange = { value -> if (value.all { it.isDigit() }) text = value },
                singleLine = true,
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number, imeAction = ImeAction.Done),
                keyboardActions = KeyboardActions(onDone = { applyScale() }),
                modifier = Modifier.fillMaxWidth().semantics { contentDescription = title },
                colors = TextFieldDefaults.textFieldColors(backgroundColor = Color.Transparent),
                cornerRadius = 24.dp,
                trailingIcon = {
                    Text("%", modifier = Modifier.padding(horizontal = 16.dp), color = colorScheme.onSurfaceVariantActions)
                },
            )
        }
    }
}

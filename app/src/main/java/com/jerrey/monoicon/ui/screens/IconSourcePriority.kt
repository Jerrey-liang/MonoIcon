package com.jerrey.monoicon.ui.screens

import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.size
import androidx.compose.runtime.Composable
import androidx.compose.runtime.key
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp
import com.jerrey.monoicon.config.IconSourceChain
import top.yukonga.miuix.kmp.basic.BasicComponent
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.IconButton
import top.yukonga.miuix.kmp.basic.Switch
import top.yukonga.miuix.kmp.icon.MiuixIcons
import top.yukonga.miuix.kmp.icon.extended.ExpandMore
import top.yukonga.miuix.kmp.theme.MiuixTheme

@Composable
internal fun IconSourcePriority(
    chain: IconSourceChain,
    tag: String,
    onChange: (IconSourceChain) -> Unit,
) {
    val words = rememberIconPreferencesStrings()
    chain.order.forEachIndexed { index, source ->
        key(source) {
            val name = words.sourceName(source)
            val sourceTag = "$tag-${source.id}"
            BasicComponent(
                title = name,
                modifier = Modifier.testTag(sourceTag),
                endActions = {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        MoveIconSourceButton(
                            up = true,
                            enabled = index > 0,
                            description = words.moveSource(source, up = true),
                            tag = "$sourceTag-up",
                            onClick = { onChange(chain.move(source, -1)) },
                        )
                        MoveIconSourceButton(
                            up = false,
                            enabled = index < chain.order.lastIndex,
                            description = words.moveSource(source, up = false),
                            tag = "$sourceTag-down",
                            onClick = { onChange(chain.move(source, 1)) },
                        )
                        Switch(
                            checked = source in chain.enabled,
                            onCheckedChange = { onChange(chain.withEnabled(source, it)) },
                            modifier = Modifier.testTag("$sourceTag-toggle").semantics { contentDescription = name },
                        )
                    }
                },
            )
        }
    }
}

@Composable
private fun MoveIconSourceButton(
    up: Boolean,
    enabled: Boolean,
    description: String,
    tag: String,
    onClick: () -> Unit,
) {
    IconButton(onClick = onClick, enabled = enabled, modifier = Modifier.size(48.dp).testTag(tag)) {
        Icon(
            imageVector = MiuixIcons.Regular.ExpandMore,
            contentDescription = description,
            modifier = Modifier.rotate(if (up) 180f else 0f),
            tint = MiuixTheme.colorScheme.onSurfaceVariantActions.copy(alpha = if (enabled) 1f else 0.38f),
        )
    }
}

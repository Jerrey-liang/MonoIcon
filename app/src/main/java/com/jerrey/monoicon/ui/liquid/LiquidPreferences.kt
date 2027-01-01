package com.jerrey.monoicon.ui.liquid

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.collectIsPressedAsState
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.graphics.CompositingStrategy
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import top.yukonga.miuix.kmp.basic.BasicComponent
import top.yukonga.miuix.kmp.basic.BasicComponentDefaults
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.icon.MiuixIcons
import top.yukonga.miuix.kmp.icon.extended.ChevronForward
import top.yukonga.miuix.kmp.theme.MiuixTheme

/** A settings row with Liquid Glass press feedback and the same arrow semantics as Miuix. */
@Composable
internal fun LiquidArrowPreference(
    title: String,
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    summary: String? = null,
    enabled: Boolean = true,
    startAction: @Composable (() -> Unit)? = null,
    endActions: (@Composable () -> Unit)? = null,
    insideMargin: PaddingValues = BasicComponentDefaults.InsideMargin,
    holdDownState: Boolean = false,
    bottomAction: (@Composable () -> Unit)? = null,
) {
    val interactions = remember { MutableInteractionSource() }
    val pressed by interactions.collectIsPressedAsState()
    val engaged = enabled && (pressed || holdDownState)
    val highlight = pressHighlight(engaged, enabled)
    val colors = MiuixTheme.colorScheme
    val track = rememberControlBackdrop(highlight > 0f, colors.surfaceContainer)
    val rtl = LocalLayoutDirection.current == LayoutDirection.Rtl
    BasicComponent(
        title = title,
        summary = summary,
        startAction = startAction,
        insideMargin = insideMargin,
        enabled = enabled,
        modifier = modifier
            .drawBehind {
                if (highlight > 0f) {
                    drawRoundRect(
                        colors.primary.copy(alpha = 0.06f * highlight),
                        cornerRadius = CornerRadius(size.height / 2f),
                    )
                }
            }
            .clickable(
                enabled = enabled,
                role = Role.Button,
                interactionSource = interactions,
                indication = null,
                onClick = onClick,
            ),
        bottomAction = bottomAction,
        endActions = {
            Row(verticalAlignment = Alignment.CenterVertically) {
                endActions?.invoke()
                Box(Modifier.size(28.dp).elasticPress(interactions, enabled), contentAlignment = Alignment.Center) {
                    if (highlight > 0f) {
                        Box(
                            Modifier.matchParentSize()
                                .recordControlTrack(track)
                                .background(colors.primary.copy(alpha = 0.16f * highlight), CircleShape),
                        )
                        if (track != null) {
                            Box(
                                Modifier.matchParentSize().graphicsLayer {
                                    compositingStrategy = CompositingStrategy.ModulateAlpha
                                    alpha = highlight
                                }.liquidGlass(
                                    CircleShape,
                                    profile = LiquidProfile.Button,
                                    backdrop = track,
                                    engaged = engaged,
                                ),
                            )
                        }
                    }
                    Icon(
                        imageVector = MiuixIcons.Regular.ChevronForward,
                        contentDescription = null,
                        modifier = Modifier.size(20.dp).graphicsLayer {
                            scaleX = if (rtl) -1f else 1f
                        },
                        tint = colors.onSurfaceVariantActions.copy(alpha = if (enabled) 1f else 0.38f),
                    )
                }
            }
        },
    )
}

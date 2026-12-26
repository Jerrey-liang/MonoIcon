package com.jerrey.monoicon.ui.liquid

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import top.yukonga.miuix.kmp.blur.Backdrop
import top.yukonga.miuix.kmp.theme.MiuixTheme

internal val LocalBarBackdrop = staticCompositionLocalOf<Backdrop?> { null }

/** The expanded search and dialog input have no bar behind them. Record their
 * own inset fill as a sibling, keeping the keyboard cursor out of the glass. */
@Composable
internal fun BoxScope.LiquidFieldSurface(focused: Boolean = false, page: Backdrop? = null) {
    val colors = MiuixTheme.colorScheme
    val track = rememberControlBackdrop(page == null, colors.surfaceContainer)
    if (track != null) {
        Box(
            Modifier.matchParentSize().recordControlTrack(track).background(
                Brush.verticalGradient(listOf(colors.surfaceContainerHigh, colors.surface)), CircleShape,
            ),
        )
    }
    Box(
        Modifier.matchParentSize().liquidGlass(
            CircleShape,
            profile = LiquidProfile.Pill,
            interactive = true,
            tint = colors.primary.copy(alpha = if (focused) 0.28f else 0.06f),
            backdrop = page ?: track,
        ),
    )
}

/** Sample the page behind the toolbar, keeping the glyph and its press feedback sharp. */
@Composable
internal fun LiquidBarButton(
    onClick: () -> Unit,
    modifier: Modifier = Modifier,
    enabled: Boolean = true,
    holdDownState: Boolean = false,
    content: @Composable () -> Unit,
) {
    CompositionLocalProvider(LocalLiquidBackdrop provides LocalBarBackdrop.current) {
        LiquidIconButton(onClick, modifier, enabled, holdDownState, content)
    }
}

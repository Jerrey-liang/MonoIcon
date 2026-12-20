package com.jerrey.monoicon.ui.screens

import androidx.compose.animation.animateColorAsState
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Error
import androidx.compose.material.icons.rounded.PauseCircle
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.draw.rotate
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.luminance
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.jerrey.monoicon.BuildConfig
import com.jerrey.monoicon.R
import com.jerrey.monoicon.ui.LocalStrings
import com.jerrey.monoicon.ui.formatVersion
import com.jerrey.monoicon.ui.liquid.glassSurface
import com.jerrey.monoicon.ui.liquid.rememberBlurBackdrop
import top.yukonga.miuix.kmp.basic.Card
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.blur.layerBackdrop
import top.yukonga.miuix.kmp.theme.MiuixTheme

@Composable
internal fun HomeStatusCard(
    active: Boolean,
    enabled: Boolean,
    labels: HomeLabels,
) {
    val strings = LocalStrings.current
    val title = when {
        !active -> strings.inactive
        enabled -> labels.working
        else -> "${strings.active} · ${labels.moduleDisabled}"
    }
    val version = labels.version + formatVersion(BuildConfig.VERSION_NAME, BuildConfig.VERSION_CODE.toLong())
    val colors = MiuixTheme.colorScheme
    val dark = colors.surface.luminance() < 0.5f
    val accent by animateColorAsState(
        when {
            !active -> if (dark) Color(0xFFFFBE68) else Color(0xFFAB5700)
            !enabled -> colors.onSurfaceVariantSummary
            else -> if (dark) Color(0xFF65E2B3) else Color(0xFF007955)
        },
        label = "Module status",
    )
    val symbol = when {
        !active -> Icons.Rounded.Error
        !enabled -> Icons.Rounded.PauseCircle
        else -> Icons.Rounded.CheckCircle
    }

    Card(Modifier.fillMaxWidth().testTag("home-status-hero")) {
        Column(
            Modifier.fillMaxWidth().drawWithCache {
                val end = if (layoutDirection == LayoutDirection.Ltr) size.width else 0f
                val glow = Brush.radialGradient(
                    listOf(accent.copy(0.28f), accent.copy(0f)),
                    center = Offset(end, 0f),
                    radius = 240.dp.toPx(),
                )
                onDrawBehind { drawRect(glow) }
            }.padding(horizontal = 18.dp, vertical = 16.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(5.dp)) {
                    Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        Icon(symbol, contentDescription = null, modifier = Modifier.size(22.dp), tint = accent)
                        Text(title, fontSize = 22.sp, fontWeight = FontWeight.SemiBold, color = colors.onSurface)
                    }
                    Text(version, style = MiuixTheme.textStyles.body2, color = colors.onSurfaceVariantSummary)
                }
                StatusMark(accent)
            }
            if (!active) {
                Text(labels.activateHint, style = MiuixTheme.textStyles.body2, color = colors.onSurface)
            }
        }
    }
}

@Composable
private fun StatusMark(accent: Color) {
    val surface = MiuixTheme.colorScheme.surfaceContainer
    val shape = RoundedCornerShape(18.dp)
    val artwork = rememberBlurBackdrop(enableBlur = true)
    Box(Modifier.size(76.dp), contentAlignment = Alignment.Center) {
        // Record just the two coloured tiles. The foreground M stays out of the lens.
        Box(
            Modifier.matchParentSize().then(if (artwork != null) Modifier.layerBackdrop(artwork) else Modifier),
            contentAlignment = Alignment.Center,
        ) {
            Box(Modifier.size(56.dp).offset(x = (-6).dp, y = 4.dp).rotate(-16f)
                .background(accent.copy(0.52f), shape))
            Box(Modifier.size(56.dp).offset(x = 6.dp, y = (-4).dp).rotate(16f)
                .background(Brush.linearGradient(listOf(accent, accent.copy(0.24f))), shape))
        }
        Box(Modifier.size(60.dp).glassSurface(artwork, shape, surface), contentAlignment = Alignment.Center) {
            Icon(
                painter = painterResource(R.drawable.ic_launcher_monochrome),
                contentDescription = null,
                tint = MiuixTheme.colorScheme.onSurface,
                modifier = Modifier.size(60.dp),
            )
        }
    }
}

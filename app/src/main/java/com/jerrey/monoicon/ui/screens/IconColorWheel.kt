package com.jerrey.monoicon.ui.screens

import androidx.compose.foundation.border
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.drag
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.absoluteOffset
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.BrightnessMedium
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawWithCache
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.toArgb
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.semantics.CustomAccessibilityAction
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.customActions
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.semantics.stateDescription
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import com.jerrey.monoicon.ui.liquid.LiquidSlider
import com.jerrey.monoicon.ui.liquid.LiquidThumb
import com.jerrey.monoicon.ui.liquid.LocalLiquidAccessibility
import com.jerrey.monoicon.ui.liquid.pressHighlight
import com.jerrey.monoicon.ui.liquid.recordControlTrack
import com.jerrey.monoicon.ui.liquid.rememberControlBackdrop
import kotlin.math.atan2
import kotlin.math.cos
import kotlin.math.roundToInt
import kotlin.math.sin
import top.yukonga.miuix.kmp.basic.Icon
import top.yukonga.miuix.kmp.basic.Text
import top.yukonga.miuix.kmp.theme.MiuixTheme

// The caller keys the picker by the edited swatch. Keep HSV while dragging so a
// trip through black or grey doesn't discard the hue or quantize the cursor.
@Composable
internal fun IconColorWheel(
    initial: Int,
    labels: WallpaperColorSourceStrings,
    onColorChange: (Int) -> Unit,
) {
    val hsv = remember { FloatArray(3).also { android.graphics.Color.colorToHSV(initial, it) } }
    var hue by rememberSaveable { mutableFloatStateOf(hsv[0]) }
    var saturation by rememberSaveable { mutableFloatStateOf(hsv[1]) }
    var brightness by rememberSaveable { mutableFloatStateOf(hsv[2]) }
    val publish by rememberUpdatedState(onColorChange)
    fun adjust(h: Float, s: Float, v: Float = brightness): Boolean {
        hue = (h + 360f) % 360f
        saturation = s.coerceIn(0f, 1f)
        brightness = v.coerceIn(0f, 1f)
        publish(Color.hsv(hue, saturation, brightness).toArgb())
        return true
    }
    val colors = MiuixTheme.colorScheme
    var pressed by remember { mutableStateOf(false) }
    var focused by remember { mutableStateOf(false) }
    val lift = pressHighlight(pressed, enabled = true)
    val accessibility = LocalLiquidAccessibility.current
    val track = rememberControlBackdrop(
        lift > 0f && !accessibility.highContrast && !accessibility.reduceMotion,
        colors.surfaceContainer,
    )
    val current = Color.hsv(hue, saturation, brightness)
    val directions = listOf(
        CustomAccessibilityAction(labels.previousHue) { adjust(hue - 5f, saturation) },
        CustomAccessibilityAction(labels.nextHue) { adjust(hue + 5f, saturation) },
        CustomAccessibilityAction(labels.moreSaturation) { adjust(hue, saturation + 0.05f) },
        CustomAccessibilityAction(labels.lessSaturation) { adjust(hue, saturation - 0.05f) },
    )
    // Keep the brightness control visible alongside the wheel on short phones.
    val windowHeight = with(LocalDensity.current) { LocalWindowInfo.current.containerSize.height.toDp() }
    val compact = windowHeight < 740.dp
    val wheelSize = if (compact) (windowHeight - 516.dp).coerceIn(126.dp, 172.dp) else 172.dp
    Box(Modifier.fillMaxWidth().padding(vertical = if (compact) 8.dp else 14.dp), contentAlignment = Alignment.Center) {
        BoxWithConstraints(
            Modifier.size(wheelSize).testTag("icon-color-wheel")
                .semantics {
                    contentDescription = labels.colorWheel
                    stateDescription = "${hue.roundToInt()}° ${(saturation * 100).roundToInt()}% ${colorHex(current.toArgb())}"
                    customActions = directions
                }
                .onFocusChanged { focused = it.isFocused }
                .onKeyEvent {
                    if (it.type != KeyEventType.KeyDown) return@onKeyEvent false
                    when (it.key) {
                        Key.DirectionLeft -> directions[0].action()
                        Key.DirectionRight -> directions[1].action()
                        Key.DirectionUp -> directions[2].action()
                        Key.DirectionDown -> directions[3].action()
                        else -> false
                    }
                }
                .focusable()
                .pointerInput(Unit) {
                    awaitEachGesture {
                        val down = awaitFirstDown()
                        val radius = minOf(size.width, size.height) / 2f
                        val center = Offset(size.width / 2f, size.height / 2f)
                        if (radius <= 0f || (down.position - center).getDistance() > radius) return@awaitEachGesture
                        fun pick(position: Offset) {
                            val delta = position - center
                            val distance = delta.getDistance()
                            // A fingertip can reliably reach neutral grey without hitting a single pixel.
                            if (distance < 2.dp.toPx()) {
                                adjust(hue, 0f)
                            } else {
                                val angle = Math.toDegrees(atan2(delta.y, delta.x).toDouble()).toFloat()
                                adjust(angle, distance / radius)
                            }
                        }
                        pressed = true
                        try {
                            down.consume()
                            pick(down.position)
                            drag(down.id) {
                                it.consume()
                                pick(it.position)
                            }
                        } finally {
                            pressed = false
                        }
                    }
                },
            contentAlignment = Alignment.Center,
        ) {
            Box(Modifier.matchParentSize()
                .border(if (focused) 2.dp else 1.dp, if (focused) colors.primary else colors.outline, CircleShape)
                .recordControlTrack(track)
                .drawWithCache {
                    val spectrum = Brush.sweepGradient((0..6).map { Color.hsv(it * 60f, 1f, 1f) })
                    val fade = Brush.radialGradient(listOf(Color.White, Color.White.copy(alpha = 0f)), radius = size.minDimension / 2f)
                    onDrawBehind {
                        drawCircle(spectrum)
                        drawCircle(fade)
                        drawCircle(Color.Black, alpha = 1f - brightness)
                    }
                })
            val radians = Math.toRadians(hue.toDouble())
            val distance = minOf(constraints.maxWidth, constraints.maxHeight) * 0.5f * saturation
            LiquidThumb(
                track = track,
                lift = lift,
                fill = current,
                modifier = Modifier.absoluteOffset {
                    IntOffset((cos(radians) * distance).roundToInt(), (sin(radians) * distance).roundToInt())
                }.size(22.dp + 10.dp * lift)
                    .border(1.dp, Color.Black.copy(alpha = 0.72f), CircleShape)
                    .border(3.dp, Color.White, CircleShape),
            )
        }
    }
    val level = "${(brightness * 100).roundToInt()}%"
    if (!compact) {
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text(labels.brightness, modifier = Modifier.weight(1f), style = MiuixTheme.textStyles.body2)
            Text(level, style = MiuixTheme.textStyles.body2)
        }
    }
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        if (compact) Icon(Icons.Rounded.BrightnessMedium, null, Modifier.size(20.dp), tint = colors.onSurface)
        LiquidSlider(
            value = brightness,
            onValueChange = { adjust(hue, saturation, it) },
            onValueChangeFinished = {},
            valueRange = 0f..1f,
            modifier = Modifier.weight(1f).testTag("icon-color-brightness"),
            label = labels.brightness,
            valueDescription = level,
        )
        if (compact) Text(level, Modifier.widthIn(min = 48.dp), style = MiuixTheme.textStyles.body2, textAlign = TextAlign.End)
    }
}

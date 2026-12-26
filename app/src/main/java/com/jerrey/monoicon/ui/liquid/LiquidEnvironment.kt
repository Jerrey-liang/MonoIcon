package com.jerrey.monoicon.ui.liquid

import android.content.Context
import android.database.ContentObserver
import android.os.Handler
import android.os.Looper
import android.provider.Settings
import android.app.UiModeManager
import android.animation.ValueAnimator
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.Immutable
import androidx.compose.runtime.State
import androidx.compose.runtime.derivedStateOf
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.runtime.structuralEqualityPolicy
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalView
import top.yukonga.miuix.kmp.blur.Backdrop
import top.yukonga.miuix.kmp.blur.isRuntimeShaderSupported
import top.yukonga.miuix.kmp.blur.sensor.DeviceTilt
import top.yukonga.miuix.kmp.blur.sensor.rememberDeviceTilt
import kotlin.math.round

enum class LiquidVariant { Regular, Clear }

@Immutable
data class LiquidAccessibility(
    val reduceMotion: Boolean = false,
    val reduceTransparency: Boolean = false,
    val highContrast: Boolean = false,
)

/** Provide an already painted sibling layer. A recorder must never contain its own consumer. */
val LocalLiquidBackdrop = staticCompositionLocalOf<Backdrop?> { null }
val LocalLiquidAccessibility = staticCompositionLocalOf { LiquidAccessibility() }

private val restingLight = Offset(-0.55f, -0.83f)
private val fixedLight: State<Offset> = mutableStateOf(restingLight)
// Both the navigation highlight and the glass controls derive their own quantized values
// from a single lifecycle-aware subscription. The provider never reads sensor values.
internal val LocalLiquidTilt = staticCompositionLocalOf<State<DeviceTilt>?> { null }
internal val LocalLiquidLight = staticCompositionLocalOf { fixedLight }

private const val DISABLE_WINDOW_BLURS = "disable_window_blurs"
private const val HIGH_TEXT_CONTRAST = "high_text_contrast_enabled"

@Composable
internal fun liquidOpticsAvailable(): Boolean =
    LocalView.current.isHardwareAccelerated && isRuntimeShaderSupported()

/** Observe accessibility preferences so the glass can degrade without losing control contrast. */
@Composable
internal fun ProvideLiquidEnvironment(content: @Composable () -> Unit) {
    val context = LocalContext.current.applicationContext
    val uiMode = remember(context) { context.getSystemService(UiModeManager::class.java) }
    var system by remember(context, uiMode) { mutableStateOf(readAccessibility(context, uiMode)) }
    DisposableEffect(context, uiMode) {
        val resolver = context.contentResolver
        fun refresh() { system = readAccessibility(context, uiMode) }
        val observer = object : ContentObserver(Handler(Looper.getMainLooper())) {
            override fun onChange(selfChange: Boolean) = refresh()
        }
        val contrastListener = UiModeManager.ContrastChangeListener { refresh() }
        resolver.registerContentObserver(Settings.Global.getUriFor(DISABLE_WINDOW_BLURS), false, observer)
        resolver.registerContentObserver(Settings.Global.getUriFor(Settings.Global.ANIMATOR_DURATION_SCALE), false, observer)
        resolver.registerContentObserver(Settings.Secure.getUriFor(HIGH_TEXT_CONTRAST), false, observer)
        uiMode?.addContrastChangeListener(context.mainExecutor, contrastListener)
        refresh()
        onDispose {
            resolver.unregisterContentObserver(observer)
            uiMode?.removeContrastChangeListener(contrastListener)
        }
    }

    val accessibility = system
    val tilt = if (accessibility.reduceMotion || accessibility.reduceTransparency || !liquidOpticsAvailable()) {
        null
    } else rememberDeviceTilt()
    val light = if (tilt == null) fixedLight else {
        remember(tilt) {
            derivedStateOf(structuralEqualityPolicy()) {
                val gravity = tilt.value
                Offset(
                    restingLight.x + round(gravity.gravityX * 8f) * 0.10f,
                    restingLight.y - round(gravity.gravityY * 8f) * 0.08f,
                )
            }
        }
    }
    CompositionLocalProvider(
        LocalLiquidAccessibility provides accessibility,
        LocalLiquidTilt provides tilt,
        LocalLiquidLight provides light,
        content = content,
    )
}

private fun readAccessibility(context: Context, uiMode: UiModeManager?): LiquidAccessibility {
    val resolver = context.contentResolver
    return LiquidAccessibility(
        reduceMotion = Settings.Global.getFloat(
            resolver, Settings.Global.ANIMATOR_DURATION_SCALE, ValueAnimator.getDurationScale(),
        ) <= 0f,
        reduceTransparency = Settings.Global.getInt(resolver, DISABLE_WINDOW_BLURS, 0) != 0,
        highContrast = (uiMode?.contrast ?: 0f) > 0f || Settings.Secure.getInt(resolver, HIGH_TEXT_CONTRAST, 0) != 0,
    )
}

package com.jerrey.monoicon.ui.liquid

import androidx.activity.compose.BackHandler
import androidx.compose.animation.core.LinearOutSlowInEasing
import androidx.compose.animation.core.animateFloatAsState
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.focusGroup
import androidx.compose.foundation.focusable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.State
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.currentCompositionLocalContext
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.focus.FocusRequester
import androidx.compose.ui.focus.focusProperties
import androidx.compose.ui.focus.focusRequester
import androidx.compose.ui.focus.onFocusChanged
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyEventType
import androidx.compose.ui.input.key.key
import androidx.compose.ui.input.key.onPreviewKeyEvent
import androidx.compose.ui.input.key.type
import androidx.compose.ui.input.pointer.PointerEventPass
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.semantics.clearAndSetSemantics
import androidx.compose.ui.semantics.hideFromAccessibility
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import top.yukonga.miuix.kmp.blur.Backdrop
import top.yukonga.miuix.kmp.blur.layerBackdrop
import top.yukonga.miuix.kmp.blur.rememberLayerBackdrop
import top.yukonga.miuix.kmp.theme.MiuixTheme

private class OverlayEntry(val dim: () -> Float, val content: @Composable (Backdrop?) -> Unit)

private val LocalOverlays = staticCompositionLocalOf<MutableList<OverlayEntry>?> { null }

// Controls inside a glass panel use the panel's material and conventional fills.
internal val LocalInsideLiquidPanel = staticCompositionLocalOf { false }
internal val LocalLiquidOverlayVisible = compositionLocalOf { false }

/** Record the complete window, including its chrome, only while a panel needs it. */
@Composable
internal fun LiquidOverlayHost(content: @Composable () -> Unit) {
    val overlays = remember { mutableStateListOf<OverlayEntry>() }
    val active = overlays.lastOrNull()
    val sceneFocus = remember { FocusRequester() }
    var restoreSceneFocus by remember { mutableStateOf(false) }
    val accessibility = LocalLiquidAccessibility.current
    val surface = MiuixTheme.colorScheme.surface
    val scene = if (active != null && !accessibility.reduceTransparency && liquidOpticsAvailable()) {
        rememberLayerBackdrop {
            drawRect(surface)
            drawContent()
        }
    } else null

    CompositionLocalProvider(LocalOverlays provides overlays) {
        Box(Modifier.fillMaxSize()) {
            // Never provide this recorder to its own descendants. The panel that reads
            // it is a sibling, so page glass and this recorder form an acyclic graph.
            Box(
                Modifier.fillMaxSize().focusRequester(sceneFocus).focusGroup()
                    .then(if (scene != null) Modifier.layerBackdrop(scene) else Modifier)
                    .then(if (active != null) Modifier.hideOverlaySemantics() else Modifier),
            ) {
                CompositionLocalProvider(LocalLiquidOverlayVisible provides (active != null), content = content)
                if (active != null) Spacer(Modifier.matchParentSize().drawBehind {
                    drawRect(Color.Black, alpha = active.dim())
                })
            }
            if (active != null) {
                DisposableEffect(Unit) {
                    restoreSceneFocus = sceneFocus.saveFocusedChild()
                    onDispose {}
                }
                key(active) { active.content(scene) }
            } else LaunchedEffect(Unit) {
                if (restoreSceneFocus) {
                    sceneFocus.restoreFocusedChild()
                    restoreSceneFocus = false
                }
            }
        }
    }
}

/** Keep the caller's density, language and theme when moving its content to the host. */
@Composable
internal fun LiquidOverlay(
    show: Boolean,
    onDismissRequest: () -> Unit,
    dim: Float,
    profile: LiquidProfile,
    content: @Composable (progress: State<Float>, dismiss: () -> Boolean) -> Unit,
) {
    val reduceMotion = LocalLiquidAccessibility.current.reduceMotion
    val progress = if (reduceMotion) rememberUpdatedState(if (show) 1f else 0f) else {
        animateFloatAsState(
            targetValue = if (show) 1f else 0f,
            // FlClash uses a lightly bouncing menu, but a critically damped alert and scrim.
            animationSpec = when {
                profile == LiquidProfile.Alert -> spring(1f, 522f, 0.001f)
                show -> spring(0.754f, 400f, 0.001f)
                else -> tween(durationMillis = 200, easing = LinearOutSlowInEasing)
            },
            label = "Overlay visibility",
        )
    }
    if (!show && progress.value == 0f) return

    val overlays = LocalOverlays.current
    val locals = currentCompositionLocalContext
    val currentDim by rememberUpdatedState { dim * progress.value.coerceIn(0f, 1f) }
    if (overlays == null) {
        if (!show) return
        Dialog(
            onDismissRequest = onDismissRequest,
            properties = DialogProperties(usePlatformDefaultWidth = false, decorFitsSystemWindows = false),
        ) {
            CompositionLocalProvider(locals) {
                CompositionLocalProvider(LocalLiquidBackdrop provides null) {
                    Box(Modifier.fillMaxSize()) {
                        content(progress) { onDismissRequest(); true }
                    }
                }
            }
        }
        return
    }
    val latest by rememberUpdatedState<@Composable (Backdrop?) -> Unit> { scene ->
        CompositionLocalProvider(locals) {
            CompositionLocalProvider(LocalLiquidBackdrop provides scene) {
                val focus = remember { FocusRequester() }
                var hasFocus by remember { mutableStateOf(false) }
                val keyboard = LocalSoftwareKeyboardController.current
                fun dismiss(): Boolean {
                    if (!show) return false
                    keyboard?.hide()
                    onDismissRequest()
                    return true
                }
                BackHandler { dismiss() }
                Box(
                    Modifier.fillMaxSize()
                        .then(if (show) Modifier else Modifier.hideOverlaySemantics().swallowPointerInput())
                        .onPreviewKeyEvent { event ->
                            if (event.key == Key.Escape && event.type == KeyEventType.KeyUp) dismiss()
                            !show || event.key == Key.Escape
                        }
                        .focusRequester(focus)
                        .onFocusChanged { hasFocus = it.hasFocus }
                        .focusProperties { onExit = { cancelFocusChange() } }
                        .focusable(),
                ) {
                    // This sibling eats outside gestures without stealing taps from the panel.
                    val dismissOutside by rememberUpdatedState(::dismiss)
                    Spacer(Modifier.matchParentSize().pointerInput(Unit) {
                        detectTapGestures { dismissOutside() }
                    })
                    content(progress, ::dismiss)
                }
                LaunchedEffect(Unit) {
                    keyboard?.hide()
                    if (!hasFocus) focus.requestFocus()
                }
            }
        }
    }
    val entry = remember { OverlayEntry({ currentDim() }) { latest(it) } }
    DisposableEffect(overlays, entry) {
        overlays.add(entry)
        onDispose { overlays.remove(entry) }
    }
}

private fun Modifier.hideOverlaySemantics() = clearAndSetSemantics { hideFromAccessibility() }

private fun Modifier.swallowPointerInput() = pointerInput(Unit) {
    awaitPointerEventScope {
        while (true) {
            awaitPointerEvent(PointerEventPass.Initial).changes.forEach { it.consume() }
        }
    }
}

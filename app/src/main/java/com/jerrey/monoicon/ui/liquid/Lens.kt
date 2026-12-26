// Copyright 2026, compose-miuix-ui contributors
// SPDX-License-Identifier: Apache-2.0
//
// Ported from the Miuix example's `component/liquid/Lens.kt`
// (https://github.com/compose-miuix-ui/miuix), which is itself adapted from
// Kyant0/AndroidLiquidGlass (Apache 2.0). `vibrancy()`/`lens()` are NOT part of
// the published miuix-blur API — they are example-side code built on the public
// `BackdropEffectScope.runtimeShaderEffect`, so they are vendored here.
//
// The control material below is MonoIcon's Compose implementation of the
// pane profiles and light response used in FlClash's Prism UI.

package com.jerrey.monoicon.ui.liquid

import androidx.compose.foundation.shape.CornerBasedShape
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.geometry.isSpecified
import androidx.compose.ui.graphics.BlurEffect
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Outline
import androidx.compose.ui.graphics.RenderEffect
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.TileMode
import androidx.compose.ui.unit.LayoutDirection
import androidx.compose.ui.unit.dp
import top.yukonga.miuix.kmp.blur.BackdropEffectScope
import top.yukonga.miuix.kmp.blur.effect
import top.yukonga.miuix.kmp.blur.isRuntimeShaderSupported
import top.yukonga.miuix.kmp.blur.runtimeShaderEffect
import top.yukonga.miuix.kmp.shader.RuntimeShader
import kotlin.math.ceil
/**
 * Rounded-rect refraction lens with optional chromatic dispersion.
 *
 * @param chromaticAberration Strength of the rim chromatic dispersion. `0`
 *  disables the effect (cheaper non-dispersion shader is used). Typical values:
 *  `0.1` for subtle, `0.2` for Apple-pill-like, `0.3+` for pronounced rainbow
 *  halo. The dispersion offset scales with the refraction depth so it
 *  concentrates at the rim band's outer edge.
 */
fun BackdropEffectScope.lens(
    refractionHeight: Float,
    refractionAmount: Float,
    depthEffect: Boolean = false,
    chromaticAberration: Float = 0f,
) {
    if (!isRuntimeShaderSupported()) return
    if (refractionHeight <= 0f || refractionAmount <= 0f) return

    if (padding < refractionAmount) {
        padding = refractionAmount
    }

    val radii = roundedRectCornerRadii() ?: return

    val dispersionEnabled = chromaticAberration > 0f
    val shaderString =
        if (dispersionEnabled) {
            ROUNDED_RECT_REFRACTION_WITH_DISPERSION_SHADER
        } else {
            ROUNDED_RECT_REFRACTION_SHADER
        }
    val key = if (dispersionEnabled) "LiquidGlassLensDispersion" else "LiquidGlassLens"

    val sf = downscaleFactor.coerceAtLeast(1).toFloat()
    val scaledSizeW = size.width / sf
    val scaledSizeH = size.height / sf
    val scaledPadding = padding / sf
    val scaledRefractionHeight = refractionHeight / sf
    val scaledRefractionAmount = refractionAmount / sf
    val scaledRadii = FloatArray(radii.size) { radii[it] / sf }

    runtimeShaderEffect(
        key = key,
        shaderString = shaderString,
        uniformShaderName = "content",
    ) {
        setFloatUniform("size", scaledSizeW, scaledSizeH)
        setFloatUniform("offset", -scaledPadding, -scaledPadding)
        setFloatUniform("cornerRadius", scaledRadii)
        setFloatUniform("refractionHeight", scaledRefractionHeight)
        setFloatUniform("refractionAmount", -scaledRefractionAmount)
        setFloatUniform("depthEffect", if (depthEffect) 1f else 0f)
        if (dispersionEnabled) {
            setFloatUniform("chromaticAberration", chromaticAberration)
        }
    }
}

private fun BackdropEffectScope.roundedRectCornerRadii(): FloatArray? {
    val cornerShape = shape as? CornerBasedShape ?: return null
    val sizePx = size
    val maxRadius = sizePx.minDimension / 2f
    val isLtr = layoutDirection == LayoutDirection.Ltr
    val topLeft = if (isLtr) cornerShape.topStart.toPx(sizePx, this) else cornerShape.topEnd.toPx(sizePx, this)
    val topRight = if (isLtr) cornerShape.topEnd.toPx(sizePx, this) else cornerShape.topStart.toPx(sizePx, this)
    val bottomRight = if (isLtr) cornerShape.bottomEnd.toPx(sizePx, this) else cornerShape.bottomStart.toPx(sizePx, this)
    val bottomLeft = if (isLtr) cornerShape.bottomStart.toPx(sizePx, this) else cornerShape.bottomEnd.toPx(sizePx, this)
    return floatArrayOf(
        topLeft.coerceAtMost(maxRadius),
        topRight.coerceAtMost(maxRadius),
        bottomRight.coerceAtMost(maxRadius),
        bottomLeft.coerceAtMost(maxRadius),
    )
}

private const val ROUNDED_RECT_SDF = """
float radiusAt(float2 coord, float4 radii) {
    if (coord.x >= 0.0) {
        if (coord.y <= 0.0) return radii.y;
        else return radii.z;
    } else {
        if (coord.y <= 0.0) return radii.x;
        else return radii.w;
    }
}

float sdRoundedRect(float2 coord, float2 halfSize, float radius) {
    float2 cornerCoord = abs(coord) - (halfSize - float2(radius));
    float outside = length(max(cornerCoord, 0.0)) - radius;
    float inside = min(max(cornerCoord.x, cornerCoord.y), 0.0);
    return outside + inside;
}

float2 gradSdRoundedRect(float2 coord, float2 halfSize, float radius) {
    float2 cornerCoord = abs(coord) - (halfSize - float2(radius));
    if (cornerCoord.x >= 0.0 || cornerCoord.y >= 0.0) {
        return sign(coord) * normalize(max(cornerCoord, 0.0));
    } else {
        float gradX = step(cornerCoord.y, cornerCoord.x);
        return sign(coord) * float2(gradX, 1.0 - gradX);
    }
}"""

private const val ROUNDED_RECT_REFRACTION_SHADER = """
uniform shader content;

uniform float2 size;
uniform float2 offset;
uniform float4 cornerRadius;
uniform float refractionHeight;
uniform float refractionAmount;
uniform float depthEffect;

$ROUNDED_RECT_SDF

float circleMap(float x) {
    return 1.0 - sqrt(1.0 - x * x);
}

half4 main(float2 coord) {
    float2 halfSize = size * 0.5;
    float2 centeredCoord = (coord + offset) - halfSize;
    float radius = radiusAt(centeredCoord, cornerRadius);

    float sd = sdRoundedRect(centeredCoord, halfSize, radius);
    if (-sd >= refractionHeight) {
        return content.eval(coord);
    }
    sd = min(sd, 0.0);

    float d = circleMap(1.0 - -sd / refractionHeight) * refractionAmount;
    float gradRadius = min(radius * 1.5, min(halfSize.x, halfSize.y));
    float2 grad = normalize(gradSdRoundedRect(centeredCoord, halfSize, gradRadius) + depthEffect * normalize(centeredCoord));

    float2 refractedCoord = coord + d * grad;
    return content.eval(refractedCoord);
}
"""

private const val ROUNDED_RECT_REFRACTION_WITH_DISPERSION_SHADER = """
uniform shader content;

uniform float2 size;
uniform float2 offset;
uniform float4 cornerRadius;
uniform float refractionHeight;
uniform float refractionAmount;
uniform float depthEffect;
uniform float chromaticAberration;

$ROUNDED_RECT_SDF

float circleMap(float x) {
    return 1.0 - sqrt(1.0 - x * x);
}

half4 main(float2 coord) {
    float2 halfSize = size * 0.5;
    float2 centeredCoord = (coord + offset) - halfSize;
    float radius = radiusAt(centeredCoord, cornerRadius);

    float sd = sdRoundedRect(centeredCoord, halfSize, radius);
    if (-sd >= refractionHeight) {
        return content.eval(coord);
    }
    sd = min(sd, 0.0);

    float d = circleMap(1.0 - -sd / refractionHeight) * refractionAmount;
    float gradRadius = min(radius * 1.5, min(halfSize.x, halfSize.y));
    float2 grad = normalize(gradSdRoundedRect(centeredCoord, halfSize, gradRadius) + depthEffect * normalize(centeredCoord));

    float2 refractedCoord = coord + d * grad;
    float dispersionIntensity = chromaticAberration * ((centeredCoord.x * centeredCoord.y) / (halfSize.x * halfSize.y));
    float2 dispersedCoord = d * grad * dispersionIntensity;

    half4 color = half4(0.0);

    half4 red = content.eval(refractedCoord + dispersedCoord);
    color.r += red.r / 3.5;
    color.a += red.a / 7.0;

    half4 orange = content.eval(refractedCoord + dispersedCoord * (2.0 / 3.0));
    color.r += orange.r / 3.5;
    color.g += orange.g / 7.0;
    color.a += orange.a / 7.0;

    half4 yellow = content.eval(refractedCoord + dispersedCoord * (1.0 / 3.0));
    color.r += yellow.r / 3.5;
    color.g += yellow.g / 3.5;
    color.a += yellow.a / 7.0;

    half4 green = content.eval(refractedCoord);
    color.g += green.g / 3.5;
    color.a += green.a / 7.0;

    half4 cyan = content.eval(refractedCoord - dispersedCoord * (1.0 / 3.0));
    color.g += cyan.g / 3.5;
    color.b += cyan.b / 3.0;
    color.a += cyan.a / 7.0;

    half4 blue = content.eval(refractedCoord - dispersedCoord * (2.0 / 3.0));
    color.b += blue.b / 3.0;
    color.a += blue.a / 7.0;

    half4 purple = content.eval(refractedCoord - dispersedCoord);
    color.r += purple.r / 7.0;
    color.b += purple.b / 3.0;
    color.a += purple.a / 7.0;

    return color;
}
"""


internal fun BackdropEffectScope.raisedLens(lift: Float) {
    if (!size.isSpecified || size.minDimension <= 0f || lift <= 0f || !isRuntimeShaderSupported()) return
    val bevel = minOf(5.5.dp.toPx(), size.minDimension * 0.25f)
    val amount = lift.coerceIn(0f, 1f)
    val reach = minOf(4.3.dp.toPx(), bevel) * amount
    padding = maxOf(padding, ceil(reach))
    runtimeShaderEffect("MonoIconLiftedLens", INDICATOR_SHADER, "content") {
        setGeometry(this, CircleShape, size, bevel, reach, 0f, false)
    }
}

internal fun BackdropEffectScope.liquidOptics(
    glassShape: RoundedCornerShape,
    variant: LiquidVariant,
    profile: LiquidProfile,
    menu: MenuFrame?,
    optics: GlassOptics,
    surface: Color,
    ink: Color,
    tint: Color,
    contrastRange: ClosedFloatingPointRange<Float>,
    highContrast: Boolean,
    press: Float,
    flatPress: Float,
    pointer: Offset,
    light: Offset,
    appearance: Float,
    shadowOutset: Float,
    diffusion: LiquidDiffusion,
) {
    // Miuix also calls effects on attachment, before the first measured size is available.
    if (!size.isSpecified) return
    val width = size.width - shadowOutset * 2f
    val height = size.height - shadowOutset * 2f
    if (width <= 0f || height <= 0f) return
    val glassSize = menu?.size ?: Size(width, height)
    val clear = variant == LiquidVariant.Clear
    val shortSide = glassSize.minDimension
    val band = minOf(shortSide * 0.25f, 20.dp.toPx())
    val reach = minOf(shortSide * 0.5f, 60.dp.toPx())
    val sigma = if (clear) 0f else profile.blurDp.dp.toPx()
    // Keep the silhouette at full resolution. Miuix's downsampled blur moves its output by a
    // fractional sample offset, which would also shift the rim and shadow attached to that layer.
    // Refraction bends inward. Only the Gaussian needs pixels outside the pane.
    padding = maxOf(padding, ceil(sigma * 3f))
    diffusion.forSigma(sigma)?.let { effect(it) }
    runtimeShaderEffect("MonoIconLiquidMaterial", MATERIAL_SHADER, "content") {
        setGeometry(
            this, if (menu == null) glassShape else RoundedCornerShape(menu.radius), glassSize, band,
            reach = reach * appearance,
            dispersion = if (clear) 0.105f * appearance else 0f,
            depth = false,
        )
        setFloatUniform("unit", density)
        val shift = menu?.center ?: Offset.Zero
        val drop = menu?.dropCenter?.minus(shift) ?: Offset.Zero
        setFloatUniform("cardShift", shift.x, shift.y)
        setFloatUniform("drop", drop.x, drop.y, (menu?.dropSize?.width ?: 0f) / 2f,
            (menu?.dropSize?.height ?: 0f) / 2f)
        setFloatUniform("mergeWidth", menu?.blend ?: 0f)
        setFloatUniform("optics", optics.cover, optics.contrast, optics.saturation, optics.brightness)
        setFloatUniform("edgeLight", optics.rim, optics.hairline, if (profile == LiquidProfile.Button) 1f else 0f)
        setFloatUniform("clearGlass", if (clear) 1f else 0f)
        setFloatUniform("highContrast", if (highContrast) 1f else 0f)
        setFloatUniform("press", press)
        setFloatUniform("flatPress", flatPress)
        setFloatUniform("appearance", appearance)
        setFloatUniform("pointer", pointer.x, pointer.y)
        setFloatUniform("light", light.x, light.y)
        setColorUniform("surfaceColor", surface)
        setColorUniform("inkColor", ink)
        setColorUniform("accentColor", tint.copy(alpha = 1f))
        setFloatUniform("accentAmount", tint.alpha)
        setFloatUniform("contrastRange", contrastRange.start, contrastRange.endInclusive)
    }
}

internal class LiquidDiffusion {
    private var sigma = Float.NaN
    private var blur: RenderEffect? = null

    fun forSigma(sigma: Float): RenderEffect? {
        if (this.sigma != sigma) {
            this.sigma = sigma
            // Android converts BlurEffect's radius to Gaussian sigma.
            val radius = (sigma - 0.5f) / 0.57735f
            blur = if (radius > 0f) BlurEffect(radius, radius, TileMode.Clamp) else null
        }
        return blur
    }
}

private fun BackdropEffectScope.setGeometry(
    shader: RuntimeShader,
    glassShape: Shape,
    glassSize: Size,
    band: Float,
    reach: Float,
    dispersion: Float,
    depth: Boolean,
) {
    val scale = downscaleFactor.coerceAtLeast(1).toFloat()
    val outline = glassShape.createOutline(glassSize, layoutDirection, this)
    val corners = (outline as? Outline.Rounded)?.roundRect
    shader.setFloatUniform(
        "radii",
        (corners?.topLeftCornerRadius?.x ?: 0f) / scale,
        (corners?.topRightCornerRadius?.x ?: 0f) / scale,
        (corners?.bottomRightCornerRadius?.x ?: 0f) / scale,
        (corners?.bottomLeftCornerRadius?.x ?: 0f) / scale,
    )
    shader.setFloatUniform("halfSize", glassSize.width * 0.5f / scale, glassSize.height * 0.5f / scale)
    shader.setFloatUniform("center", (size.width * 0.5f + padding) / scale, (size.height * 0.5f + padding) / scale)
    shader.setFloatUniform("band", band / scale)
    shader.setFloatUniform("reach", reach / scale)
    shader.setFloatUniform("dispersion", dispersion)
    shader.setFloatUniform("depth", if (depth) 1f else 0f)
}

private const val LENS_GEOMETRY = """
uniform shader content;
uniform float2 halfSize;
uniform float2 center;
uniform float4 radii;
uniform float band;
uniform float reach;
uniform float dispersion;
uniform float depth;

// XY is the outward unit normal, Z the signed distance to the visible, RTL-resolved outline.
float3 edgeOf(float2 p) {
    float radius = p.x < 0.0 ? (p.y < 0.0 ? radii.x : radii.w) : (p.y < 0.0 ? radii.y : radii.z);
    float2 q = abs(p) - halfSize + radius;
    float2 outside = max(q, 0.0);
    float len = length(outside);
    float2 axis = q.x > q.y ? float2(1.0, 0.0) : float2(0.0, 1.0);
    float2 n = sign(p) * (len > 0.0001 ? outside / max(len, 0.0001) : axis);
    return float3(n, len + min(max(q.x, q.y), 0.0) - radius);
}

float rimAt(float sd) {
    return clamp(1.0 + sd / max(band, 0.001), 0.0, 1.0);
}

half4 transmit(float2 xy, float2 p, float2 normal, float rim) {
    if (rim <= 0.0 || reach <= 0.001) return content.eval(xy);
    float slope = 1.0 - sqrt(max(0.0, 1.0 - rim * rim));
    float2 direction = normal + depth * p / max(length(p), 0.001);
    float2 bend = direction * (reach * slope / max(length(direction), 0.001));
    float2 samplePoint = xy - bend;
    half4 middle = content.eval(samplePoint);
    if (dispersion <= 0.0 || rim < 0.32) return middle;
    // Wavelengths bend differently across a convex rim. Keep the middle sample's coverage so a
    // partly transparent source at the physical screen edge cannot turn into an opaque black band.
    float2 split = bend * (dispersion * rim);
    half4 red = content.eval(samplePoint - split);
    half4 blue = content.eval(samplePoint + split);
    half r = red.a > 0.0039 ? red.r * middle.a / max(red.a, 0.0039) : middle.r;
    half b = blue.a > 0.0039 ? blue.b * middle.a / max(blue.a, 0.0039) : middle.b;
    return half4(r, middle.g, b, middle.a);
}
"""

private const val INDICATOR_SHADER = """
$LENS_GEOMETRY
half4 main(float2 xy) {
    float2 p = xy - center;
    float3 edge = edgeOf(p);
    // A lifted thumb reads outward. Leave both its silhouette and the centre fixed.
    float inset = max(-edge.z, 0.0);
    float amount = smoothstep(0.0, band, inset)
        * (1.0 - smoothstep(band, min(halfSize.x, halfSize.y), inset));
    return content.eval(xy + edge.xy * reach * amount);
}
"""

private const val MATERIAL_SHADER = """
$LENS_GEOMETRY
uniform float unit;
uniform float2 cardShift;
uniform float4 drop;
uniform float mergeWidth;
uniform float4 optics;
uniform float3 edgeLight;
uniform float clearGlass;
uniform float highContrast;
uniform float press;
uniform float flatPress;
uniform float appearance;
uniform float2 pointer;
uniform float2 light;
layout(color) uniform half4 surfaceColor;
layout(color) uniform half4 inkColor;
layout(color) uniform half4 accentColor;
uniform float accentAmount;
uniform float2 contrastRange;

// Smooth union of the moving menu and the source capsule. Use the blended
// normal for refraction, highlights and the shadow so there is no inner seam.
float3 materialEdge(float2 p) {
    float3 card = edgeOf(p);
    if (drop.z <= 0.0) return card;
    float radius = min(drop.z, drop.w);
    float2 delta = p - drop.xy;
    float2 axis = max(drop.zw - radius, 0.0);
    float2 v = delta - clamp(delta, -axis, axis);
    float len = length(v);
    float sd = len - radius;
    float k = max(mergeWidth, 0.001);
    float weight = clamp(0.5 + 0.5 * (card.z - sd) / k, 0.0, 1.0);
    float2 n = mix(card.xy, v / max(len, 0.001), weight);
    return float3(n / max(length(n), 0.001), mix(card.z, sd, weight) - k * weight * (1.0 - weight));
}

float3 overSurface(half4 pixel) {
    return pixel.rgb + surfaceColor.rgb * (1.0 - pixel.a);
}

float luma(float3 rgb) {
    return dot(rgb, float3(0.2126, 0.7152, 0.0722));
}

float3 protectForeground(float3 rgb) {
    float3 linear = toLinearSrgb(clamp(rgb, 0.0, 1.0));
    float value = luma(linear);
    float target = clamp(value, contrastRange.x, contrastRange.y);
    if (abs(target - value) < 0.0001) return rgb;
    if (target > value) {
        linear = mix(linear, float3(1.0), (target - value) / max(1.0 - value, 0.001));
    } else {
        linear *= target / max(value, 0.001);
    }
    return fromLinearSrgb(linear);
}

// Outside the silhouette only a translucent cast shadow is emitted. Local differences in the
// live source strengthen it over text and artwork and let it recede over solid page backgrounds.
float contactShadow(float2 xy, float2 p, float2 normal, float2 lightDir) {
    if (appearance <= 0.0) return 0.0;
    float spread = min(7.0 * unit, min(halfSize.x, halfSize.y) * 0.35) * (1.0 + 0.15 * press);
    float2 offset = (float2(0.0, 0.9) - lightDir * 1.8) * unit * (1.0 + 0.3 * press);
    float distanceFromCast = materialEdge(p - offset).z;
    float falloff = 1.0 - smoothstep(0.0, max(spread, 0.01), distanceFromCast);
    if (falloff <= 0.0) return 0.0;
    float3 near = overSurface(content.eval(xy));
    float3 under = overSurface(content.eval(xy - normal * (spread + unit)));
    float detail = smoothstep(0.025, 0.25, length(under - near));
    return appearance * falloff * (0.024 + 0.24 * detail + 0.065 * highContrast) * (0.65 + 0.35 * luma(near));
}

half4 main(float2 xy) {
    float2 p = xy - center - cardShift;
    float3 edge = materialEdge(p);
    float2 lightDir = light / max(length(light), 0.001);
    float coverage = 1.0 - smoothstep(-0.55, 0.55, edge.z);
    float shadow = 0.0;
    if (coverage < 1.0) {
        shadow = contactShadow(xy, p, edge.xy, lightDir);
        if (coverage <= 0.0) return half4(0.0, 0.0, 0.0, shadow);
    }

    float rim = rimAt(edge.z);
    float3 rgb = overSurface(transmit(xy, p, edge.xy, rim));
    float brightness = luma(rgb);
    if (clearGlass > 0.5) {
        // Keep media at full resolution. Bright footage gains a graduated dark underlay beneath
        // the light controls; increased contrast deepens it independently of the display theme.
        float brightMedia = smoothstep(0.26, 0.94, brightness);
        rgb *= 1.0 - 0.35 * brightMedia;
    } else {
        float difference = sign(optics.y) * (luma(surfaceColor.rgb) - brightness);
        float clash = clamp((difference - 0.3) * 2.0, 0.0, 1.0);
        float cover = mix(optics.x, 1.0, abs(optics.y) * clash);
        rgb = mix(float3(brightness), rgb, optics.z) * optics.w;
        rgb = mix(rgb, surfaceColor.rgb, mix(cover, 0.9, highContrast));
    }
    rgb = mix(rgb, accentColor.rgb, accentAmount * mix(0.29, 0.21, highContrast));

    // Fresnel reflection and the opposite inner shade follow the local surface normal, aspect
    // ratio, device light and point of contact. Foreground labels are composited after this pass.
    float2 incidence = lightDir - 0.48 * p / max(halfSize, float2(0.001)) + (pointer - 0.5) * press;
    float side = dot(edge.xy, incidence / max(length(incidence), 0.001));
    // Bright arcs sit just inside the hairline, fading around the rounded ends.
    float inset = max(-edge.z, 0.0);
    float vertical = edge.y * edge.y;
    float facing = mix(vertical, vertical * vertical * vertical, edgeLight.z);
    float line = 1.0 - smoothstep(0.0, max(1.0, unit * 0.55), inset);
    float shine = 1.0 - smoothstep(0.0, 1.3 * unit, max(inset - 0.5 * unit, 0.0));
    float tail = edgeLight.z * 0.17 * (1.0 - smoothstep(0.0, 5.0 * unit, inset));
    float glint = (shine + tail) * (edgeLight.x * facing + 0.10 * max(side, 0.0));
    float spotSize = min(halfSize.x, halfSize.y) * 1.55;
    float spot = 1.0 - smoothstep(0.0, max(spotSize, 0.01), length(p - (pointer * 2.0 - 1.0) * halfSize));
    rgb = mix(rgb, float3(1.0), appearance * (glint + spot * press * 0.075));
    rgb *= 1.0 - appearance * line * mix(edgeLight.y, 0.48, edgeLight.z * abs(edge.x));
    rgb = mix(rgb, inkColor.rgb, flatPress * 0.075);

    // Protect the foreground after tint, illumination and contact, leaving the sheen at the
    // silhouette itself. Ordinary Clear keeps the media's detail and recommended 35% scrim.
    if (clearGlass < 0.5 || highContrast > 0.5) {
        float labelInset = min(unit * 3.0, min(halfSize.x, halfSize.y) * 0.65);
        float legible = smoothstep(0.0, max(labelInset, 0.01), -edge.z);
        rgb = mix(rgb, protectForeground(rgb), legible);
    }
    float border = highContrast * (1.0 - smoothstep(0.0, max(unit * 1.5, 1.0), -edge.z));
    rgb = mix(rgb, inkColor.rgb, border * 0.58);
    return half4(clamp(rgb, 0.0, 1.0) * coverage, coverage + shadow * (1.0 - coverage));
}
"""

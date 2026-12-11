@file:Suppress("unused")

package mega.privacy.android.app.presentation.multiaccount

import android.graphics.Bitmap
import android.graphics.RenderEffect
import android.graphics.Shader
import android.os.Build
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Rect
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.asComposeRenderEffect
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.clipPath
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.layer.GraphicsLayer
import androidx.compose.ui.graphics.layer.drawLayer
import androidx.compose.ui.graphics.rememberGraphicsLayer
import androidx.compose.ui.layout.boundsInRoot
import androidx.compose.ui.layout.onGloballyPositioned
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.IntSize
import androidx.compose.ui.unit.dp
import kotlin.math.roundToInt

/*
 * Liquid Glass engine (Android port of the "liquid glass" technique popularised by
 * Kyant0/AndroidLiquidGlass, aka the `backdrop` library).
 *
 * The library itself cannot be used here directly because it requires Compose 1.10+ and
 * Kotlin 2.2+, while this app builds with Compose 1.7.x / Kotlin 2.1.0. This file recreates
 * the same effect stack with the APIs already available in this build:
 *
 *   1. A frozen backdrop of the activity is drawn behind the panel (see ManagerActivity:
 *      the whole window is rendered into a Bitmap via a software Canvas before the panel
 *      opens, then exposed here as an ImageBitmap).
 *   2. The region of the backdrop under the panel is recorded into a GraphicsLayer.
 *   3. A RenderEffect is applied to that layer:
 *        - API 33+: AGSL RuntimeShader doing lens refraction + chromatic aberration +
 *          fresnel edge glow, chained after a gaussian blur.
 *        - API 31..32: gaussian blur only (RenderEffect.createBlurEffect).
 *        - API <31: translucent frosted overlay only.
 *   4. A specular surface is drawn on top (vertical sheen + inner highlight border),
 *      which completes the "liquid glass" look.
 */

/** Default corner radius used by the multi-account glass panel. */
val LiquidGlassCornerRadius = 28.dp

/** Default blur radius applied to the backdrop under a glass panel. */
val LiquidGlassBlurRadius = 10.dp

/** Whether this device can render a real glass effect (blur or better). */
fun supportsLiquidGlass(): Boolean = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S

/** Whether this device can render the full lens refraction shader. */
fun supportsLensRefraction(): Boolean = Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU

/**
 * AGSL shader used on API 33+ to bend the blurred backdrop like a thick piece of glass:
 * refraction towards the edges, chromatic aberration on the sampled channels and a
 * fresnel-style edge highlight.
 */
private const val LENS_SHADER_SRC = """
uniform shader uContent;
uniform float2 uResolution;
uniform float uStrength;

half4 main(float2 p) {
    float2 c = uResolution * 0.5;
    float2 d = p - c;
    float len = max(length(d), 1.0);
    float2 dir = d / len;
    float dist = len / max(c.x, 1.0);

    float refr = uStrength * dist * dist;
    float2 sp = p + dir * refr * uResolution.y;

    float ca = 0.4 + 2.2 * dist;
    half r = sample(uContent, sp + dir * ca).r;
    half g = sample(uContent, sp).g;
    half b = sample(uContent, sp - dir * ca).b;

    float edge = smoothstep(0.55, 1.05, dist);
    half3 col = half3(r, g, b) + half3(edge * 0.16 + 0.015);
    return half4(col, 1.0);
}
"""

/**
 * Renders the given [backdrop] snapshot as a full screen image behind the panel content.
 * The snapshot must cover the whole window (captured from the decor view) so the glass
 * panel can sample exactly the pixels that sit behind it.
 */
@Composable
fun GlassBackdropLayer(
    backdrop: ImageBitmap?,
    modifier: Modifier = Modifier,
) {
    if (backdrop == null) return
    Image(
        bitmap = backdrop,
        contentDescription = null,
        modifier = modifier.fillMaxSize(),
    )
}

/**
 * A liquid glass panel: samples the region of [backdrop] that sits behind the panel,
 * applies blur + lens refraction, and draws a specular surface on top.
 *
 * @param backdrop full window snapshot as [ImageBitmap], or null for the frosted fallback.
 * @param cornerRadius corner radius of the panel.
 * @param isDark whether the app is in dark mode (adjusts the sheen).
 * @param content panel content (a [Column] scope).
 */
@Composable
fun GlassPanel(
    modifier: Modifier = Modifier,
    backdrop: ImageBitmap?,
    cornerRadius: Dp = LiquidGlassCornerRadius,
    blurRadius: Dp = LiquidGlassBlurRadius,
    isDark: Boolean,
    content: @Composable ColumnScope.() -> Unit,
) {
    val panelBoundsState = remember { androidx.compose.runtime.mutableStateOf(Rect.Zero) }
    val glassLayer = rememberGraphicsLayer()
    val cornerRadiusPx = with(LocalDensity.current) { cornerRadius.toPx() }
    val blurPx = with(LocalDensity.current) { blurRadius.toPx() }
    val currentBackdrop = rememberUpdatedState(backdrop)

    Column(
        modifier = modifier
            .onGloballyPositioned { panelBoundsState.value = it.boundsInRoot() }
            .clip(RoundedCornerShape(cornerRadius))
            .drawGlass(
                layer = glassLayer,
                backdrop = currentBackdrop.value,
                panelBounds = panelBoundsState.value,
                cornerRadiusPx = cornerRadiusPx,
                blurPx = blurPx,
                isDark = isDark,
            ),
        content = content,
    )
}

/**
 * Full screen glass overlay container used while switching accounts: dims the frozen
 * backdrop and hosts a centered glass chip with the given content.
 */
@Composable
fun GlassDimOverlay(
    backdrop: ImageBitmap?,
    isDark: Boolean,
    modifier: Modifier = Modifier,
    content: @Composable BoxScope.() -> Unit = {},
) {
    Box(
        modifier = modifier
            .fillMaxSize()
            .drawBehind {
                val scrim = if (isDark) Color.Black.copy(alpha = 0.45f) else Color.Black.copy(alpha = 0.25f)
                drawRect(scrim)
            }
    ) {
        GlassBackdropLayer(backdrop = backdrop)
        Box(
            modifier = Modifier
                .fillMaxSize()
                .drawBehind {
                    drawRect(if (isDark) Color.Black.copy(alpha = 0.30f) else Color.Black.copy(alpha = 0.18f))
                }
        )
        content()
    }
}

private fun Modifier.drawGlass(
    layer: GraphicsLayer,
    backdrop: ImageBitmap?,
    panelBounds: Rect,
    cornerRadiusPx: Float,
    blurPx: Float,
    isDark: Boolean,
): Modifier = drawBehind {
    val bmp = backdrop
    if (bmp == null) {
        // Frosted fallback: translucent surface only.
        drawGlassSurface(isDark)
        return@drawBehind
    }

    val srcOffsetX = panelBounds.left.roundToInt().coerceAtLeast(0)
    val srcOffsetY = panelBounds.top.roundToInt().coerceAtLeast(0)
    val srcW = size.width.roundToInt().coerceAtLeast(1)
    val srcH = size.height.roundToInt().coerceAtLeast(1)
    val bitmapW = bmp.width
    val bitmapH = bmp.height
    val clampedW = minOf(srcW, (bitmapW - srcOffsetX).coerceAtLeast(1))
    val clampedH = minOf(srcH, (bitmapH - srcOffsetY).coerceAtLeast(1))

    // Record the region of the snapshot under this panel into its own layer.
    layer.record(
        size = IntSize(clampedW, clampedH),
        density = this,
        layoutDirection = layoutDirection,
    ) {
        drawImage(
            image = bmp,
            srcOffset = androidx.compose.ui.unit.IntOffset(srcOffsetX, srcOffsetY),
            srcSize = IntSize(clampedW, clampedH),
            dstOffset = androidx.compose.ui.unit.IntOffset.Zero,
            dstSize = IntSize(clampedW, clampedH),
        )
    }

    layer.renderEffect = buildGlassRenderEffect(clampedW.toFloat(), clampedH.toFloat(), blurPx)

    clipGlassShape(cornerRadiusPx) {
        drawLayer(layer)
        drawGlassSurface(isDark)
    }
}

private fun DrawScope.clipGlassShape(cornerRadiusPx: Float, block: DrawScope.() -> Unit) {
    val path = androidx.compose.ui.graphics.Path().apply {
        addRoundRect(
            androidx.compose.ui.geometry.RoundRect(
                rect = Rect(0f, 0f, size.width, size.height),
                cornerRadius = androidx.compose.ui.geometry.CornerRadius(cornerRadiusPx, cornerRadiusPx),
            )
        )
    }
    clipPath(path) { block() }
}

/**
 * Specular surface: subtle vertical sheen plus an inner highlight border that catches
 * the light at the top edge - the finishing touch of the liquid glass look.
 */
private fun DrawScope.drawGlassSurface(isDark: Boolean) {
    val topAlpha = if (isDark) 0.14f else 0.20f
    val bottomAlpha = if (isDark) 0.05f else 0.08f
    drawRect(
        brush = Brush.verticalGradient(
            colors = listOf(
                Color.White.copy(alpha = topAlpha),
                Color.White.copy(alpha = bottomAlpha),
            )
        )
    )
    val stroke = 1.2.dp.toPx()
    val inset = stroke / 2f
    val corner = 26.dp.toPx() - inset
    drawRoundRect(
        brush = Brush.verticalGradient(
            colors = listOf(
                Color.White.copy(alpha = 0.55f),
                Color.White.copy(alpha = 0.10f),
                Color.White.copy(alpha = 0.02f),
            )
        ),
        topLeft = Offset(inset, inset),
        size = androidx.compose.ui.geometry.Size(size.width - stroke, size.height - stroke),
        cornerRadius = androidx.compose.ui.geometry.CornerRadius(corner, corner),
        style = androidx.compose.ui.graphics.drawscope.Stroke(width = stroke),
    )
}

/**
 * Builds the RenderEffect stack for the glass layer:
 *  - API 33+: blur chained into the AGSL lens shader.
 *  - API 31..32: blur only.
 *  - below: null (plain sampled backdrop, the surface overlay still gives a glass feel).
 */
private fun buildGlassRenderEffect(
    widthPx: Float,
    heightPx: Float,
    blurPx: Float,
): androidx.compose.ui.graphics.RenderEffect? {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return null

    val blurEffect = RenderEffect.createBlurEffect(blurPx, blurPx, Shader.TileMode.CLAMP)

    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) {
        return blurEffect.asComposeRenderEffect()
    }

    val shader = android.graphics.RuntimeShader(LENS_SHADER_SRC)
    shader.setFloatUniform("uResolution", widthPx, heightPx)
    shader.setFloatUniform("uStrength", 0.055f)
    val lensEffect = RenderEffect.createRuntimeShaderEffect(shader, "uContent")
    return RenderEffect.createChainEffect(lensEffect, blurEffect).asComposeRenderEffect()
}

/**
 * Small glass chip surface for buttons inside a glass panel.
 */
@Composable
fun GlassChip(
    modifier: Modifier = Modifier,
    isDark: Boolean,
    enabled: Boolean = true,
    content: @Composable BoxScope.() -> Unit,
) {
    val base = if (isDark) Color.White.copy(alpha = 0.12f) else Color.White.copy(alpha = 0.55f)
    val alpha = if (enabled) 1f else 0.45f
    Box(
        modifier = modifier
            .clip(RoundedCornerShape(20.dp))
            .background(base.copy(alpha = base.alpha * alpha))
            .graphicsLayer { this.alpha = alpha },
        contentAlignment = Alignment.Center,
        content = content,
    )
}

/** Helper to convert a [Bitmap] snapshot into an [ImageBitmap] once. */
fun Bitmap.asGlassBackdrop(): ImageBitmap = asImageBitmap()

/** Full window snapshot wrapper in pixels. */
data class GlassBackdrop(val bitmap: Bitmap) {
    val imageBitmap: ImageBitmap = bitmap.asImageBitmap()
    val sizePx: IntSize = IntSize(bitmap.width, bitmap.height)
}

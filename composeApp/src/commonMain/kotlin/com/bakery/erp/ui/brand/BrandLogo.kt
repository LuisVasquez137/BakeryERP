package com.bakery.erp.ui.brand

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameNanos
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.drawscope.DrawScope
import androidx.compose.ui.graphics.drawscope.clipRect
import androidx.compose.ui.graphics.drawscope.scale
import androidx.compose.ui.graphics.drawscope.translate
import androidx.compose.ui.graphics.drawscope.withTransform
import androidx.compose.ui.graphics.vector.PathParser
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.role
import androidx.compose.ui.semantics.semantics
import com.bakery.erp.AppBrand
import com.bakery.erp.ui.theme.BrandColors

/** Duración de la animación de entrada del logo (splash). */
const val BRAND_WORDMARK_ANIMATION_MS = 1350

/**
 * Lo más que avanza la animación en un cuadro. Al abrir la app el teléfono está ocupado armando
 * el Home y se salta cuadros (hasta ~1 s); con el reloj real la animación brincaba al final o se
 * quedaba a medias. Con este tope, una trabada solo la pausa y sigue donde iba.
 */
private const val MAX_FRAME_STEP_MS = 34f

// Recorte del lienzo del SVG (480×480) al contenido del logo, con 2 unidades de aire.
private const val VIEW_X = 83f
private const val VIEW_Y = 198f
private const val VIEW_W = 314f
private const val VIEW_H = 84f

// Tallo de la espiga en x (para dibujarlo de izquierda a derecha) y centro de la cabeza.
private const val STEM_START_X = 210f
private const val STEM_END_X = 369f
private val HEAD_PIVOT = Offset(372f, 269.3f)

private class WordmarkShapes(
    /** M, palo de la i, g, a, n, d, o — en el orden en que entran. */
    val letters: List<Path>,
    val dot: Path,
    val stem: Path,
    val head: Path,
)

private fun parse(d: String): Path = PathParser().parsePathString(d).toPath()

private val shapes: WordmarkShapes by lazy {
    with(BrandLogoPaths) {
        WordmarkShapes(
            letters = listOf(M, I_STEM, G, A, N, D, O).map(::parse),
            dot = parse(I_DOT),
            stem = parse(WHEAT_STEM),
            // Cada trazo empieza con "M" absoluto, así que se pueden unir en uno solo.
            head = parse(WHEAT_HEAD.joinToString("")),
        )
    }
}

/**
 * Logo completo (letras + espiga), dibujado con los trazos del SVG: nítido a cualquier tamaño
 * y sin PNG. El ancho sale del alto (o al revés) con la proporción del logo.
 *
 * - Fondo claro: colores por defecto (letras azules).
 * - Barra azul de marca: `letterColor = Color.White` (la espiga sigue naranja).
 * - `animated = true`: entrada del splash, dura [BRAND_WORDMARK_ANIMATION_MS] de cuadros
 *   dibujados (no de reloj); [onFinished] avisa cuando el logo quedó completo.
 */
@Composable
fun BrandWordmark(
    modifier: Modifier = Modifier,
    letterColor: Color = BrandColors.LogoBlue,
    accentColor: Color = BrandColors.LogoOrange,
    animated: Boolean = false,
    onFinished: (() -> Unit)? = null,
) {
    val total = BRAND_WORDMARK_ANIMATION_MS.toFloat()
    var elapsedMs by remember { mutableFloatStateOf(if (animated) 0f else total) }
    if (animated) {
        val finished by rememberUpdatedState(onFinished)
        LaunchedEffect(Unit) {
            var last = withFrameNanos { it }
            while (elapsedMs < total) {
                val now = withFrameNanos { it }
                val stepMs = ((now - last) / 1_000_000f).coerceIn(0f, MAX_FRAME_STEP_MS)
                last = now
                elapsedMs = (elapsedMs + stepMs).coerceAtMost(total)
            }
            finished?.invoke()
        }
    }
    Canvas(
        modifier
            .aspectRatio(VIEW_W / VIEW_H)
            .semantics {
                contentDescription = AppBrand.NAME
                role = Role.Image
            }
    ) {
        val elapsed = elapsedMs
        val s = size.width / VIEW_W
        withTransform({
            scale(s, s, pivot = Offset.Zero)
            translate(-VIEW_X, -VIEW_Y)
        }) {
            drawWordmark(elapsed, letterColor, accentColor)
        }
    }
}

/** Avance 0..1 de una pieza que empieza en [startMs] y dura [durationMs]. */
private fun phase(elapsed: Float, startMs: Float, durationMs: Float): Float =
    ((elapsed - startMs) / durationMs).coerceIn(0f, 1f)

private fun DrawScope.drawWordmark(elapsed: Float, letterColor: Color, accentColor: Color) {
    val shapes = shapes

    // 1) Letras: suben desde abajo con un pequeño rebote, una tras otra.
    shapes.letters.forEachIndexed { i, letter ->
        val p = phase(elapsed, startMs = i * 75f, durationMs = 420f)
        if (p <= 0f) return@forEachIndexed
        val alpha = (p / 0.45f).coerceAtMost(1f)
        val dy = (1f - backOut(p)) * 22f
        translate(top = dy) { drawPath(letter, letterColor, alpha = alpha) }
    }

    // 2) Punto de la i: cae desde arriba y rebota.
    val dotP = phase(elapsed, startMs = 470f, durationMs = 520f)
    if (dotP > 0f) {
        val dy = (1f - bounceOut(dotP)) * -42f
        translate(top = dy) {
            drawPath(shapes.dot, accentColor, alpha = (dotP / 0.2f).coerceAtMost(1f))
        }
    }

    // 3) Tallo de la espiga: se traza de izquierda a derecha.
    val stemP = phase(elapsed, startMs = 600f, durationMs = 430f)
    if (stemP > 0f) {
        val right = STEM_START_X + (STEM_END_X - STEM_START_X) * easeOutCubic(stemP)
        clipRect(left = STEM_START_X - 2f, top = VIEW_Y, right = right, bottom = VIEW_Y + VIEW_H) {
            drawPath(shapes.stem, accentColor)
        }
    }

    // 4) Cabeza de la espiga: brota desde la punta del tallo.
    val headP = phase(elapsed, startMs = 900f, durationMs = 450f)
    if (headP > 0f) {
        val k = backOut(headP).coerceAtLeast(0f)
        scale(scaleX = k, scaleY = k, pivot = HEAD_PIVOT) {
            drawPath(shapes.head, accentColor, alpha = (headP / 0.35f).coerceAtMost(1f))
        }
    }
}

private fun easeOutCubic(x: Float): Float {
    val y = 1f - x
    return 1f - y * y * y
}

/** Pasa un poco del final y regresa (rebote suave). */
private fun backOut(x: Float): Float {
    val c1 = 1.70158f
    val c3 = c1 + 1f
    val y = x - 1f
    return 1f + c3 * y * y * y + c1 * y * y
}

/** Rebote de pelota (easeOutBounce). */
private fun bounceOut(x: Float): Float {
    val n1 = 7.5625f
    val d1 = 2.75f
    return when {
        x < 1f / d1 -> n1 * x * x
        x < 2f / d1 -> { val y = x - 1.5f / d1; n1 * y * y + 0.75f }
        x < 2.5f / d1 -> { val y = x - 2.25f / d1; n1 * y * y + 0.9375f }
        else -> { val y = x - 2.625f / d1; n1 * y * y + 0.984375f }
    }
}

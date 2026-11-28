package com.bakery.erp.presentation.purchases

import androidx.compose.animation.core.Animatable
import androidx.compose.animation.core.FastOutSlowInEasing
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.Spring
import androidx.compose.animation.core.spring
import androidx.compose.animation.core.tween
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.remember
import androidx.compose.runtime.getValue
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathMeasure
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.drawscope.rotate
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.hapticfeedback.HapticFeedbackType
import androidx.compose.ui.platform.LocalHapticFeedback
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import com.bakery.erp.ui.theme.BrandColors
import com.bakery.erp.util.fmtMoney
import kotlinx.coroutines.coroutineScope
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.sin

private class BurstPiece(
    val angle: Float, val speed: Float, val sizeDp: Float, val spin: Float,
    val colorIndex: Int, val isRect: Boolean, val delay: Float
)

/**
 * Celebración de "factura saldada": velo de marca, círculo verde que rebota, palomita que se
 * dibuja, dos ondas y una explosión de confeti. Dura unos 2.4 s y luego llama [onFinished]
 * (la pantalla regresa a la lista). Un toque la salta: quien paga cinco facturas seguidas no
 * tiene por qué esperarla cinco veces.
 */
@Composable
internal fun PaymentSettledCelebration(
    celebration: PurchaseSettledCelebration,
    onFinished: () -> Unit
) {
    val onFinishedLatest by rememberUpdatedState(onFinished)
    // Toque y fin de la animación pueden llegar los dos: regresar dos veces sacaría al
    // usuario del módulo.
    val done = remember { booleanArrayOf(false) }
    val finish = { if (!done[0]) { done[0] = true; onFinishedLatest() } }
    val haptics = LocalHapticFeedback.current

    val scrim = remember { Animatable(0f) }
    val circle = remember { Animatable(0f) }
    val check = remember { Animatable(0f) }
    val ripple = remember { Animatable(0f) }
    val burst = remember { Animatable(0f) }
    val text = remember { Animatable(0f) }

    val colors = listOf(
        BrandColors.Accent, BrandColors.ChartSky, BrandColors.Teal,
        BrandColors.AccentIcon, BrandColors.Success, Color_White
    )
    val pieces = remember {
        var seed = 29
        fun next(): Float { seed = (seed * 1103515245 + 12345) and 0x7fffffff; return (seed % 1000) / 1000f }
        List(70) { i ->
            BurstPiece(
                angle = (next() * 2f * PI).toFloat(),
                speed = 0.45f + next() * 0.65f,
                sizeDp = 5f + next() * 6f,
                spin = (next() - 0.5f) * 1080f,
                colorIndex = i % colors.size,
                isRect = i % 3 != 0,
                delay = next() * 0.12f
            )
        }
    }

    LaunchedEffect(celebration.purchaseId) {
        coroutineScope {
            launch { scrim.animateTo(1f, tween(220)) }
            delay(120)
            haptics.performHapticFeedback(HapticFeedbackType.LongPress)
            launch {
                circle.animateTo(1f, spring(dampingRatio = Spring.DampingRatioMediumBouncy, stiffness = Spring.StiffnessLow))
            }
            launch { ripple.animateTo(1f, tween(1100, easing = FastOutSlowInEasing)) }
            delay(220)
            launch { burst.animateTo(1f, tween(1700, easing = LinearEasing)) }
            launch { check.animateTo(1f, tween(420, easing = FastOutSlowInEasing)) }
            delay(200)
            launch { text.animateTo(1f, tween(420, easing = FastOutSlowInEasing)) }
        }
        delay(1250)
        // Salida: todo se desvanece junto antes de regresar a la lista.
        coroutineScope {
            launch { scrim.animateTo(0f, tween(280)) }
            launch { text.animateTo(0f, tween(220)) }
            launch { circle.animateTo(0f, tween(280)) }
        }
        finish()
    }

    Box(
        modifier = Modifier
            .fillMaxSize()
            .background(BrandColors.Primary.copy(alpha = 0.88f * scrim.value))
            .clickable(
                interactionSource = remember { MutableInteractionSource() },
                indication = null,
                onClick = { finish() }
            ),
        contentAlignment = Alignment.Center
    ) {
        // Confeti y ondas en todo el velo, centrados en el círculo.
        Canvas(Modifier.fillMaxSize()) {
            val center = Offset(size.width / 2f, size.height / 2f - 60.dp.toPx())
            val radius = 56.dp.toPx()

            // Dos ondas que salen del círculo.
            listOf(0f, 0.25f).forEach { lag ->
                val p = ((ripple.value - lag) / (1f - lag)).coerceIn(0f, 1f)
                if (p > 0f && p < 1f) {
                    drawCircle(
                        color = BrandColors.Success.copy(alpha = (1f - p) * 0.55f * scrim.value),
                        radius = radius * (1f + p * 1.8f),
                        center = center,
                        style = Stroke(width = (6f * (1f - p) + 1f).dp.toPx())
                    )
                }
            }

            // Explosión: cada pieza sale disparada, frena y cae con gravedad.
            val reach = minOf(size.width, size.height) * 0.55f
            pieces.forEach { piece ->
                val t = ((burst.value - piece.delay) / (1f - piece.delay)).coerceIn(0f, 1f)
                if (t <= 0f || t >= 1f) return@forEach
                val travel = (1f - (1f - t) * (1f - t)) * reach * piece.speed
                val gravity = t * t * reach * 0.6f
                val x = center.x + cos(piece.angle) * travel
                val y = center.y + sin(piece.angle) * travel + gravity
                val alpha = (if (t > 0.7f) (1f - t) / 0.3f else 1f) * scrim.value
                val s = piece.sizeDp.dp.toPx()
                val c = colors[piece.colorIndex].copy(alpha = alpha)
                rotate(piece.spin * t, pivot = Offset(x, y)) {
                    if (piece.isRect) drawRect(c, topLeft = Offset(x - s / 2, y - s / 4), size = Size(s, s / 2))
                    else drawCircle(c, s / 2.5f, Offset(x, y))
                }
            }
        }

        Column(
            horizontalAlignment = Alignment.CenterHorizontally,
            modifier = Modifier.padding(horizontal = 32.dp)
        ) {
            // Círculo verde con la palomita dibujándose.
            Canvas(
                Modifier
                    .size(112.dp)
                    .graphicsLayer {
                        scaleX = circle.value
                        scaleY = circle.value
                        alpha = circle.value.coerceIn(0f, 1f)
                    }
            ) {
                drawCircle(BrandColors.Success)
                drawCircle(Color_White.copy(alpha = 0.18f), radius = size.minDimension / 2f, style = Stroke(4.dp.toPx()))
                val path = Path().apply {
                    moveTo(size.width * 0.28f, size.height * 0.53f)
                    lineTo(size.width * 0.44f, size.height * 0.68f)
                    lineTo(size.width * 0.73f, size.height * 0.37f)
                }
                val measure = PathMeasure().apply { setPath(path, false) }
                val partial = Path()
                measure.getSegment(0f, measure.length * check.value, partial, true)
                drawPath(
                    partial,
                    color = Color_White,
                    style = Stroke(width = 9.dp.toPx(), cap = StrokeCap.Round, join = StrokeJoin.Round)
                )
            }

            Spacer(Modifier.height(28.dp))

            Column(
                horizontalAlignment = Alignment.CenterHorizontally,
                verticalArrangement = Arrangement.spacedBy(6.dp),
                modifier = Modifier.graphicsLayer {
                    alpha = text.value
                    translationY = (1f - text.value) * 24.dp.toPx()
                }
            ) {
                Text(
                    "¡Factura saldada!",
                    style = MaterialTheme.typography.headlineMedium,
                    fontWeight = FontWeight.Bold,
                    color = Color_White,
                    textAlign = TextAlign.Center
                )
                val who = celebration.supplierName.ifEmpty { "Proveedor" } +
                    celebration.invoiceNumber.takeIf { it.isNotBlank() }?.let { " · Factura $it" }.orEmpty()
                Text(
                    who,
                    style = MaterialTheme.typography.bodyLarge,
                    color = Color_White.copy(alpha = 0.9f),
                    textAlign = TextAlign.Center
                )
                Spacer(Modifier.height(4.dp))
                Surface(
                    shape = RoundedCornerShape(50),
                    color = BrandColors.Accent
                ) {
                    Text(
                        "Q${celebration.amountPaid.fmtMoney()} pagado",
                        style = MaterialTheme.typography.titleMedium,
                        fontWeight = FontWeight.Bold,
                        color = BrandColors.OnAccent,
                        modifier = Modifier.padding(horizontal = 18.dp, vertical = 6.dp)
                    )
                }
            }
        }
    }
}

private val Color_White = androidx.compose.ui.graphics.Color.White

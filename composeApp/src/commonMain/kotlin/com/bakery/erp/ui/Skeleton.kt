package com.bakery.erp.ui

import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.unit.dp
import com.bakery.erp.ui.theme.BrandColors

/**
 * Brillo que recorre los bloques grises mientras algo carga. Se pide UNA vez por pantalla (o
 * por sección) y se pasa a todos sus [SkeletonBox]: así todos los bloques brillan al mismo
 * compás en vez de que cada uno lleve su propio reloj.
 */
@Composable
fun rememberShimmerBrush(): Brush {
    val transition = rememberInfiniteTransition(label = "shimmer")
    val x by transition.animateFloat(
        initialValue = -600f,
        targetValue = 1600f,
        animationSpec = infiniteRepeatable(tween(durationMillis = 1300, easing = LinearEasing), RepeatMode.Restart),
        label = "shimmerX"
    )
    val base = BrandColors.ChartTrack
    return Brush.linearGradient(
        colors = listOf(base, Color.White.copy(alpha = 0.9f), base),
        start = Offset(x, 0f),
        end = Offset(x + 500f, 250f)
    )
}

/** Bloque gris del esqueleto: el hueco de un texto, ícono o gráfica que todavía no llega. */
@Composable
fun SkeletonBox(
    brush: Brush,
    modifier: Modifier = Modifier,
    shape: Shape = RoundedCornerShape(8.dp)
) {
    Box(modifier.clip(shape).background(brush))
}

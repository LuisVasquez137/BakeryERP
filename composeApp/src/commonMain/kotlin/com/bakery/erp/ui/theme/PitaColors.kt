package com.bakery.erp.ui.theme

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.compositionLocalOf
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.StrokeCap
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import com.bakery.erp.model.PitaColor

/**
 * Los colores de pita de los paches (ver `model/PitaColor.kt`). NO son de la marca: tienen que
 * parecerse a la pita de verdad, por eso viven aparte de [BrandColors] y nunca se usan para
 * estados. [strong] es la franja o el punto; [soft] tiñe la fila sin quitarle lectura al número.
 */
data class PitaSwatch(val strong: Color, val soft: Color, val needsOutline: Boolean = false)

private val swatches: Map<String, PitaSwatch> = mapOf(
    "AZUL" to PitaSwatch(Color(0xFF1E5BD8), Color(0xFFDCE6FA)),
    "CELESTE" to PitaSwatch(Color(0xFF29B6F6), Color(0xFFDDF3FD)),
    "AMARILLO" to PitaSwatch(Color(0xFFF2C200), Color(0xFFFFF5C9)),
    "ROJO" to PitaSwatch(Color(0xFFD32F2F), Color(0xFFFBE0E0)),
    "VERDE" to PitaSwatch(Color(0xFF2E9E44), Color(0xFFDDF2E1)),
    "MORADO" to PitaSwatch(Color(0xFF7B3FB5), Color(0xFFECE1F6)),
    "ROSADO" to PitaSwatch(Color(0xFFEC5F94), Color(0xFFFCE3ED)),
    "NARANJA" to PitaSwatch(Color(0xFFF57C00), Color(0xFFFFE9D3)),
    "CAFE" to PitaSwatch(Color(0xFF7A5230), Color(0xFFEFE5DC)),
    "BLANCO" to PitaSwatch(Color(0xFFFFFFFF), Color(0xFFF6F6F6), needsOutline = true),
    "NEGRO" to PitaSwatch(Color(0xFF222222), Color(0xFFE7E7E7))
)

/** La del primer color: es la que tiñe la fila. */
fun pitaSwatch(key: String?): PitaSwatch? = swatches[PitaColor.colors(key).firstOrNull()]

private fun pitaStrong(key: String?): List<Color> = PitaColor.colors(key).mapNotNull { swatches[it]?.strong }

private val outline = Color(0xFF9E9E9E)

/**
 * El punto de color de la pita (lista, tarjetas, selector). Nada si el producto no tiene pita.
 * Dos colores: mitad y mitad. Cruzada: una X, como va amarrada.
 */
@Composable
fun PitaDot(key: String?, size: Dp = 14.dp, modifier: Modifier = Modifier) {
    val s = pitaSwatch(key) ?: return
    val colors = pitaStrong(key)
    if (PitaColor.isCrossed(key)) {
        Canvas(modifier.size(size)) {
            val w = this.size.width
            val edge = w * 0.14f
            val stroke = w * 0.28f
            drawLine(colors.last(), Offset(w - edge, edge), Offset(edge, w - edge), stroke, StrokeCap.Round)
            drawLine(colors.first(), Offset(edge, edge), Offset(w - edge, w - edge), stroke, StrokeCap.Round)
        }
        return
    }
    if (colors.size == 2) {
        Canvas(modifier.size(size)) {
            drawArc(colors[0], 90f, 180f, useCenter = true)
            drawArc(colors[1], 270f, 180f, useCenter = true)
        }
        return
    }
    Box(
        modifier
            .size(size)
            .background(s.strong, CircleShape)
            .border(1.dp, if (s.needsOutline) outline else s.strong, CircleShape)
    )
}

/** La franja gruesa a la izquierda de una fila; la fila debe medir su alto (IntrinsicSize.Min). */
@Composable
fun PitaStripe(key: String?, modifier: Modifier = Modifier) {
    val s = pitaSwatch(key)
    val colors = pitaStrong(key)
    if (colors.size == 2) {
        Column(modifier.width(6.dp).fillMaxHeight().clip(RoundedCornerShape(3.dp))) {
            colors.forEach { Box(Modifier.weight(1f).fillMaxWidth().background(it)) }
        }
        return
    }
    Box(
        modifier
            .width(6.dp)
            .fillMaxHeight()
            .background(s?.strong ?: Color.Transparent, RoundedCornerShape(3.dp))
            .then(if (s?.needsOutline == true) Modifier.border(1.dp, outline, RoundedCornerShape(3.dp)) else Modifier)
    )
}

/** Fondo tintado de la fila de un pache; transparente si no tiene pita. */
fun pitaRowTint(key: String?): Color = pitaSwatch(key)?.soft ?: Color.Transparent

/** Distintivo de las notas de paches, para que no se confundan con las del pan. */
@Composable
fun PachesChip(modifier: Modifier = Modifier) = BrandChip("Paches", ChipTone.BRAND, ChipEmphasis.SOLID, modifier)

/**
 * productId → clave de pita, para pantallas compartidas con el pan (el lote): el pan no tiene
 * pita y no pinta nada. Lo provee la pantalla del lote.
 */
val LocalPitaColors = compositionLocalOf<Map<String, String>> { emptyMap() }

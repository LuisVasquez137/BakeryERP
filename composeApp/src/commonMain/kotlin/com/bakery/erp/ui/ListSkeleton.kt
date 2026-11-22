package com.bakery.erp.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.contentDescription
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.unit.dp

/** Qué va a la izquierda de cada fila de la lista que se está esperando. */
enum class SkeletonLeading { NONE, ICON, AVATAR, PHOTO }

/**
 * Lista "fantasma" mientras llega la primera carga: tarjetas con la forma de las filas reales
 * (ícono/foto, nombre, detalle y un chip o monto a la derecha). Se siente más rápido que una
 * ruedita al centro porque la pantalla ya tiene su forma y nada salta al llegar los datos.
 *
 * Solo para la PRIMERA carga de una lista. Guardar, cobrar o cualquier espera que la persona
 * provocó sigue con ruedita / `LoadingOverlay`: ahí lo que importa es "se está procesando".
 *
 * Es una Column (no Lazy): cabe tanto en un Box como dentro de un `item {}` de LazyColumn.
 */
@Composable
fun ListSkeleton(
    modifier: Modifier = Modifier,
    rows: Int = 6,
    leading: SkeletonLeading = SkeletonLeading.ICON,
    contentPadding: PaddingValues = PaddingValues(16.dp)
) {
    val brush = rememberShimmerBrush()
    Column(
        modifier = modifier
            .fillMaxWidth()
            .padding(contentPadding)
            .semantics { contentDescription = "Cargando" },
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        repeat(rows) { i -> SkeletonRow(brush, leading, i) }
    }
}

@Composable
private fun SkeletonRow(brush: Brush, leading: SkeletonLeading, index: Int) {
    // Anchos que varían un poco entre filas: todas iguales se ve como una rejilla, no como datos.
    val titleWidth = TITLE_WIDTHS[index % TITLE_WIDTHS.size]
    val detailWidth = DETAIL_WIDTHS[index % DETAIL_WIDTHS.size]
    Surface(
        shape = RoundedCornerShape(12.dp),
        color = Color.White,
        tonalElevation = 0.dp,
        shadowElevation = 1.dp,
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 14.dp, vertical = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            when (leading) {
                SkeletonLeading.NONE -> Unit
                SkeletonLeading.ICON -> SkeletonBox(brush, Modifier.size(40.dp), RoundedCornerShape(10.dp))
                SkeletonLeading.AVATAR -> SkeletonBox(brush, Modifier.size(44.dp), CircleShape)
                SkeletonLeading.PHOTO -> SkeletonBox(brush, Modifier.size(56.dp), RoundedCornerShape(10.dp))
            }
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                SkeletonBox(brush, Modifier.fillMaxWidth(titleWidth).height(16.dp), RoundedCornerShape(8.dp))
                SkeletonBox(brush, Modifier.fillMaxWidth(detailWidth).height(12.dp), RoundedCornerShape(6.dp))
            }
            SkeletonBox(brush, Modifier.width(56.dp).height(22.dp), RoundedCornerShape(11.dp))
        }
    }
}

private val TITLE_WIDTHS = listOf(0.72f, 0.55f, 0.8f, 0.62f, 0.68f, 0.5f)
private val DETAIL_WIDTHS = listOf(0.45f, 0.6f, 0.38f, 0.52f, 0.4f, 0.58f)

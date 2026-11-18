package com.bakery.erp.presentation.dispatch

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.bakery.erp.ui.theme.BrandColors

/**
 * Franja bajo el encabezado, en toda la app, mientras alguna recepción de las sucursales del
 * usuario esté "recibida" con el pan sin entrar al inventario. Se va sola al completarse.
 * La recepción normal no pasa por aquí (su overlay corto la cubre): esto es para cuando
 * falló o la app se cerró a medias, y para que nadie tenga que ir a buscarlo a Reparto.
 */
@Composable
fun PendingReceptionsStrip(viewModel: DispatchViewModel) {
    val state by viewModel.pendingReceptions.collectAsState()
    if (state.notes.isEmpty()) return
    val what = state.notes.singleOrNull()?.let { n ->
        "la recepción de ${n.originBranchName.ifEmpty { "la planta" }} en " +
            n.destinationBranchName.ifEmpty { "la sucursal" }
    } ?: "${state.notes.size} recepciones"

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(BrandColors.DangerSoft)
            .padding(horizontal = 16.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        Icon(Icons.Default.Warning, contentDescription = null, tint = BrandColors.Danger)
        Column(modifier = Modifier.weight(1f)) {
            Text(
                "Falta cargar el inventario de $what",
                style = MaterialTheme.typography.bodyMedium,
                fontWeight = FontWeight.SemiBold,
                color = BrandColors.Danger
            )
            Text(
                state.error ?: "El conteo ya está guardado; no lo vuelvas a contar.",
                style = MaterialTheme.typography.bodySmall,
                color = BrandColors.TextSlate
            )
        }
        Button(
            onClick = viewModel::retryPendingReceptions,
            enabled = !state.isRetrying,
            colors = ButtonDefaults.buttonColors(
                containerColor = BrandColors.Danger,
                contentColor = Color.White
            )
        ) {
            if (state.isRetrying) {
                CircularProgressIndicator(
                    modifier = Modifier.size(16.dp),
                    strokeWidth = 2.dp,
                    color = Color.White
                )
                Spacer(Modifier.width(8.dp))
            }
            Text("Reintentar")
        }
    }
}

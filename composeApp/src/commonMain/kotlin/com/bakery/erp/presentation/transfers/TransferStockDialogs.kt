package com.bakery.erp.presentation.transfers

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.bakery.erp.ui.theme.BrandColors

/**
 * Lo que sale al enviar un traslado sin existencia (`model/TransferStockCheck.kt`): esperar al
 * lote ([StockTransferUiState.sendHold]) o confirmar el envío de más ([StockTransferUiState.sendConfirm]).
 * Lo usan el formulario de traslado y el detalle del pedido.
 */
@Composable
internal fun TransferStockDialogs(state: StockTransferUiState, viewModel: StockTransferViewModel) {
    state.sendHold?.let { msg ->
        AlertDialog(
            onDismissRequest = { viewModel.dismissSendConfirm() },
            title = { Text("Todavía no ha salido del lote") },
            text = { Text(msg, color = BrandColors.TextSlate) },
            confirmButton = { Button(onClick = { viewModel.dismissSendConfirm() }) { Text("Entendido") } }
        )
    }
    state.sendConfirm?.let { msg ->
        AlertDialog(
            onDismissRequest = { viewModel.dismissSendConfirm() },
            title = { Text("No hay suficiente en el inventario") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(msg, color = BrandColors.TextSlate, style = MaterialTheme.typography.bodyMedium)
                }
            },
            confirmButton = {
                Button(onClick = { viewModel.confirmPendingSend() }) {
                    Text("Enviar de todas formas", fontWeight = FontWeight.SemiBold)
                }
            },
            dismissButton = { TextButton(onClick = { viewModel.dismissSendConfirm() }) { Text("No enviar") } }
        )
    }
}

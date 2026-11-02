package com.bakery.erp.presentation.purchases

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material3.FilterChip
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.bakery.erp.model.BankAccount
import com.bakery.erp.model.PurchasePaymentMethod
import com.bakery.erp.model.TREASURY_CASH_GENERAL

/**
 * "¿De dónde salió?": caja general o una de las cuentas de banco. Reemplaza a la forma de pago
 * cuando la empresa tiene cuentas dadas de alta; el método sale solo (caja general = efectivo,
 * banco = transferencia o cheque) y la tesorería descuenta de esa cuenta.
 *
 * Sin cuentas en el catálogo se ve la forma de pago de siempre.
 */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun PaymentSourcePicker(
    accounts: List<BankAccount>,
    sourceId: String,
    onSource: (String) -> Unit,
    method: String,
    onMethod: (String) -> Unit,
    reference: String,
    onReference: (String) -> Unit,
    referenceMissing: Boolean
) {
    if (accounts.isEmpty()) {
        Text("Forma de pago", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            PurchasePaymentMethod.all.forEach { m ->
                FilterChip(selected = method == m, onClick = { onMethod(m) }, label = { Text(PurchasePaymentMethod.label(m)) })
            }
        }
        if (PurchasePaymentMethod.requiresReference(method)) {
            OutlinedTextField(
                value = reference,
                onValueChange = onReference,
                label = { Text(if (method == PurchasePaymentMethod.CHECK) "No. de cheque" else "No. de boleta / referencia") },
                isError = referenceMissing,
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )
        }
        return
    }
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text("¿De dónde salió?", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FilterChip(
                selected = sourceId == TREASURY_CASH_GENERAL,
                onClick = { onSource(TREASURY_CASH_GENERAL); onMethod(PurchasePaymentMethod.CASH) },
                label = { Text("Caja general") }
            )
            accounts.forEach { a ->
                FilterChip(
                    selected = sourceId == a.id,
                    onClick = {
                        onSource(a.id)
                        if (method == PurchasePaymentMethod.CASH) onMethod(PurchasePaymentMethod.TRANSFER)
                    },
                    label = { Text(a.label) }
                )
            }
        }
        if (sourceId.isNotEmpty() && sourceId != TREASURY_CASH_GENERAL) {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(method == PurchasePaymentMethod.TRANSFER, { onMethod(PurchasePaymentMethod.TRANSFER) }, label = { Text("Transferencia") })
                FilterChip(method == PurchasePaymentMethod.CHECK, { onMethod(PurchasePaymentMethod.CHECK) }, label = { Text("Cheque") })
            }
            OutlinedTextField(
                value = reference,
                onValueChange = onReference,
                label = { Text(if (method == PurchasePaymentMethod.CHECK) "No. de cheque (opcional)" else "Referencia (opcional)") },
                singleLine = true,
                modifier = Modifier.fillMaxWidth()
            )
        }
    }
}

/** Con cuentas en el catálogo el origen es obligatorio y la referencia opcional; sin ellas, lo de siempre. */
internal fun paymentSourceMissing(accounts: List<BankAccount>, sourceId: String): Boolean =
    accounts.isNotEmpty() && sourceId.isEmpty()

internal fun paymentReferenceMissing(accounts: List<BankAccount>, method: String, reference: String): Boolean =
    accounts.isEmpty() && PurchasePaymentMethod.requiresReference(method) && reference.isBlank()

/** Solo el origen, sin forma de pago: para lo que se registra ya pagado (factura o compra rápida). */
@OptIn(ExperimentalLayoutApi::class)
@Composable
internal fun PaidFromChips(accounts: List<BankAccount>, selected: String, onSelect: (String) -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
        Text("¿De dónde salió?", style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold)
        FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            FilterChip(selected == TREASURY_CASH_GENERAL, { onSelect(TREASURY_CASH_GENERAL) }, label = { Text("Caja general") })
            accounts.forEach { a ->
                FilterChip(selected == a.id, { onSelect(a.id) }, label = { Text(a.label) })
            }
        }
    }
}

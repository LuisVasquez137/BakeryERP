package com.bakery.erp.presentation.pos

import com.bakery.erp.util.toDecimalOrNull
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.bakery.erp.model.CashMovementType
import com.bakery.erp.model.CashSession
import com.bakery.erp.model.User
import com.bakery.erp.model.UserRole
import com.bakery.erp.model.expectedCashNow
import com.bakery.erp.util.fmt
import com.bakery.erp.util.fmtMoney

/**
 * Sacar efectivo de la gaveta a medio turno para la caja general: el dueño pasa y se lleva lo
 * que sobra, sin esperar al cierre. Es el espejo de "Anotar ingreso → De caja general".
 *
 * Se guarda como un `WITHDRAWAL` sin ningún otro origen (ver `movesGeneralCash`), así el cuadre
 * lo resta como cualquier retiro y la tesorería lo reconoce. Si lo anota el dueño con su usuario
 * entra directo a la caja general; si lo anota la cajera, queda "en camino" hasta que el dueño
 * toque Recibí, igual que el retiro al cerrar.
 */
@Composable
fun CashPickupDialog(
    companyId: String,
    session: CashSession,
    currentUser: User,
    onDismiss: () -> Unit,
    onSaved: () -> Unit,
    viewModel: CashSessionViewModel
) {
    val isOwner = currentUser.role == UserRole.OWNER
    var amountText by remember { mutableStateOf("") }
    var takenBy by remember { mutableStateOf(if (isOwner) currentUser.displayName else "") }
    var note by remember { mutableStateOf("") }

    val amount = amountText.toDecimalOrNull() ?: 0.0
    val available = session.expectedCashNow
    val tooMuch = amount > available + 0.004
    val valid = amount > 0.0 && !tooMuch && takenBy.isNotBlank()

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Entregar efectivo al dueño") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(
                    "Sale de ${session.registerName.ifEmpty { "esta caja" }} hacia la caja general. " +
                        "En la gaveta debería haber Q ${available.fmtMoney(2)}.",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                OutlinedTextField(
                    value = amountText,
                    onValueChange = { amountText = it },
                    label = { Text("Cuánto (Q) *") },
                    isError = tooMuch,
                    supportingText = if (tooMuch) {
                        { Text("Es más de lo que debería haber en la gaveta.") }
                    } else null,
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal)
                )
                OutlinedTextField(
                    value = takenBy,
                    onValueChange = { takenBy = it },
                    label = { Text("¿Quién se lo llevó? *") },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true
                )
                OutlinedTextField(
                    value = note,
                    onValueChange = { note = it },
                    label = { Text("Nota (opcional)") },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true
                )
                Text(
                    if (isOwner) "Entra directo a la caja general."
                    else "Queda en camino a la caja general hasta que el dueño confirme que lo recibió.",
                    style = MaterialTheme.typography.labelSmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        },
        confirmButton = {
            TextButton(
                enabled = valid,
                onClick = {
                    viewModel.addMovement(
                        companyId = companyId,
                        sessionId = session.id,
                        type = CashMovementType.WITHDRAWAL,
                        amount = amount,
                        reason = "Entregado a ${takenBy.trim()}" + if (note.isNotBlank()) " · ${note.trim()}" else "",
                        currentUser = currentUser
                    )
                    onSaved()
                }
            ) { Text(if (amount > 0.0) "Entregar Q ${amount.fmt(2)}" else "Entregar") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancelar") } }
    )
}

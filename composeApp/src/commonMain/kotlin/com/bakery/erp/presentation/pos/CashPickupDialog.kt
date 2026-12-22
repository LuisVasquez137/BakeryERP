package com.bakery.erp.presentation.pos

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.AccountCircle
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Icon
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.DialogProperties
import com.bakery.erp.model.CASH_PICKUP_CODE_LENGTH
import com.bakery.erp.model.CashMovementType
import com.bakery.erp.model.CashPickupCode
import com.bakery.erp.model.CashSession
import com.bakery.erp.model.User
import com.bakery.erp.model.UserRole
import com.bakery.erp.model.expectedCashNow
import com.bakery.erp.model.pickupName
import com.bakery.erp.ui.theme.BrandColors
import com.bakery.erp.util.fmt
import com.bakery.erp.util.fmtMoney
import com.bakery.erp.util.toDecimalOrNull

/** Cómo se llama la opción en el menú de la caja y el diálogo. */
const val CASH_PICKUP_LABEL = "Retiro de administración"

/**
 * Sacar efectivo de la gaveta a medio turno para la caja general: un administrador pasa y se
 * lleva lo que sobra, sin esperar al cierre. Es el espejo de "Anotar ingreso → De caja general".
 *
 * Tres pasos: quién se lo lleva → el código que le llegó a SU teléfono → cuánto. Sin el código
 * no se llega al monto (ver [CashPickupViewModel]).
 *
 * Se guarda como un `WITHDRAWAL` sin ningún otro origen (ver `movesGeneralCash`), así el cuadre
 * lo resta como cualquier retiro y la tesorería lo reconoce. Si lo anota el dueño con su usuario
 * entra directo a la caja general; si lo anota la cajera, queda "en camino" hasta que se toque
 * Recibí, igual que el retiro al cerrar: el código dice quién se lo llevó, no cuánto contó.
 */
@Composable
fun CashPickupDialog(
    companyId: String,
    session: CashSession,
    currentUser: User,
    onDismiss: () -> Unit,
    onSaved: () -> Unit,
    viewModel: CashSessionViewModel,
    pickupViewModel: CashPickupViewModel
) {
    // `start` corre después del primer dibujo: hasta entonces el estado es el del retiro anterior.
    var ready by remember { mutableStateOf(false) }
    LaunchedEffect(Unit) { pickupViewModel.start(companyId); ready = true }
    if (!ready) return

    val state by pickupViewModel.uiState.collectAsState()
    val admin = state.admin
    when {
        admin == null -> PickAdminStep(
            state = state,
            onPick = { pickupViewModel.chooseAdmin(companyId, session.id, it, currentUser) },
            onDismiss = onDismiss
        )
        !state.confirmed -> CodeStep(
            admin = admin,
            state = state,
            onVerify = { pickupViewModel.verifyCode(companyId, it) },
            onResend = { pickupViewModel.resendCode(companyId, session.id) },
            onChangeAdmin = pickupViewModel::changeAdmin,
            onDismiss = onDismiss
        )
        else -> AmountStep(
            companyId = companyId,
            session = session,
            admin = admin,
            currentUser = currentUser,
            onDismiss = onDismiss,
            onSaved = onSaved,
            viewModel = viewModel
        )
    }
}

/** Un toque fuera no lo cierra: ya confirmado, habría que pedir otro código. */
private val stayOpen = DialogProperties(dismissOnClickOutside = false)

@Composable
private fun PickAdminStep(state: CashPickupUiState, onPick: (User) -> Unit, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        properties = stayOpen,
        title = { Text(CASH_PICKUP_LABEL) },
        text = {
            Column(
                Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Text("¿Quién se lleva el efectivo? Le llegará un código a su teléfono.",
                    style = MaterialTheme.typography.bodyMedium)
                state.admins.forEach { admin ->
                    Surface(
                        shape = RoundedCornerShape(12.dp),
                        color = BrandColors.PrimaryContainer,
                        modifier = Modifier.fillMaxWidth()
                            .clickable(enabled = !state.isWorking) { onPick(admin) }
                    ) {
                        Row(
                            Modifier.heightIn(min = 56.dp).padding(horizontal = 14.dp, vertical = 8.dp),
                            verticalAlignment = Alignment.CenterVertically,
                            horizontalArrangement = Arrangement.spacedBy(12.dp)
                        ) {
                            Icon(Icons.Default.AccountCircle, null, Modifier.size(32.dp), tint = BrandColors.Primary)
                            Text(admin.pickupName, fontWeight = FontWeight.SemiBold, color = BrandColors.Primary)
                        }
                    }
                }
                if (state.admins.isEmpty() && !state.isWorking && state.error == null) {
                    Text("No hay administradores activos en la empresa.")
                }
                WorkingOrError(state)
            }
        },
        confirmButton = {},
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancelar") } }
    )
}

@Composable
private fun CodeStep(
    admin: User,
    state: CashPickupUiState,
    onVerify: (String) -> Unit,
    onResend: () -> Unit,
    onChangeAdmin: () -> Unit,
    onDismiss: () -> Unit
) {
    var code by remember(state.requestId) { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        properties = stayOpen,
        title = { Text("Código de ${admin.pickupName}") },
        text = {
            Column(
                Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                Text(
                    if (state.devices > 0)
                        "Le enviamos un código de $CASH_PICKUP_CODE_LENGTH números a su teléfono. Tiene que escribirlo aquí."
                    else
                        "La notificación no salió. Que abra la aplicación en su teléfono con su cuenta: el código aparece ahí.",
                    style = MaterialTheme.typography.bodyMedium
                )
                OutlinedTextField(
                    value = code,
                    onValueChange = { code = it.filter(Char::isDigit).take(CASH_PICKUP_CODE_LENGTH) },
                    label = { Text("Código") },
                    enabled = !state.isWorking,
                    singleLine = true,
                    textStyle = MaterialTheme.typography.headlineSmall.copy(
                        textAlign = TextAlign.Center, letterSpacing = 6.sp
                    ),
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                    modifier = Modifier.fillMaxWidth()
                )
                WorkingOrError(state)
                Row(horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                    TextButton(onClick = onResend, enabled = !state.isWorking) { Text("Enviar otro código") }
                    TextButton(onClick = onChangeAdmin, enabled = !state.isWorking) { Text("Otra persona") }
                }
            }
        },
        confirmButton = {
            TextButton(
                enabled = code.length == CASH_PICKUP_CODE_LENGTH && !state.isWorking,
                onClick = { onVerify(code) }
            ) { Text("Confirmar") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancelar") } }
    )
}

@Composable
private fun WorkingOrError(state: CashPickupUiState) {
    if (state.isWorking) LinearProgressIndicator(Modifier.fillMaxWidth())
    state.error?.let {
        Text(it, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.error)
    }
}

@Composable
private fun AmountStep(
    companyId: String,
    session: CashSession,
    admin: User,
    currentUser: User,
    onDismiss: () -> Unit,
    onSaved: () -> Unit,
    viewModel: CashSessionViewModel
) {
    var amountText by remember { mutableStateOf("") }
    var note by remember { mutableStateOf("") }

    val amount = amountText.toDecimalOrNull() ?: 0.0
    val available = session.expectedCashNow
    val tooMuch = amount > available + 0.004
    val valid = amount > 0.0 && !tooMuch

    AlertDialog(
        onDismissRequest = onDismiss,
        properties = stayOpen,
        title = { Text("¿Cuánto se lleva ${admin.pickupName}?") },
        text = {
            Column(
                Modifier.verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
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
                    value = note,
                    onValueChange = { note = it },
                    label = { Text("Nota (opcional)") },
                    modifier = Modifier.fillMaxWidth(),
                    singleLine = true
                )
                Text(
                    if (currentUser.role == UserRole.OWNER) "Entra directo a la caja general."
                    else "Queda en camino a la caja general hasta que administración confirme que lo recibió.",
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
                        reason = "Entregado a ${admin.pickupName}" + if (note.isNotBlank()) " · ${note.trim()}" else "",
                        currentUser = currentUser,
                        receivedByUserId = admin.id
                    )
                    onSaved()
                }
            ) { Text(if (amount > 0.0) "Entregar Q ${amount.fmt(2)}" else "Entregar") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancelar") } }
    )
}

/** En el teléfono del administrador: el código, por si la notificación no sonó. */
@Composable
fun CashPickupCodeDialog(code: CashPickupCode, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Código para retirar efectivo") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(code.place, fontWeight = FontWeight.SemiBold)
                Text(
                    code.code.chunked(3).joinToString(" "),
                    style = MaterialTheme.typography.displaySmall,
                    fontWeight = FontWeight.Bold,
                    color = BrandColors.Primary,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.fillMaxWidth()
                )
                Text("Escríbelo en la caja solo si eres tú quien se lleva el dinero.",
                    style = MaterialTheme.typography.bodySmall)
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Cerrar") } }
    )
}

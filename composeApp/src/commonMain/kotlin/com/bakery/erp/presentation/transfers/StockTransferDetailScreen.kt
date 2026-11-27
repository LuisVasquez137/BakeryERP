package com.bakery.erp.presentation.transfers

import com.bakery.erp.util.toDecimalOrNull
import com.bakery.erp.ui.BrandTopAppBar

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.ArrowForward
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.bakery.erp.model.Permission
import com.bakery.erp.model.StockTransfer
import com.bakery.erp.model.StockTransferItemKind
import com.bakery.erp.model.StockTransferLine
import com.bakery.erp.model.StockTransferStatus
import com.bakery.erp.model.User
import com.bakery.erp.model.canAccessBranch
import com.bakery.erp.model.hasPermission
import com.bakery.erp.model.PackOption
import com.bakery.erp.model.packCountsOf
import com.bakery.erp.model.packOptionsWith
import com.bakery.erp.model.packTotalUnits
import com.bakery.erp.model.quantityLabel
import com.bakery.erp.model.requestedLabel
import com.bakery.erp.ui.PackCountDialog
import com.bakery.erp.ui.PackStepperEditor
import com.bakery.erp.ui.toCountMap
import com.bakery.erp.presentation.auth.AuthViewModel
import com.bakery.erp.ui.AdaptiveBottomBar
import com.bakery.erp.ui.AdaptiveContainer
import com.bakery.erp.ui.LoadingOverlay
import com.bakery.erp.ui.theme.BrandChip
import com.bakery.erp.ui.theme.BrandColors
import com.bakery.erp.ui.theme.ChipTone
import com.bakery.erp.util.fmtDateTime
import com.bakery.erp.util.fmtMoney
import com.bakery.erp.util.fmtTrim

/** Quién puede recibir: el que recibe despachos (o ajusta inventario) en la sucursal destino. */
internal fun User.canReceive(t: StockTransfer): Boolean =
    t.isInTransit && canAccessBranch(t.destinationBranchId) &&
        (hasPermission(Permission.RECEIVE_DISPATCH) || hasPermission(Permission.MANAGE_FINISHED_STOCK))

/** Quién puede cancelar: el que envía traslados desde la sucursal de origen. */
internal fun User.canCancel(t: StockTransfer): Boolean =
    t.isInTransit && canAccessBranch(t.originBranchId) && hasPermission(Permission.SEND_STOCK_TRANSFER)

/** Quién manda un pedido: el que envía traslados desde la sucursal a la que se lo pidieron. */
internal fun User.canSendRequest(t: StockTransfer): Boolean =
    t.isRequested && canAccessBranch(t.originBranchId) && hasPermission(Permission.SEND_STOCK_TRANSFER)

/** Quién pide (y cancela su pedido): el que recibe o maneja inventario en la sucursal que lo necesita. */
internal fun User.canRequestTransfers(): Boolean =
    hasPermission(Permission.RECEIVE_DISPATCH) || hasPermission(Permission.SEND_STOCK_TRANSFER) ||
        hasPermission(Permission.MANAGE_FINISHED_STOCK)

internal fun User.canCancelRequest(t: StockTransfer): Boolean =
    t.isRequested && canAccessBranch(t.destinationBranchId) && canRequestTransfers()

internal fun statusTone(status: String) = when (status) {
    StockTransferStatus.REQUESTED -> ChipTone.INFO
    StockTransferStatus.IN_TRANSIT -> ChipTone.ATTENTION
    StockTransferStatus.RECEIVED -> ChipTone.SUCCESS
    else -> ChipTone.NEUTRAL
}

/**
 * Detalle de un traslado. Si va en camino a una sucursal del usuario, aquí se cuenta lo que llegó
 * (cada línea arranca con lo enviado: solo se corrige lo que no cuadra) y se confirma.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun StockTransferDetailScreen(
    transferId: String,
    onNavigateBack: () -> Unit,
    authViewModel: AuthViewModel,
    viewModel: StockTransferViewModel
) {
    val state by viewModel.uiState.collectAsState()
    val authState by authViewModel.uiState.collectAsState()
    val user = authState.user
    val companyId = user?.orgId.orEmpty()
    val snackbar = remember { SnackbarHostState() }
    val canSeeValue = user?.hasPermission(Permission.VIEW_DISPATCH_VALUE) == true

    LaunchedEffect(companyId, transferId) { if (companyId.isNotEmpty()) viewModel.loadDetail(companyId, transferId) }
    LaunchedEffect(state.notice) { state.notice?.let { viewModel.clearNotice(); snackbar.showSnackbar(it) } }
    LaunchedEffect(state.error) { state.error?.let { viewModel.clearError(); snackbar.showSnackbar(it) } }

    val t = state.selected?.takeIf { it.id == transferId }
    val receiving = t != null && user?.canReceive(t) == true
    val sending = t != null && user?.canSendRequest(t) == true
    // Quien manda un pedido ve cuánto tiene antes de escribir cuánto va.
    LaunchedEffect(companyId, sending, t?.originBranchId) {
        if (sending && t != null) viewModel.prepareForm(companyId, t.originBranchId)
    }
    // Quien recibe cuenta en las mismas bolsas / cajitas (`model/PackCount.kt`).
    LaunchedEffect(companyId, receiving) { if (receiving) viewModel.ensurePackOptions(companyId) }
    /** Presentaciones con que se escribe cada línea: catálogo + las que ya trae la línea. */
    fun packOptionsOf(line: StockTransferLine): List<PackOption> =
        if (line.kind != StockTransferItemKind.PRODUCT) emptyList()
        else packOptionsWith(state.packOptions[line.itemId].orEmpty(), line.requestedPacks + line.packs)
    // Lo que se manda, por línea. Arranca en lo pedido.
    var toSend by remember(t?.id, t?.status) {
        // "La planta decide" arranca vacío: quien manda escribe cuánto va.
        mutableStateOf<List<String>>(t?.lines?.map { if (it.senderDecides) "" else it.requestedQuantity.fmtTrim(3) } ?: emptyList())
    }
    // Lo que se manda en bolsas / cajitas, por línea (arranca en lo pedido) y sueltas aparte.
    var sendPacks by remember(t?.id, t?.status) {
        mutableStateOf<List<Map<String, Int>>>(t?.lines?.map { it.requestedPacks.toCountMap() } ?: emptyList())
    }
    var sendLoose by remember(t?.id, t?.status) {
        mutableStateOf<List<Int>>(t?.lines?.map { l ->
            if (l.requestedPacks.isEmpty()) 0 else (l.requestedQuantity - packTotalUnits(l.requestedPacks)).coerceAtLeast(0.0).toInt()
        } ?: emptyList())
    }
    var countingInPacks by remember { mutableStateOf<Int?>(null) }
    val toSendValues = toSend.map { it.toDecimalOrNull() }
    var confirmSend by remember { mutableStateOf(false) }
    // Lo contado, por línea. Arranca en lo enviado.
    var counted by remember(t?.id, t?.status) {
        mutableStateOf<List<String>>(t?.lines?.map { it.quantity.fmtTrim(3) } ?: emptyList())
    }
    var receiveNote by remember(t?.id) { mutableStateOf("") }
    var askCancel by remember { mutableStateOf(false) }
    var confirmReceive by remember { mutableStateOf(false) }
    val countedValues = counted.map { it.toDecimalOrNull() }

    Box(Modifier.fillMaxSize()) {
        Scaffold(
            topBar = {
                BrandTopAppBar(
                    title = { Text(if (t != null) "Traslado ${t.folio}" else "Traslado", fontWeight = FontWeight.SemiBold) },
                    navigationIcon = {
                        IconButton(onClick = onNavigateBack) {
                            Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Volver")
                        }
                    },
                    colors = TopAppBarDefaults.topAppBarColors(
                        containerColor = BrandColors.Primary,
                        titleContentColor = BrandColors.Ivory,
                        navigationIconContentColor = BrandColors.Ivory
                    )
                )
            },
            bottomBar = {
                if (t != null && user != null && (sending || user.canCancelRequest(t))) {
                    Surface(color = BrandColors.Ivory, shadowElevation = 8.dp) {
                        AdaptiveBottomBar {
                            Row(
                                Modifier.fillMaxWidth().navigationBarsPadding().padding(12.dp),
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                OutlinedButton(
                                    onClick = { askCancel = true },
                                    modifier = Modifier.weight(1f)
                                ) { Text(if (sending) "No se puede" else "Cancelar pedido", color = BrandColors.Danger) }
                                if (sending) Button(
                                    onClick = { confirmSend = true },
                                    enabled = toSendValues.all { it != null && it >= 0.0 } &&
                                        toSendValues.any { (it ?: 0.0) > 0.0 } && !state.isBusy,
                                    modifier = Modifier.weight(1f),
                                    colors = ButtonDefaults.buttonColors(containerColor = BrandColors.Primary)
                                ) { Text("Enviar a ${t.destinationBranchName}", fontWeight = FontWeight.SemiBold) }
                            }
                        }
                    }
                } else if (t != null && user != null && (receiving || user.canCancel(t))) {
                    Surface(color = BrandColors.Ivory, shadowElevation = 8.dp) {
                        AdaptiveBottomBar {
                            Row(
                                Modifier.fillMaxWidth().navigationBarsPadding().padding(12.dp),
                                horizontalArrangement = Arrangement.spacedBy(10.dp)
                            ) {
                                if (user.canCancel(t)) OutlinedButton(
                                    onClick = { askCancel = true },
                                    modifier = Modifier.weight(1f)
                                ) { Text("Cancelar envío", color = BrandColors.Danger) }
                                if (receiving) Button(
                                    onClick = { confirmReceive = true },
                                    enabled = countedValues.all { it != null && it >= 0.0 } && !state.isBusy,
                                    modifier = Modifier.weight(1f),
                                    colors = ButtonDefaults.buttonColors(containerColor = BrandColors.Primary)
                                ) { Text("Confirmar recepción", fontWeight = FontWeight.SemiBold) }
                            }
                        }
                    }
                }
            },
            snackbarHost = { SnackbarHost(snackbar) },
            containerColor = BrandColors.Ivory
        ) { padding ->
            AdaptiveContainer(modifier = Modifier.padding(padding)) {
                if (t == null) {
                    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        if (state.isDetailLoading) CircularProgressIndicator()
                        else Text("No se encontró el traslado", color = BrandColors.MutedSlate)
                    }
                    return@AdaptiveContainer
                }
                LazyColumn(
                    modifier = Modifier.fillMaxSize().padding(horizontal = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    item { HeaderCard(t, canSeeValue) }
                    if (sending) item {
                        Text(
                            "Escribe lo que de verdad mandas. Al enviarlo sale de tu inventario; si mandas menos, ${t.destinationBranchName} lo ve.",
                            style = MaterialTheme.typography.bodySmall, color = BrandColors.MutedSlate,
                            modifier = Modifier.padding(horizontal = 4.dp)
                        )
                    }
                    if (receiving) item {
                        Text(
                            "Cuenta lo que llegó. Cada línea trae lo que mandaron: cambia solo lo que no cuadre.",
                            style = MaterialTheme.typography.bodySmall, color = BrandColors.MutedSlate,
                            modifier = Modifier.padding(horizontal = 4.dp)
                        )
                    }
                    itemsIndexed(t.lines, key = { i, l -> "$i${l.itemId}" }) { i, line ->
                        LineRow(
                            line = line,
                            isRequested = t.isRequested,
                            canSeeValue = canSeeValue,
                            available = if (!sending) null
                                else if (line.kind == StockTransferItemKind.INGREDIENT) state.originIngredientStock[line.itemId] ?: 0.0
                                else state.originProductStock[line.itemId]?.currentStock ?: 0.0,
                            countedText = when {
                                sending -> toSend.getOrElse(i) { "" }
                                receiving -> counted.getOrElse(i) { "" }
                                else -> null
                            },
                            fieldLabel = if (sending) "Mando (${line.unit})" else "Llegó (${line.unit})",
                            packOptions = packOptionsOf(line),
                            sendPackCounts = if (sending) sendPacks.getOrNull(i) else null,
                            sendLoose = sendLoose.getOrElse(i) { 0 },
                            onSendPacks = { c, loose ->
                                sendPacks = sendPacks.toMutableList().also { it[i] = c }
                                sendLoose = sendLoose.toMutableList().also { it[i] = loose }
                                val total = packTotalUnits(packCountsOf(packOptionsOf(line), c), loose.toDouble())
                                toSend = toSend.toMutableList().also { it[i] = total.fmtTrim(3) }
                            },
                            onCountInPacks = if (receiving && packOptionsOf(line).isNotEmpty()) ({ countingInPacks = i }) else null,
                            onCount = { v ->
                                val clean = v.filter { c -> c.isDigit() || c == '.' || c == ',' }.take(9)
                                if (sending) toSend = toSend.toMutableList().also { it[i] = clean }
                                else counted = counted.toMutableList().also { it[i] = clean }
                            }
                        )
                    }
                    if (receiving) item {
                        OutlinedTextField(
                            value = receiveNote,
                            onValueChange = { receiveNote = it.take(300) },
                            label = { Text("Nota de recepción (opcional)") },
                            placeholder = { Text("Ej.: venían 2 aplastados") },
                            modifier = Modifier.fillMaxWidth()
                        )
                    }
                    item { Spacer(Modifier.padding(12.dp)) }
                }
            }
        }
        LoadingOverlay(visible = state.isBusy)
    }
    TransferStockDialogs(state, viewModel)

    countingInPacks?.let { i ->
        val line = t?.lines?.getOrNull(i)
        if (line == null) countingInPacks = null
        else PackCountDialog(
            title = "Contar ${line.itemName}",
            options = packOptionsOf(line),
            initialCounts = line.packs.toCountMap(),
            initialLoose = if (line.packs.isEmpty()) 0
                else (line.quantity - packTotalUnits(line.packs)).coerceAtLeast(0.0).toInt(),
            onDismiss = { countingInPacks = null },
            onConfirm = { units, _, _ ->
                counted = counted.toMutableList().also { it[i] = units.fmtTrim(3) }
                countingInPacks = null
            }
        )
    }

    if (confirmReceive && t != null) {
        val values = countedValues.map { it ?: 0.0 }
        val short = t.lines.indices.filter { values[it] < t.lines[it].quantity - 0.0001 }
        AlertDialog(
            onDismissRequest = { confirmReceive = false },
            title = { Text("¿Confirmar recepción?") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("Entra al inventario de ${t.destinationBranchName} lo que contaste.")
                    if (short.isNotEmpty()) {
                        Text("Llegó menos de lo enviado:", fontWeight = FontWeight.SemiBold, color = BrandColors.Danger)
                        short.forEach { i ->
                            val l = t.lines[i]
                            Text("• ${l.itemName}: faltan ${(l.quantity - values[i]).fmtTrim()} ${l.unit}", style = MaterialTheme.typography.bodySmall)
                        }
                        Text("Queda anotado y se avisa a ${t.originBranchName}.", style = MaterialTheme.typography.bodySmall, color = BrandColors.MutedSlate)
                    }
                }
            },
            confirmButton = {
                Button(onClick = {
                    confirmReceive = false
                    user?.let { viewModel.receive(companyId, t, values, receiveNote, it) }
                }) { Text("Confirmar") }
            },
            dismissButton = { TextButton(onClick = { confirmReceive = false }) { Text("Revisar") } }
        )
    }

    if (confirmSend && t != null) {
        val values = toSendValues.map { it ?: 0.0 }
        val short = t.lines.indices.filter { values[it] < t.lines[it].requestedQuantity - 0.0001 }
        AlertDialog(
            onDismissRequest = { confirmSend = false },
            title = { Text("¿Enviar a ${t.destinationBranchName}?") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                    Text("Sale de tu inventario y va ${t.deliveryLabel().lowercase().ifEmpty { "en camino" }}.")
                    if (short.isNotEmpty()) {
                        Text("Va menos de lo pedido:", fontWeight = FontWeight.SemiBold, color = BrandColors.AccentDeep)
                        short.forEach { i ->
                            val l = t.lines[i]
                            Text("• ${l.itemName}: ${values[i].fmtTrim()} de ${l.requestedLabel()}", style = MaterialTheme.typography.bodySmall)
                        }
                    }
                }
            },
            confirmButton = {
                Button(onClick = {
                    confirmSend = false
                    val packs = t.lines.indices.map { i ->
                        packCountsOf(packOptionsOf(t.lines[i]), sendPacks.getOrElse(i) { emptyMap() })
                    }
                    user?.let { viewModel.sendRequest(companyId, t, values, it, packs) }
                }) { Text("Enviar") }
            },
            dismissButton = { TextButton(onClick = { confirmSend = false }) { Text("Revisar") } }
        )
    }

    if (askCancel && t != null && t.isRequested) {
        var reason by remember { mutableStateOf("") }
        val rejecting = user?.canSendRequest(t) == true
        AlertDialog(
            onDismissRequest = { askCancel = false },
            title = { Text(if (rejecting) "¿No puedes mandar este pedido?" else "¿Cancelar tu pedido?") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        if (rejecting) "Se le avisa a ${t.destinationBranchName} para que no lo espere."
                        else "Se le avisa a ${t.originBranchName} para que no lo prepare."
                    )
                    OutlinedTextField(
                        value = reason,
                        onValueChange = { reason = it.take(200) },
                        label = { Text(if (rejecting) "Por qué" else "Por qué (opcional)") },
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = { askCancel = false; user?.let { viewModel.cancel(companyId, t, reason, it) } },
                    enabled = !rejecting || reason.isNotBlank(),
                    colors = ButtonDefaults.buttonColors(containerColor = BrandColors.Danger)
                ) { Text(if (rejecting) "No se puede" else "Cancelar pedido") }
            },
            dismissButton = { TextButton(onClick = { askCancel = false }) { Text("Volver") } }
        )
    } else if (askCancel && t != null) {
        var reason by remember { mutableStateOf("") }
        AlertDialog(
            onDismissRequest = { askCancel = false },
            title = { Text("¿Cancelar el traslado ${t.folio}?") },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text("Todo vuelve al inventario de ${t.originBranchName} y se avisa a ${t.destinationBranchName}.")
                    OutlinedTextField(
                        value = reason,
                        onValueChange = { reason = it.take(200) },
                        label = { Text("Por qué") },
                        modifier = Modifier.fillMaxWidth()
                    )
                }
            },
            confirmButton = {
                Button(
                    onClick = { askCancel = false; user?.let { viewModel.cancel(companyId, t, reason, it) } },
                    enabled = reason.isNotBlank(),
                    colors = ButtonDefaults.buttonColors(containerColor = BrandColors.Danger)
                ) { Text("Cancelar envío") }
            },
            dismissButton = { TextButton(onClick = { askCancel = false }) { Text("Volver") } }
        )
    }
}

@Composable
private fun HeaderCard(t: StockTransfer, canSeeValue: Boolean) {
    Card(
        colors = CardDefaults.cardColors(containerColor = BrandColors.Sand),
        shape = RoundedCornerShape(12.dp),
        modifier = Modifier.fillMaxWidth().padding(top = 10.dp)
    ) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(t.originBranchName, fontWeight = FontWeight.SemiBold, color = BrandColors.TextSlate)
                Icon(Icons.AutoMirrored.Filled.ArrowForward, null, tint = BrandColors.Primary, modifier = Modifier.padding(horizontal = 6.dp))
                Text(t.destinationBranchName, fontWeight = FontWeight.SemiBold, color = BrandColors.TextSlate, modifier = Modifier.weight(1f))
                BrandChip(StockTransferStatus.label(t.status), statusTone(t.status))
            }
            if (t.ridesDelivery) Detail(t.deliveryLabel() + " del camión")
            if (t.wasRequested) Detail("Pidió ${t.requestedByName} · ${t.requestedAt.fmtDateTime()}")
            if (t.sentAt > 0L) Detail("Envió ${t.sentByName} · ${t.sentAt.fmtDateTime()}")
            if (t.note.isNotBlank()) Detail("Nota: ${t.note}")
            if (t.isReceived) {
                Detail("Recibió ${t.receivedByName} · ${t.receivedAt.fmtDateTime()}")
                if (t.receiveNote.isNotBlank()) Detail("Nota: ${t.receiveNote}")
            }
            if (t.status == StockTransferStatus.CANCELLED) {
                Detail((if (t.sentAt > 0L) "Canceló " else "No se mandó · ") + "${t.cancelledByName} · ${t.cancelledAt.fmtDateTime()}")
                if (t.cancelReason.isNotBlank()) Detail("Motivo: ${t.cancelReason}")
            }
            if (canSeeValue && t.sentValue > 0) {
                Detail("Valor a costo: Q ${t.sentValue.fmtMoney(2)}" +
                    if (t.shortageValue > 0) " · faltante Q ${t.shortageValue.fmtMoney(2)}" else "")
            }
        }
    }
}

@Composable
private fun Detail(text: String) {
    Text(text, style = MaterialTheme.typography.bodySmall, color = BrandColors.MutedSlate)
}

@Composable
private fun LineRow(
    line: StockTransferLine,
    isRequested: Boolean,
    canSeeValue: Boolean,
    available: Double?,
    countedText: String?,
    fieldLabel: String,
    /** Bolsas / cajitas del pan (vacío = se escribe en unidades). */
    packOptions: List<PackOption> = emptyList(),
    /** Mandando por bolsa: lo que va de cada una (null = no se está mandando). */
    sendPackCounts: Map<String, Int>? = null,
    sendLoose: Int = 0,
    onSendPacks: (Map<String, Int>, Int) -> Unit = { _, _ -> },
    /** Recibiendo algo que viene embolsado: abre "Contar en bolsa". */
    onCountInPacks: (() -> Unit)? = null,
    onCount: (String) -> Unit
) {
    val sendingInPacks = sendPackCounts != null && packOptions.isNotEmpty()
    Card(
        colors = CardDefaults.cardColors(containerColor = Color.White),
        shape = RoundedCornerShape(10.dp),
        elevation = CardDefaults.cardElevation(1.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        Row(Modifier.padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(line.itemName, fontWeight = FontWeight.SemiBold, color = BrandColors.TextSlate)
                if (line.senderDecides) Text(
                    "Pidieron: lo que decidas mandar",
                    style = MaterialTheme.typography.labelSmall,
                    color = BrandColors.AccentDeep,
                    fontWeight = FontWeight.SemiBold
                ) else if (line.requestedQuantity > 0.0) Text(
                    "Pidieron: " + if (line.requestedPacks.isNotEmpty()) line.requestedLabel()
                    else "${line.requestedQuantity.fmtTrim()} ${line.unit}" +
                        if (isRequested && line.displayQuantity.isNotBlank()) " (${line.displayQuantity})" else "",
                    style = MaterialTheme.typography.bodySmall, color = BrandColors.MutedSlate
                )
                available?.let {
                    Text("Tienes ${it.fmtTrim()} ${line.unit}", style = MaterialTheme.typography.bodySmall, color = BrandColors.MutedSlate)
                }
                if (!isRequested) {
                    val sent = line.quantityLabel()
                    val base = "${line.quantity.fmtTrim()} ${line.unit}"
                    Text(
                        "Enviado: $sent" + if (line.displayQuantity.isNotBlank() && sent != base) " ($base)" else "",
                        style = MaterialTheme.typography.bodySmall, color = BrandColors.MutedSlate
                    )
                    if (line.requestedQuantity > line.quantity + 0.0001) {
                        BrandChip("Mandaron ${(line.requestedQuantity - line.quantity).fmtTrim()} menos", ChipTone.ATTENTION)
                    }
                }
                if (line.kind == StockTransferItemKind.INGREDIENT) Text("Insumo", style = MaterialTheme.typography.labelSmall, color = BrandColors.MutedSlate)
                line.receivedQuantity?.let { r ->
                    Text("Recibido: ${r.fmtTrim()} ${line.unit}", style = MaterialTheme.typography.bodySmall, color = BrandColors.TextSlate)
                    if (line.shortage > 0.0001) BrandChip("Faltó ${line.shortage.fmtTrim()} ${line.unit}", ChipTone.DANGER)
                    if (line.surplus > 0.0001) BrandChip("Llegó ${line.surplus.fmtTrim()} de más", ChipTone.INFO)
                }
                if (canSeeValue && line.unitCost > 0) {
                    Text("Q ${line.unitCost.fmtMoney(2)} c/u a costo", style = MaterialTheme.typography.labelSmall, color = BrandColors.MutedSlate)
                }
                if (line.lots.any { it.expiryDate > 0 }) {
                    Text(
                        "Lotes: " + line.lots.filter { it.expiryDate > 0 }.joinToString { "${it.quantity.fmtTrim()} vence ${it.expiryDate.fmtDateTime().substringBefore(' ')}" },
                        style = MaterialTheme.typography.labelSmall, color = BrandColors.MutedSlate
                    )
                }
            }
            if (countedText != null && !sendingInPacks) {
                Spacer(Modifier.width(8.dp))
                Column(horizontalAlignment = Alignment.End) {
                OutlinedTextField(
                    value = countedText,
                    onValueChange = onCount,
                    label = { Text(fieldLabel) },
                    singleLine = true,
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                    modifier = Modifier.widthIn(max = 130.dp)
                )
                if (onCountInPacks != null) TextButton(onClick = onCountInPacks) { Text("Contar en bolsa") }
                }
            }
        }
        if (sendingInPacks) {
            PackStepperEditor(
                options = packOptions,
                counts = sendPackCounts.orEmpty(),
                loose = sendLoose,
                onChange = { c, l -> onSendPacks(c, l ?: 0) },
                modifier = Modifier.padding(start = 12.dp, end = 12.dp, bottom = 12.dp),
                unitsName = line.itemName.lowercase()
            )
        }
    }
}

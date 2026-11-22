package com.bakery.erp.presentation.treasury

import com.bakery.erp.util.toDecimalOrNull
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.AccountBalance
import androidx.compose.material.icons.filled.CreditCard
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.bakery.erp.model.BankAccount
import com.bakery.erp.model.BankAccountType
import com.bakery.erp.model.PosTerminal
import com.bakery.erp.model.PosTerminalRate
import com.bakery.erp.model.POS_COMMISSION_VAT_PERCENT
import com.bakery.erp.model.posSettlement
import com.bakery.erp.model.User
import com.bakery.erp.ui.AdaptiveContainer
import com.bakery.erp.ui.BrandTopAppBar
import com.bakery.erp.ui.LoadingOverlay
import com.bakery.erp.ui.theme.BrandChip
import com.bakery.erp.ui.theme.BrandColors
import com.bakery.erp.ui.theme.ChipTone
import com.bakery.erp.util.fmtMoney
import com.bakery.erp.util.fmtTrim
import kotlinx.datetime.TimeZone
import kotlinx.datetime.toLocalDateTime
import kotlin.time.Clock
import kotlin.time.Instant

private sealed interface BankDialog {
    data class Account(val existing: BankAccount?) : BankDialog
    data class Terminal(val existing: PosTerminal?) : BankDialog
}

/**
 * "Cuentas bancarias": banco y número de cada cuenta, y las terminales POS de cada sucursal con su
 * comisión. Cuáles sucursales tienen POS es solo esta lista: cada empresa pone las suyas.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BankAccountsScreen(
    user: User?,
    onNavigateBack: () -> Unit,
    viewModel: BankAccountsViewModel
) {
    val state by viewModel.uiState.collectAsState()
    val snackbar = remember { SnackbarHostState() }
    var dialog by remember { mutableStateOf<BankDialog?>(null) }

    LaunchedEffect(user?.orgId) { user?.orgId?.let { viewModel.start(it) } }
    LaunchedEffect(state.message, state.error) {
        val text = state.error ?: state.message ?: return@LaunchedEffect
        if (state.error == null) dialog = null
        snackbar.showSnackbar(text)
        viewModel.clearMessages()
    }

    Scaffold(
        topBar = {
            BrandTopAppBar(
                title = { Text("Cuentas bancarias") },
                navigationIcon = {
                    IconButton(onClick = onNavigateBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Atrás") }
                }
            )
        },
        snackbarHost = { SnackbarHost(snackbar) },
        containerColor = BrandColors.Ivory
    ) { padding ->
        AdaptiveContainer(Modifier.padding(padding)) {
            if (state.isLoading) {
                CircularProgressIndicator(Modifier.align(Alignment.Center))
                return@AdaptiveContainer
            }
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                item { Header("Cuentas", "Las cajeras ven el banco y el número para depositar; el saldo solo se ve en Tesorería.") }
                if (state.accounts.isEmpty()) item { Text("Todavía no hay cuentas.", color = BrandColors.MutedSlate) }
                items(state.accounts, key = { it.id }) { a ->
                    BankAccountCard(a, onClick = { dialog = BankDialog.Account(a) })
                }
                item {
                    OutlinedButton(onClick = { dialog = BankDialog.Account(null) }, modifier = Modifier.fillMaxWidth()) {
                        Text("Agregar cuenta")
                    }
                }
                item { Spacer(Modifier.height(8.dp)) }
                item {
                    Header("Terminales POS", "Cada máquina con su sucursal, la cuenta donde deposita y su comisión. " +
                        "Una sucursal sin terminal no cobra con tarjeta.")
                }
                if (state.terminals.isEmpty()) item { Text("Todavía no hay terminales.", color = BrandColors.MutedSlate) }
                items(state.terminals, key = { it.id }) { t ->
                    TerminalCard(t, state, onClick = { dialog = BankDialog.Terminal(t) })
                }
                item {
                    OutlinedButton(
                        onClick = { dialog = BankDialog.Terminal(null) },
                        enabled = state.accounts.isNotEmpty(),
                        modifier = Modifier.fillMaxWidth()
                    ) { Text(if (state.accounts.isEmpty()) "Agrega primero la cuenta donde deposita" else "Agregar terminal POS") }
                }
                item { Spacer(Modifier.height(24.dp)) }
            }
        }
        LoadingOverlay(visible = state.isSaving, message = "Guardando…")
    }

    when (val d = dialog) {
        null -> Unit
        is BankDialog.Account -> BankAccountDialog(d.existing, onDismiss = { dialog = null }, onSave = viewModel::saveAccount)
        is BankDialog.Terminal -> TerminalDialog(d.existing, state, onDismiss = { dialog = null }, onSave = viewModel::saveTerminal)
    }
}

@Composable
private fun Header(title: String, hint: String) {
    Column {
        Text(title, style = MaterialTheme.typography.titleMedium, color = BrandColors.Primary, fontWeight = FontWeight.Bold)
        Text(hint, color = BrandColors.MutedSlate, style = MaterialTheme.typography.bodySmall)
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun BankAccountCard(a: BankAccount, onClick: () -> Unit) {
    Card(
        modifier = Modifier.fillMaxWidth().clickable(onClick = onClick),
        colors = CardDefaults.cardColors(containerColor = Color.White)
    ) {
        Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Default.AccountBalance, null, tint = BrandColors.Primary, modifier = Modifier.size(28.dp))
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                Text(a.label, fontWeight = FontWeight.SemiBold, color = BrandColors.TextSlate)
                Text(
                    listOf(BankAccountType.label(a.accountType), a.holderName).filter { it.isNotBlank() }.joinToString(" · "),
                    color = BrandColors.MutedSlate, style = MaterialTheme.typography.bodySmall
                )
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                    if (!a.active) BrandChip("Archivada", ChipTone.NEUTRAL)
                    if (a.receivesDeposits) BrandChip("Depósitos de caja", ChipTone.INFO)
                    if (a.receivesTransfers) BrandChip("Transferencias", ChipTone.INFO)
                    if (a.paysSuppliers) BrandChip("Pago a proveedores", ChipTone.INFO)
                }
            }
        }
    }
}

@Composable
private fun TerminalCard(t: PosTerminal, state: BankAccountsUiState, onClick: () -> Unit) {
    val now = Clock.System.now().toEpochMilliseconds()
    val rate = t.rateAt(now)
    val registers = if (t.registerIds.isEmpty()) "Todas las cajas"
    else state.registers.filter { it.id in t.registerIds }.joinToString(", ") { it.name }
    val bank = state.accounts.firstOrNull { it.id == t.bankAccountId }?.label ?: "Sin cuenta"
    Card(
        modifier = Modifier.fillMaxWidth().clickable(onClick = onClick),
        colors = CardDefaults.cardColors(containerColor = Color.White)
    ) {
        Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Default.CreditCard, null, tint = BrandColors.Primary, modifier = Modifier.size(28.dp))
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(t.name, fontWeight = FontWeight.SemiBold, color = BrandColors.TextSlate)
                Text("${t.branchName} · $registers", color = BrandColors.MutedSlate, style = MaterialTheme.typography.bodySmall)
                Text("Deposita en $bank", color = BrandColors.MutedSlate, style = MaterialTheme.typography.bodySmall)
                if (!t.active) BrandChip("Ya no se usa", ChipTone.NEUTRAL)
            }
            Column(horizontalAlignment = Alignment.End) {
                Text("${rate.percent.fmtTrim(3)} % + IVA", fontWeight = FontWeight.Bold, color = BrandColors.TextSlate)
                if (rate.monthlyRent > 0) Text("+ Q${rate.monthlyRent.fmtMoney()}/mes", color = BrandColors.MutedSlate,
                    style = MaterialTheme.typography.bodySmall)
            }
        }
    }
}

// ── Diálogos ────────────────────────────────────────────────────────────────

private fun parseNumber(text: String): Double? = text.toDecimalOrNull()

@Composable
private fun NumberField(value: String, onChange: (String) -> Unit, label: String) {
    OutlinedTextField(
        value = value,
        onValueChange = { v -> onChange(v.filter { it.isDigit() || it == '.' || it == ',' }) },
        label = { Text(label) },
        singleLine = true,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
        modifier = Modifier.fillMaxWidth()
    )
}

@Composable
private fun SwitchRow(text: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Text(text, Modifier.weight(1f))
        Switch(checked = checked, onCheckedChange = onChange)
    }
}

@Composable
private fun BankAccountDialog(existing: BankAccount?, onDismiss: () -> Unit, onSave: (BankAccount) -> Unit) {
    var bankName by rememberSaveable { mutableStateOf(existing?.bankName ?: "") }
    var number by rememberSaveable { mutableStateOf(existing?.accountNumber ?: "") }
    var holder by rememberSaveable { mutableStateOf(existing?.holderName ?: "") }
    var type by rememberSaveable { mutableStateOf(existing?.accountType ?: BankAccountType.MONETARY) }
    var deposits by rememberSaveable { mutableStateOf(existing?.receivesDeposits ?: true) }
    var transfers by rememberSaveable { mutableStateOf(existing?.receivesTransfers ?: false) }
    var suppliers by rememberSaveable { mutableStateOf(existing?.paysSuppliers ?: true) }
    var active by rememberSaveable { mutableStateOf(existing?.active ?: true) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (existing == null) "Nueva cuenta" else "Editar cuenta") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(bankName, { bankName = it }, label = { Text("Banco (BAC, BI, Banrural…)") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(number, { number = it }, label = { Text("Número de cuenta") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                OutlinedTextField(holder, { holder = it }, label = { Text("A nombre de") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(type == BankAccountType.MONETARY, { type = BankAccountType.MONETARY }, label = { Text("Monetaria") })
                    FilterChip(type == BankAccountType.SAVINGS, { type = BankAccountType.SAVINGS }, label = { Text("Ahorro") })
                }
                Text("Para qué se usa", style = MaterialTheme.typography.labelMedium, color = BrandColors.MutedSlate)
                SwitchRow("Depósitos de las cajas", deposits) { deposits = it }
                SwitchRow("Transferencias de clientes", transfers) { transfers = it }
                SwitchRow("Pagos a proveedores", suppliers) { suppliers = it }
                if (existing != null) SwitchRow("Activa", active) { active = it }
            }
        },
        confirmButton = {
            Button(
                enabled = bankName.isNotBlank(),
                onClick = {
                    onSave((existing ?: BankAccount()).copy(
                        bankName = bankName.trim(), accountNumber = number.trim(), holderName = holder.trim(),
                        accountType = type, receivesDeposits = deposits, receivesTransfers = transfers,
                        paysSuppliers = suppliers, active = active
                    ))
                }
            ) { Text("Guardar") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancelar") } }
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun TerminalDialog(
    existing: PosTerminal?,
    state: BankAccountsUiState,
    onDismiss: () -> Unit,
    onSave: (PosTerminal) -> Unit
) {
    val now = Clock.System.now().toEpochMilliseconds()
    val current = existing?.rateAt(now)
    var name by rememberSaveable { mutableStateOf(existing?.name ?: "") }
    var branchId by rememberSaveable { mutableStateOf(existing?.branchId ?: "") }
    var registerIds by remember { mutableStateOf(existing?.registerIds?.toSet() ?: emptySet()) }
    var bankId by rememberSaveable { mutableStateOf(existing?.bankAccountId ?: state.accounts.firstOrNull { it.active }?.id ?: "") }
    var percentText by rememberSaveable { mutableStateOf(current?.percent?.fmtTrim(3) ?: "") }
    var rentText by rememberSaveable { mutableStateOf(current?.monthlyRent?.takeIf { it > 0 }?.fmtTrim(2) ?: "") }
    var vatText by rememberSaveable { mutableStateOf((current?.vatPercent ?: POS_COMMISSION_VAT_PERCENT).fmtTrim(2)) }
    var retentionText by rememberSaveable { mutableStateOf(current?.retentionPercent?.takeIf { it > 0 }?.fmtTrim(3) ?: "") }
    // Para comparar con la boleta del banco: se escribe el total de ventas y se ve el neto.
    var sampleText by rememberSaveable { mutableStateOf("") }
    // Cambiar la tarifa de una terminal que ya cobró: desde hoy (lo de antes queda igual) o
    // corregir la vigente (se escribió mal).
    var fromToday by rememberSaveable { mutableStateOf(true) }
    var active by rememberSaveable { mutableStateOf(existing?.active ?: true) }
    val percent = parseNumber(percentText)
    val rent = if (rentText.isBlank()) 0.0 else parseNumber(rentText)
    val vat = if (vatText.isBlank()) 0.0 else parseNumber(vatText)
    val retention = if (retentionText.isBlank()) 0.0 else parseNumber(retentionText)
    val rateChanged = current != null && (percent != current.percent || rent != current.monthlyRent ||
        vat != current.vatPercent || retention != current.retentionPercent)
    val branchRegisters = state.registers.filter { it.branchId == branchId }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (existing == null) "Nueva terminal POS" else "Editar terminal") },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedTextField(name, { name = it }, label = { Text("Nombre (POS BAC Pacajá)") }, singleLine = true, modifier = Modifier.fillMaxWidth())
                Text("Sucursal", style = MaterialTheme.typography.labelMedium, color = BrandColors.MutedSlate)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    state.branches.forEach { b ->
                        FilterChip(b.id == branchId, { branchId = b.id; registerIds = emptySet() }, label = { Text(b.name) })
                    }
                }
                if (branchRegisters.size > 1) {
                    Text("Cajas donde se usa (ninguna marcada = todas)", style = MaterialTheme.typography.labelMedium, color = BrandColors.MutedSlate)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        branchRegisters.forEach { r ->
                            FilterChip(r.id in registerIds, {
                                registerIds = if (r.id in registerIds) registerIds - r.id else registerIds + r.id
                            }, label = { Text(r.name) })
                        }
                    }
                }
                Text("Deposita en", style = MaterialTheme.typography.labelMedium, color = BrandColors.MutedSlate)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    state.accounts.filter { it.active || it.id == bankId }.forEach { a ->
                        FilterChip(a.id == bankId, { bankId = a.id }, label = { Text(a.label) })
                    }
                }
                NumberField(percentText, { percentText = it }, "Comisión (%)")
                NumberField(vatText, { vatText = it }, "IVA sobre la comisión (%) — en la boleta: Crédito fiscal")
                NumberField(retentionText, { retentionText = it }, "Retención a cuenta de impuestos (%) — vacío si no retienen")
                NumberField(rentText, { rentText = it }, "Renta fija al mes (Q) — vacío si no cobran")
                // Probar contra una boleta real: mismas cuentas que hace la tesorería.
                NumberField(sampleText, { sampleText = it }, "Probar con una boleta: total de ventas (Q)")
                val sample = parseNumber(sampleText)
                if (sample != null && sample > 0 && percent != null && vat != null && retention != null) {
                    val st = posSettlement(sample, PosTerminalRate(percent = percent, vatPercent = vat, retentionPercent = retention))
                    Text(
                        "Comisión Q${st.commission.fmtMoney()} · IVA Q${st.vat.fmtMoney()} · " +
                            "Retención Q${st.retention.fmtMoney()}\nTe depositan Q${st.net.fmtMoney()}",
                        color = BrandColors.Primary, fontWeight = FontWeight.SemiBold,
                        style = MaterialTheme.typography.bodySmall
                    )
                }
                if (rateChanged) {
                    Text("¿Desde cuándo cambia?", style = MaterialTheme.typography.labelMedium, color = BrandColors.MutedSlate)
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        FilterChip(fromToday, { fromToday = true }, label = { Text("Desde hoy") })
                        FilterChip(!fromToday, { fromToday = false }, label = { Text("Estaba mal escrita") })
                    }
                    Text(
                        if (fromToday) "Lo cobrado antes se queda con ${current!!.percent.fmtTrim(3)} %."
                        else "Se corrige la tarifa vigente y se recalcula lo cobrado con ella.",
                        color = BrandColors.MutedSlate, style = MaterialTheme.typography.bodySmall
                    )
                }
                if (existing != null && existing.rates.size > 1) {
                    Text("Historial", style = MaterialTheme.typography.labelMedium, color = BrandColors.MutedSlate)
                    existing.rates.forEach { r ->
                        Text("Desde ${shortDate(r.fromDate)}: ${r.percent.fmtTrim(3)} % + IVA ${r.vatPercent.fmtTrim(2)} %" +
                            (if (r.retentionPercent > 0) " · retención ${r.retentionPercent.fmtTrim(3)} %" else "") +
                            if (r.monthlyRent > 0) " + Q${r.monthlyRent.fmtMoney()}/mes" else "",
                            style = MaterialTheme.typography.bodySmall)
                    }
                }
                if (existing != null) SwitchRow("Se sigue usando", active) { active = it }
            }
        },
        confirmButton = {
            Button(
                enabled = name.isNotBlank() && branchId.isNotEmpty() && bankId.isNotEmpty() && percent != null && rent != null &&
                    vat != null && retention != null,
                onClick = {
                    val newRate = PosTerminalRate(fromDate = now, percent = percent!!, monthlyRent = rent!!,
                        vatPercent = vat!!, retentionPercent = retention!!)
                    val rates = when {
                        existing == null || existing.rates.isEmpty() -> listOf(newRate.copy(fromDate = 0L))
                        !rateChanged -> existing.rates
                        fromToday -> existing.rates + newRate
                        else -> existing.rates.dropLast(1) + newRate.copy(fromDate = existing.rates.last().fromDate)
                    }
                    val branch = state.branches.firstOrNull { it.id == branchId }
                    onSave((existing ?: PosTerminal()).copy(
                        name = name.trim(), branchId = branchId, branchName = branch?.name.orEmpty(),
                        registerIds = registerIds.filter { id -> branchRegisters.any { it.id == id } },
                        bankAccountId = bankId, active = active
                    ).withRates(rates))
                }
            ) { Text("Guardar") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancelar") } }
    )
}

private val MONTHS = listOf("ene", "feb", "mar", "abr", "may", "jun", "jul", "ago", "sep", "oct", "nov", "dic")

private fun shortDate(millis: Long): String {
    if (millis <= 0) return "el inicio"
    val d = Instant.fromEpochMilliseconds(millis).toLocalDateTime(TimeZone.currentSystemDefault())
    return "${d.dayOfMonth} ${MONTHS[d.monthNumber - 1]} ${d.year}"
}

package com.bakery.erp.presentation.employees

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
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Checkbox
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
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
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import com.bakery.erp.model.BankAccount
import com.bakery.erp.model.PayFrequency
import com.bakery.erp.model.PayrollLine
import com.bakery.erp.model.PayrollRecord
import com.bakery.erp.model.TREASURY_CASH_GENERAL
import com.bakery.erp.model.User
import com.bakery.erp.ui.AdaptiveContainer
import com.bakery.erp.ui.BrandTopAppBar
import com.bakery.erp.ui.LoadingOverlay
import com.bakery.erp.ui.theme.BrandColors
import com.bakery.erp.util.fmtMoney

/**
 * "Planilla del mes": se elige la quincena (o semana), se corrige lo que cambió (horas extra,
 * créditos, efectivo o transferencia) y se paga todo de una vez desde la caja general o un banco.
 */
@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class)
@Composable
fun PayrollRunScreen(
    user: User?,
    onNavigateBack: () -> Unit,
    viewModel: PayrollRunViewModel
) {
    val state by viewModel.uiState.collectAsState()
    val snackbar = remember { SnackbarHostState() }
    var cashSource by rememberSaveable { mutableStateOf(TREASURY_CASH_GENERAL) }
    var transferAccount by rememberSaveable { mutableStateOf("") }

    LaunchedEffect(user?.orgId) { user?.orgId?.let { viewModel.start(it) } }
    LaunchedEffect(state.accounts) {
        if (transferAccount.isEmpty()) {
            transferAccount = (state.accounts.firstOrNull { it.paysSuppliers } ?: state.accounts.firstOrNull())?.id.orEmpty()
        }
    }
    LaunchedEffect(state.message, state.error) {
        val text = state.error ?: state.message ?: return@LaunchedEffect
        snackbar.showSnackbar(text)
        viewModel.clearMessages()
    }

    Scaffold(
        topBar = {
            BrandTopAppBar(
                title = { Text("Planilla") },
                navigationIcon = {
                    IconButton(onClick = onNavigateBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Atrás") }
                }
            )
        },
        snackbarHost = { SnackbarHost(snackbar) },
        bottomBar = {
            if (state.toPay.isNotEmpty()) PayBar(
                state = state,
                cashSource = cashSource, onCashSource = { cashSource = it },
                transferAccount = transferAccount, onTransferAccount = { transferAccount = it },
                onPay = { viewModel.pay(cashSource, transferAccount) }
            )
        },
        containerColor = BrandColors.Ivory
    ) { padding ->
        AdaptiveContainer(Modifier.padding(padding)) {
            LazyColumn(
                Modifier.fillMaxSize(),
                contentPadding = PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                item {
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        items(state.runs, key = { it.key }) { r ->
                            FilterChip(state.selected?.key == r.key, { viewModel.select(r) }, label = { Text(r.label) })
                        }
                    }
                }
                if (state.isLoading) {
                    item { CircularProgressIndicator(Modifier.padding(24.dp)) }
                    return@LazyColumn
                }
                if (state.lines.isEmpty() && state.paid.isEmpty()) {
                    item {
                        Text(
                            "Nadie cobra en este pago. La frecuencia sale del \"Tipo de pago\" de cada " +
                                "colaborador (Quincenal, Mensual, Semanal o Jornal) y el monto de su salario.",
                            color = BrandColors.MutedSlate
                        )
                    }
                }
                // La llave lleva el pago: al cambiar de quincena los campos arrancan de nuevo.
                items(state.lines, key = { "${state.selected?.key}_${it.employee.id}" }) { l ->
                    LineCard(l) { change -> viewModel.updateLine(l.employee.id, change) }
                }
                if (state.paid.isNotEmpty()) {
                    item { Text("Ya pagados", style = MaterialTheme.typography.titleSmall, color = BrandColors.Primary, fontWeight = FontWeight.Bold) }
                    items(state.paid.values.sortedBy { it.employeeName.lowercase() }, key = { "paid_" + it.employeeId }) { r ->
                        PaidRow(r, state.accounts)
                    }
                }
                item { Spacer(Modifier.height(8.dp)) }
            }
        }
        LoadingOverlay(visible = state.isPaying, message = "Pagando planilla…")
    }
}

@Composable
private fun LineCard(l: PayrollLine, onChange: ((PayrollLine) -> PayrollLine) -> Unit) {
    Card(colors = CardDefaults.cardColors(containerColor = androidx.compose.ui.graphics.Color.White)) {
        Column(Modifier.fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Checkbox(l.included, { v -> onChange { it.copy(included = v) } })
                Column(Modifier.weight(1f)) {
                    Text(l.employee.name, fontWeight = FontWeight.SemiBold, color = BrandColors.TextSlate)
                    Text(
                        "${PayFrequency.of(l.employee.paymentType).label} · salario Q${l.employee.baseSalary.fmtMoney()}" +
                            (if (l.employee.branchName.isNotBlank()) " · ${l.employee.branchName}" else ""),
                        style = MaterialTheme.typography.bodySmall, color = BrandColors.MutedSlate
                    )
                }
                Text("Q${l.net.fmtMoney()}", fontWeight = FontWeight.Bold, color = BrandColors.Primary)
            }
            if (!l.included) return@Column
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                MoneyField("Salario", l.ordinary, Modifier.weight(1f)) { v -> onChange { it.copy(ordinary = v) } }
                MoneyField("Horas extra", l.extras, Modifier.weight(1f)) { v -> onChange { it.copy(extras = v) } }
                MoneyField("Créditos", l.credits, Modifier.weight(1f)) { v -> onChange { it.copy(credits = v) } }
            }
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Switch(l.igssAffiliated, { v -> onChange { it.copy(igssAffiliated = v) } })
                Text(
                    if (l.igssAffiliated) "IGSS −Q${l.igssEmployee.fmtMoney()}" else "Sin IGSS",
                    style = MaterialTheme.typography.bodySmall, modifier = Modifier.weight(1f)
                )
                FilterChip(!l.byTransfer, { onChange { it.copy(byTransfer = false) } }, label = { Text("Efectivo") })
                FilterChip(l.byTransfer, { onChange { it.copy(byTransfer = true) } }, label = { Text("Transferencia") })
            }
            if (l.byTransfer && l.employee.bankAccount.isNotBlank()) {
                Text("A ${listOf(l.employee.bank, l.employee.bankAccount).filter { it.isNotBlank() }.joinToString(" · ")}",
                    style = MaterialTheme.typography.bodySmall, color = BrandColors.MutedSlate)
            }
            if (l.net < 0) Text("El neto queda negativo: baja los créditos.", color = MaterialTheme.colorScheme.error,
                style = MaterialTheme.typography.bodySmall)
        }
    }
}

@Composable
private fun MoneyField(label: String, value: Double, modifier: Modifier, onValue: (Double) -> Unit) {
    var text by remember { mutableStateOf(if (value == 0.0) "" else value.fmtMoney().replace(",", "")) }
    OutlinedTextField(
        value = text,
        onValueChange = { v ->
            text = v.filter { it.isDigit() || it == '.' }
            onValue(text.toDoubleOrNull() ?: 0.0)
        },
        label = { Text(label) },
        prefix = { Text("Q") },
        singleLine = true,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
        modifier = modifier
    )
}

@Composable
private fun PaidRow(r: PayrollRecord, accounts: List<BankAccount>) {
    val from = when (r.paidFromAccountId) {
        "" -> "sin cuenta"
        TREASURY_CASH_GENERAL -> "Caja general"
        else -> accounts.firstOrNull { it.id == r.paidFromAccountId }?.label ?: "otra cuenta"
    }
    Row(Modifier.fillMaxWidth().padding(horizontal = 4.dp), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f)) {
            Text(r.employeeName, color = BrandColors.TextSlate)
            Text("${r.paymentMethod} · $from", style = MaterialTheme.typography.bodySmall, color = BrandColors.MutedSlate)
        }
        Text("Q${r.totalNet.fmtMoney()}", color = BrandColors.MutedSlate)
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun PayBar(
    state: PayrollRunUiState,
    cashSource: String,
    onCashSource: (String) -> Unit,
    transferAccount: String,
    onTransferAccount: (String) -> Unit,
    onPay: () -> Unit
) {
    Surface(shadowElevation = 8.dp, color = androidx.compose.ui.graphics.Color.White) {
        Column(
            Modifier.fillMaxWidth().navigationBarsPadding().padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            if (state.cashTotal > 0.0) {
                Text("Efectivo Q${state.cashTotal.fmtMoney()} sale de", style = MaterialTheme.typography.labelMedium, color = BrandColors.MutedSlate)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(cashSource == TREASURY_CASH_GENERAL, { onCashSource(TREASURY_CASH_GENERAL) }, label = { Text("Caja general") })
                    state.accounts.forEach { a -> FilterChip(cashSource == a.id, { onCashSource(a.id) }, label = { Text(a.label) }) }
                }
            }
            if (state.transferTotal > 0.0) {
                Text("Transferencias Q${state.transferTotal.fmtMoney()} salen de", style = MaterialTheme.typography.labelMedium, color = BrandColors.MutedSlate)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    state.accounts.forEach { a -> FilterChip(transferAccount == a.id, { onTransferAccount(a.id) }, label = { Text(a.label) }) }
                }
                if (state.accounts.isEmpty()) Text("Da de alta la cuenta en Cuentas bancarias.",
                    color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
            }
            if (state.employerIgss > 0.0) {
                Text("IGSS patronal de este pago: Q${state.employerIgss.fmtMoney()} (se paga al IGSS aparte).",
                    style = MaterialTheme.typography.bodySmall, color = BrandColors.MutedSlate)
            }
            Button(
                onClick = onPay,
                enabled = !state.isPaying && state.toPay.none { it.net < 0 } &&
                    (state.transferTotal <= 0.0 || transferAccount.isNotEmpty()),
                modifier = Modifier.fillMaxWidth()
            ) { Text("Pagar ${state.toPay.size} · Q${(state.cashTotal + state.transferTotal).fmtMoney()}") }
        }
    }
}

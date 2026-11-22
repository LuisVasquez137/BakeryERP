package com.bakery.erp.presentation.employees

import com.bakery.erp.util.toDecimalOrNull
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
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import com.bakery.erp.model.IGSS_EMPLOYEE_RATE
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.material.icons.filled.CalendarToday
import kotlinx.datetime.toLocalDateTime
import androidx.compose.material3.Button
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.TextButton
import com.bakery.erp.ui.theme.BrandChip
import com.bakery.erp.ui.theme.ChipTone
import kotlinx.datetime.LocalDate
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
import com.bakery.erp.model.BenefitKind
import com.bakery.erp.model.BenefitLine
import com.bakery.erp.model.PayrollSettings
import com.bakery.erp.model.ordinarySalary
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
    var vacationDialog by remember { mutableStateOf<VacationRow?>(null) }
    var showSettings by remember { mutableStateOf(false) }
    var payOne by remember { mutableStateOf<PayOne?>(null) }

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
            if (state.benefit != null) {
                if (state.benefitToPay.isNotEmpty()) BenefitPayBar(
                    state = state,
                    cashSource = cashSource, onCashSource = { cashSource = it },
                    transferAccount = transferAccount, onTransferAccount = { transferAccount = it },
                    onPay = { viewModel.payBenefit(cashSource, transferAccount) }
                )
            } else if (!state.showVacations && state.toPay.isNotEmpty()) PayBar(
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
                        item(key = "vacaciones") {
                            FilterChip(state.showVacations, { viewModel.showVacations(true) }, label = { Text("Vacaciones") })
                        }
                        items(BenefitKind.entries, key = { it.name }) { k ->
                            FilterChip(state.benefit == k, { viewModel.showBenefit(k) }, label = { Text(k.label) })
                        }
                        items(state.runs, key = { it.key }) { r ->
                            FilterChip(!state.showVacations && state.benefit == null && state.selected?.key == r.key,
                                { viewModel.showVacations(false); viewModel.select(r) }, label = { Text(r.label) })
                        }
                    }
                }
                if (state.benefit != null) {
                    benefitItems(state, onSettings = { showSettings = true },
                        onChange = { id, change -> viewModel.updateBenefitLine(id, change) },
                        onPay = { l -> payOne = PayOne(l.employee.id, l.employee.name, l.amount, l.byTransfer, benefit = true) })
                    return@LazyColumn
                }
                if (state.showVacations) {
                    vacationItems(state, onResolve = { vacationDialog = it }, onHireDate = viewModel::setHireDate)
                    return@LazyColumn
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
                if (state.lines.isNotEmpty() || state.paid.isNotEmpty()) item(key = "run_progress") {
                    PayProgress(
                        paid = state.paid.size, total = state.paid.size + state.lines.size,
                        paidAmount = state.paid.values.sumOf { it.totalNet },
                        pendingAmount = state.lines.sumOf { it.net }
                    )
                }
                // La llave lleva el pago: al cambiar de quincena los campos arrancan de nuevo.
                items(state.lines, key = { "${state.selected?.key}_${it.employee.id}" }) { l ->
                    LineCard(l, onPay = { payOne = PayOne(l.employee.id, l.employee.name, l.net, l.byTransfer, benefit = false) }) { change ->
                        viewModel.updateLine(l.employee.id, change)
                    }
                }
                if (state.paid.isNotEmpty()) {
                    item { Text("Ya pagados", style = MaterialTheme.typography.titleSmall, color = BrandColors.Primary, fontWeight = FontWeight.Bold) }
                    items(state.paid.values.sortedBy { it.employeeName.lowercase() }, key = { "paid_" + it.id }) { r ->
                        PaidRow(r, state.accounts)
                    }
                }
                item { Spacer(Modifier.height(8.dp)) }
            }
        }
        LoadingOverlay(visible = state.isPaying, message = when {
            state.showVacations -> "Guardando vacaciones…"
            state.benefit != null -> "Pagando ${state.benefit?.label.orEmpty()}…"
            else -> "Pagando planilla…"
        })
    }
    if (showSettings) SettingsDialog(state.settings, onDismiss = { showSettings = false }) {
        viewModel.saveSettings(it); showSettings = false
    }
    payOne?.let { p ->
        PayOneDialog(p, state.accounts, onDismiss = { payOne = null }) { from ->
            if (p.benefit) viewModel.payBenefit(from, from, onlyEmployeeId = p.employeeId)
            else viewModel.pay(from, from, onlyEmployeeId = p.employeeId)
            payOne = null
        }
    }
    vacationDialog?.let { row ->
        VacationDialog(
            row = row,
            accounts = state.accounts,
            onDismiss = { vacationDialog = null },
            onConfirm = { days, amount, from, byTransfer, paidBeforeOn ->
                viewModel.resolveVacation(row, days, amount, from, byTransfer, paidBeforeOn); vacationDialog = null
            }
        )
    }
}

@Composable
private fun LineCard(l: PayrollLine, onPay: () -> Unit, onChange: ((PayrollLine) -> PayrollLine) -> Unit) {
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
            Button(onClick = onPay, enabled = l.net >= 0, modifier = Modifier.fillMaxWidth()) {
                Text("Pagar a ${l.employee.name.substringBefore(' ')} · Q${l.net.fmtMoney()}")
            }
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
            onValue(text.toDecimalOrNull() ?: 0.0)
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
            ) { Text("Pagar los ${state.toPay.size} marcados · Q${(state.cashTotal + state.transferTotal).fmtMoney()}") }
        }
    }
}

// ── Vacaciones ────────────────────────────────────────────────────────────────

private fun LocalDate.dmy(): String =
    "${dayOfMonth.toString().padStart(2, '0')}/${monthNumber.toString().padStart(2, '0')}/$year"

private fun LazyListScope.vacationItems(
    state: PayrollRunUiState,
    onResolve: (VacationRow) -> Unit,
    onHireDate: (String, LocalDate) -> Unit
) {
    item(key = "vac_help") {
        Text(
            "15 días hábiles por cada año cumplido desde su fecha de ingreso. Cada año se resuelve " +
                "una vez: las descansa (su salario sigue en la planilla normal) o se las pagas " +
                "porque se queda trabajando. Lo pagado sale de la cuenta que elijas y suma al costo del mes.",
            style = MaterialTheme.typography.bodySmall, color = BrandColors.MutedSlate
        )
    }
    if (state.isVacationsLoading && state.vacations.isEmpty()) {
        item(key = "vac_loading") { CircularProgressIndicator(Modifier.padding(24.dp)) }
        return
    }
    items(state.vacations, key = { "vac_" + it.employee.id }) { row ->
        VacationCard(row, onResolve = { onResolve(row) }, onHireDate = { onHireDate(row.employee.id, it) })
    }
    item(key = "vac_end") { Spacer(Modifier.height(8.dp)) }
}

@Composable
private fun VacationCard(row: VacationRow, onResolve: () -> Unit, onHireDate: (LocalDate) -> Unit) {
    val record = row.record
    val year = row.year
    Card(colors = CardDefaults.cardColors(containerColor = androidx.compose.ui.graphics.Color.White)) {
        Column(Modifier.fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text(row.employee.name, fontWeight = FontWeight.SemiBold, color = BrandColors.TextSlate)
                    Text(
                        listOfNotNull(
                            row.hire?.let { "Ingresó ${it.dmy()}" },
                            row.employee.branchName.takeIf { it.isNotBlank() }
                        ).joinToString(" · ").ifEmpty { PayFrequency.of(row.employee.paymentType).label },
                        style = MaterialTheme.typography.bodySmall, color = BrandColors.MutedSlate
                    )
                }
                when {
                    row.isPending -> BrandChip("Le tocan", ChipTone.ATTENTION)
                    record != null && record.totalGross > 0 -> BrandChip("Pagadas", ChipTone.SUCCESS)
                    record != null -> BrandChip("Descansó", ChipTone.SUCCESS)
                }
            }
            when {
                row.hire == null -> HireDateInput(onHireDate)
                year == null -> Text(
                    "Todavía no cumple un año. Le tocan desde ${row.nextDue?.dmy().orEmpty()}.",
                    style = MaterialTheme.typography.bodySmall, color = BrandColors.MutedSlate
                )
                record == null -> {
                    Text(
                        "Año ${year.number}: le tocan desde ${year.dueFrom.dmy()}. " +
                            "15 días a su salario ≈ Q${row.proposed.fmtMoney()}.",
                        style = MaterialTheme.typography.bodySmall, color = BrandColors.TextSlate
                    )
                    Button(onClick = onResolve, modifier = Modifier.fillMaxWidth()) { Text("Resolver vacaciones") }
                }
                else -> Text(
                    "Año ${year.number}: " +
                        (if (record.totalGross > 0) "pagadas Q${record.totalNet.fmtMoney()}" else "las descansó") +
                        ". Las siguientes desde ${row.nextDue?.dmy().orEmpty()}.",
                    style = MaterialTheme.typography.bodySmall, color = BrandColors.MutedSlate
                )
            }
        }
    }
}

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun HireDateInput(onSave: (LocalDate) -> Unit) {
    var showPicker by remember { mutableStateOf(false) }
    Text("Sin fecha de ingreso: sin ella no se sabe cuándo le tocan.",
        style = MaterialTheme.typography.bodySmall, color = BrandColors.AccentDeep)
    OutlinedButton(onClick = { showPicker = true }, modifier = Modifier.fillMaxWidth()) {
        Icon(Icons.Default.CalendarToday, null, modifier = Modifier.padding(end = 8.dp))
        Text("Poner fecha de ingreso")
    }
    if (showPicker) {
        // Mismo calendario que la ficha: devuelve medianoche UTC del día elegido.
        val dp = rememberDatePickerState()
        DatePickerDialog(
            onDismissRequest = { showPicker = false },
            confirmButton = {
                TextButton(
                    onClick = {
                        dp.selectedDateMillis
                            ?.let { kotlin.time.Instant.fromEpochMilliseconds(it).toLocalDateTime(kotlinx.datetime.TimeZone.UTC).date }
                            ?.takeIf { it <= PayrollRunViewModel.today() }
                            ?.let(onSave)
                        showPicker = false
                    },
                    enabled = dp.selectedDateMillis != null
                ) { Text("Guardar") }
            },
            dismissButton = { TextButton(onClick = { showPicker = false }) { Text("Cancelar") } }
        ) { DatePicker(dp) }
    }
}

@OptIn(ExperimentalLayoutApi::class, ExperimentalMaterial3Api::class)
@Composable
private fun VacationDialog(
    row: VacationRow,
    accounts: List<BankAccount>,
    onDismiss: () -> Unit,
    onConfirm: (days: Double, amount: Double, accountId: String, byTransfer: Boolean, paidBeforeOn: LocalDate?) -> Unit
) {
    val year = row.year ?: return
    var daysText by remember { mutableStateOf("15") }
    var amountText by remember { mutableStateOf(row.proposed.fmtMoney().replace(",", "")) }
    var byTransfer by remember { mutableStateOf(false) }
    var from by remember { mutableStateOf(TREASURY_CASH_GENERAL) }
    // "Ya se las pagué": el dinero salió antes (fuera del sistema); solo se anota con su fecha.
    var paidBefore by remember { mutableStateOf(false) }
    var paidOn by remember { mutableStateOf<LocalDate?>(null) }
    var showPicker by remember { mutableStateOf(false) }
    val days = daysText.toDecimalOrNull() ?: 0.0
    val amount = amountText.toDecimalOrNull() ?: 0.0
    val igss = if (row.employee.igssAffiliated) amount * IGSS_EMPLOYEE_RATE else 0.0
    if (showPicker) {
        val dp = rememberDatePickerState()
        DatePickerDialog(
            onDismissRequest = { showPicker = false },
            confirmButton = {
                TextButton(
                    onClick = {
                        dp.selectedDateMillis
                            ?.let { kotlin.time.Instant.fromEpochMilliseconds(it).toLocalDateTime(kotlinx.datetime.TimeZone.UTC).date }
                            ?.takeIf { it <= PayrollRunViewModel.today() }
                            ?.let { paidOn = it }
                        showPicker = false
                    },
                    enabled = dp.selectedDateMillis != null
                ) { Text("Listo") }
            },
            dismissButton = { TextButton(onClick = { showPicker = false }) { Text("Cancelar") } }
        ) { DatePicker(dp) }
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Vacaciones de ${row.employee.name.substringBefore(' ')}") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Año ${year.number}: ${year.start.dmy()} – ${year.dueFrom.dmy()}",
                    style = MaterialTheme.typography.bodySmall, color = BrandColors.MutedSlate)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(daysText, { daysText = it.filter { c -> c.isDigit() || c == '.' } },
                        label = { Text("Días") }, singleLine = true, modifier = Modifier.weight(1f),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal))
                    OutlinedTextField(amountText, { amountText = it.filter { c -> c.isDigit() || c == '.' } },
                        label = { Text("Monto") }, prefix = { Text("Q") }, singleLine = true, modifier = Modifier.weight(1.4f),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal))
                }
                if (igss > 0) Text("IGSS −Q${igss.fmtMoney()} · le entregas Q${(amount - igss).fmtMoney()}",
                    style = MaterialTheme.typography.bodySmall, color = BrandColors.MutedSlate)
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(!byTransfer, { byTransfer = false; from = TREASURY_CASH_GENERAL }, label = { Text("Efectivo") })
                    FilterChip(byTransfer, { byTransfer = true; from = accounts.firstOrNull()?.id.orEmpty() }, label = { Text("Transferencia") })
                }
                FilterChip(paidBefore, { paidBefore = !paidBefore }, label = { Text("Ya se las pagué antes") })
                if (paidBefore) {
                    OutlinedButton(onClick = { showPicker = true }, modifier = Modifier.fillMaxWidth()) {
                        Icon(Icons.Default.CalendarToday, null, modifier = Modifier.padding(end = 8.dp))
                        Text(paidOn?.let { "Pagadas el ${it.dmy()}" } ?: "¿Cuándo se las pagaste?")
                    }
                    Text("Solo se anota: no sale dinero de ninguna cuenta y el costo cae en el mes de esa fecha.",
                        style = MaterialTheme.typography.labelSmall, color = BrandColors.MutedSlate)
                } else {
                    Text("Sale de", style = MaterialTheme.typography.labelMedium, color = BrandColors.MutedSlate)
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        if (!byTransfer) FilterChip(from == TREASURY_CASH_GENERAL, { from = TREASURY_CASH_GENERAL }, label = { Text("Caja general") })
                        accounts.forEach { a -> FilterChip(from == a.id, { from = a.id }, label = { Text(a.label) }) }
                    }
                }
                Text("Si las descansa, toca \"Las descansó\": no sale dinero aparte, su salario de esos días va en la planilla normal.",
                    style = MaterialTheme.typography.labelSmall, color = BrandColors.MutedSlate)
            }
        },
        confirmButton = {
            if (paidBefore) {
                Button(onClick = { onConfirm(days, amount, "", byTransfer, paidOn) }, enabled = days > 0 && amount > 0 && paidOn != null) {
                    Text("Anotar Q${amount.fmtMoney()}")
                }
            } else {
                Button(onClick = { onConfirm(days, amount, from, byTransfer, null) }, enabled = days > 0 && amount > 0 && from.isNotEmpty()) {
                    Text("Pagar Q${amount.fmtMoney()}")
                }
            }
        },
        dismissButton = {
            Row {
                TextButton(onClick = { onConfirm(days, 0.0, "", false, null) }, enabled = days > 0) { Text("Las descansó") }
                TextButton(onClick = onDismiss) { Text("Cancelar") }
            }
        }
    )
}

// ── Aguinaldo y Bono 14 ───────────────────────────────────────────────────────

private fun LazyListScope.benefitItems(
    state: PayrollRunUiState,
    onSettings: () -> Unit,
    onChange: (String, (BenefitLine) -> BenefitLine) -> Unit,
    onPay: (BenefitLine) -> Unit
) {
    val kind = state.benefit ?: return
    val period = state.benefitPeriod
    item(key = "ben_head") {
        Card(colors = CardDefaults.cardColors(containerColor = androidx.compose.ui.graphics.Color.White)) {
            Column(Modifier.fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
                if (period != null) Text(
                    "${kind.label} ${period.year}: ${period.start.dmy()} – ${period.end.dmy()}",
                    fontWeight = FontWeight.SemiBold, color = BrandColors.Primary
                )
                val agreed = state.settings.agreedFor(kind)
                Text(
                    (if (agreed > 0) "Acordado por año completo: Q${agreed.fmtMoney()}" else "Por año completo: un salario (ley)") +
                        " · salario mínimo Q${state.settings.minimumWage.fmtMoney()}",
                    style = MaterialTheme.typography.bodySmall, color = BrandColors.TextSlate
                )
                if (state.settings.minimumWage <= 0.0) Text(
                    "Pon el salario mínimo para comparar contra la ley.",
                    style = MaterialTheme.typography.bodySmall, color = BrandColors.AccentDeep
                )
                if (!state.isBenefitLoading) {
                    Text(
                        "Total acordado Q${state.benefitAgreedTotal.fmtMoney()} · ley Q${state.benefitLegalTotal.fmtMoney()} · " +
                            "diferencia Q${(state.benefitLegalTotal - state.benefitAgreedTotal).fmtMoney()}",
                        style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.SemiBold, color = BrandColors.TextSlate
                    )
                }
                OutlinedButton(onClick = onSettings) { Text("Datos de planilla de la empresa") }
            }
        }
    }
    if (state.isBenefitLoading && state.benefitLines.isEmpty() && state.benefitPaid.isEmpty()) {
        item(key = "ben_loading") { CircularProgressIndicator(Modifier.padding(24.dp)) }
        return
    }
    item(key = "ben_progress") {
        PayProgress(
            paid = state.benefitPaid.size, total = state.benefitPaid.size + state.benefitLines.size,
            paidAmount = state.benefitPaid.sumOf { it.totalNet },
            pendingAmount = state.benefitLines.sumOf { it.amount }
        )
    }
    items(state.benefitLines, key = { "ben_${kind.name}_${it.employee.id}" }) { l ->
        BenefitCard(l, state.settings, onPay = { onPay(l) }) { change -> onChange(l.employee.id, change) }
    }
    if (state.benefitPaid.isNotEmpty()) {
        item(key = "ben_paid_t") {
            Text("Ya pagados", style = MaterialTheme.typography.titleSmall, color = BrandColors.Primary, fontWeight = FontWeight.Bold)
        }
        items(state.benefitPaid, key = { "ben_paid_" + it.employeeId }) { r -> PaidRow(r, state.accounts) }
    }
    item(key = "ben_end") {
        Text(
            "Cada mes se aparta 1/12 de lo acordado como costo (estado de resultados y costo del pan). " +
                "Pagarlo solo saca el dinero; no vuelve a sumar costo. Quien no recibe prestaciones se marca en su ficha.",
            style = MaterialTheme.typography.labelSmall, color = BrandColors.MutedSlate
        )
    }
}

@Composable
private fun BenefitCard(l: BenefitLine, settings: PayrollSettings, onPay: () -> Unit, onChange: ((BenefitLine) -> BenefitLine) -> Unit) {
    Card(colors = CardDefaults.cardColors(containerColor = androidx.compose.ui.graphics.Color.White)) {
        Column(Modifier.fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Checkbox(l.included, { v -> onChange { it.copy(included = v) } })
                Column(Modifier.weight(1f)) {
                    Text(l.employee.name, fontWeight = FontWeight.SemiBold, color = BrandColors.TextSlate)
                    Text(
                        (if (l.fraction < 0.9999) "Proporcional ${kotlin.math.round(l.fraction * 1000) / 10} %" else "Año completo") +
                            (if (l.employee.hireDate <= 0L) " · sin fecha de ingreso" else "") +
                            " · salario recibo Q${l.employee.ordinarySalary(settings).fmtMoney()}",
                        style = MaterialTheme.typography.bodySmall, color = BrandColors.MutedSlate
                    )
                }
                Text("Q${l.amount.fmtMoney()}", fontWeight = FontWeight.Bold, color = BrandColors.Primary)
            }
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                MoneyField("A pagar", l.amount, Modifier.weight(1f)) { v -> onChange { it.copy(amount = v) } }
                Column(Modifier.weight(1f)) {
                    Text("Ley Q${l.legal.fmtMoney()}", style = MaterialTheme.typography.bodySmall, color = BrandColors.TextSlate)
                    if (l.gap > 0.005) Text("Falta Q${l.gap.fmtMoney()}", style = MaterialTheme.typography.bodySmall, color = BrandColors.AccentDeep)
                }
            }
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(!l.byTransfer, { onChange { it.copy(byTransfer = false) } }, label = { Text("Efectivo") })
                FilterChip(l.byTransfer, { onChange { it.copy(byTransfer = true) } }, label = { Text("Transferencia") })
            }
            Button(onClick = onPay, enabled = l.amount > 0, modifier = Modifier.fillMaxWidth()) {
                Text("Pagar a ${l.employee.name.substringBefore(' ')} · Q${l.amount.fmtMoney()}")
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun BenefitPayBar(
    state: PayrollRunUiState,
    cashSource: String,
    onCashSource: (String) -> Unit,
    transferAccount: String,
    onTransferAccount: (String) -> Unit,
    onPay: () -> Unit
) {
    Surface(shadowElevation = 8.dp, color = androidx.compose.ui.graphics.Color.White) {
        Column(Modifier.fillMaxWidth().navigationBarsPadding().padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            if (state.benefitCash > 0.0) {
                Text("Efectivo Q${state.benefitCash.fmtMoney()} sale de", style = MaterialTheme.typography.labelMedium, color = BrandColors.MutedSlate)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilterChip(cashSource == TREASURY_CASH_GENERAL, { onCashSource(TREASURY_CASH_GENERAL) }, label = { Text("Caja general") })
                    state.accounts.forEach { a -> FilterChip(cashSource == a.id, { onCashSource(a.id) }, label = { Text(a.label) }) }
                }
            }
            if (state.benefitTransfer > 0.0) {
                Text("Transferencias Q${state.benefitTransfer.fmtMoney()} salen de", style = MaterialTheme.typography.labelMedium, color = BrandColors.MutedSlate)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    state.accounts.forEach { a -> FilterChip(transferAccount == a.id, { onTransferAccount(a.id) }, label = { Text(a.label) }) }
                }
            }
            val n = state.benefitToPay.count { it.amount > 0 }
            Button(
                onClick = onPay,
                enabled = !state.isPaying && n > 0 && (state.benefitTransfer <= 0.0 || transferAccount.isNotEmpty()),
                modifier = Modifier.fillMaxWidth()
            ) { Text("Pagar a los $n marcados · Q${(state.benefitCash + state.benefitTransfer).fmtMoney()}") }
        }
    }
}

@Composable
private fun SettingsField(label: String, value: String, help: String?, onValue: (String) -> Unit) {
    OutlinedTextField(
        value = value, onValueChange = { onValue(it.filter { c -> c.isDigit() || c == '.' }) },
        label = { Text(label) }, prefix = { Text("Q") }, singleLine = true,
        supportingText = help?.let { h -> { Text(h) } },
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
        modifier = Modifier.fillMaxWidth()
    )
}

@Composable
private fun SettingsDialog(current: PayrollSettings, onDismiss: () -> Unit, onSave: (PayrollSettings) -> Unit) {
    fun Double.txt() = if (this > 0.0) fmtMoney().replace(",", "") else ""
    var min by remember { mutableStateOf(current.minimumWage.txt()) }
    var bonus by remember { mutableStateOf(current.incentiveBonus.txt()) }
    var agu by remember { mutableStateOf(current.aguinaldoAgreed.txt()) }
    var b14 by remember { mutableStateOf(current.bono14Agreed.txt()) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Datos de planilla") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(4.dp), modifier = Modifier.verticalScroll(rememberScrollState())) {
                SettingsField("Salario mínimo mensual", min, "Sin bonificación. Es el \"Salario\" del recibo y la base de la ley.") { min = it }
                SettingsField("Bonificación incentivo", bonus, null) { bonus = it }
                SettingsField("Aguinaldo por año completo", agu, "Lo que pagas. Vacío = un salario (ley).") { agu = it }
                SettingsField("Bono 14 por año completo", b14, "Vacío = un salario (ley). A una persona distinta se le cambia en su ficha.") { b14 = it }
            }
        },
        confirmButton = {
            Button(onClick = {
                onSave(current.copy(
                    minimumWage = min.toDecimalOrNull() ?: 0.0,
                    incentiveBonus = bonus.toDecimalOrNull() ?: 0.0,
                    aguinaldoAgreed = agu.toDecimalOrNull() ?: 0.0,
                    bono14Agreed = b14.toDecimalOrNull() ?: 0.0
                ))
            }) { Text("Guardar") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancelar") } }
    )
}

// ── Pago por persona ──────────────────────────────────────────────────────────

/** Lo que se paga con el botón de una tarjeta: una sola persona, cuando ella cobra. */
private data class PayOne(
    val employeeId: String, val name: String, val amount: Double, val byTransfer: Boolean, val benefit: Boolean
)

/** Pagados / total arriba de la lista: a quién ya se le pagó y cuánto falta. */
@Composable
private fun PayProgress(paid: Int, total: Int, paidAmount: Double, pendingAmount: Double) {
    Card(colors = CardDefaults.cardColors(containerColor = androidx.compose.ui.graphics.Color.White)) {
        Row(Modifier.fillMaxWidth().padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text("Pagados $paid de $total", fontWeight = FontWeight.SemiBold, color = BrandColors.TextSlate)
                Text("Pagado Q${paidAmount.fmtMoney()} · falta Q${pendingAmount.fmtMoney()}",
                    style = MaterialTheme.typography.bodySmall, color = BrandColors.MutedSlate)
            }
            when {
                total > 0 && paid == total -> BrandChip("Completo", ChipTone.SUCCESS)
                paid > 0 -> BrandChip("Faltan ${total - paid}", ChipTone.ATTENTION)
                else -> BrandChip("Nadie pagado", ChipTone.NEUTRAL)
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun PayOneDialog(p: PayOne, accounts: List<BankAccount>, onDismiss: () -> Unit, onConfirm: (String) -> Unit) {
    var from by remember {
        mutableStateOf(if (p.byTransfer) accounts.firstOrNull { it.paysSuppliers }?.id ?: accounts.firstOrNull()?.id.orEmpty() else TREASURY_CASH_GENERAL)
    }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Pagar a ${p.name.substringBefore(' ')}") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                Text("Q${p.amount.fmtMoney()} · ${if (p.byTransfer) "transferencia" else "efectivo"}",
                    fontWeight = FontWeight.SemiBold, color = BrandColors.TextSlate)
                Text("Sale de", style = MaterialTheme.typography.labelMedium, color = BrandColors.MutedSlate)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    if (!p.byTransfer) FilterChip(from == TREASURY_CASH_GENERAL, { from = TREASURY_CASH_GENERAL }, label = { Text("Caja general") })
                    accounts.forEach { a -> FilterChip(from == a.id, { from = a.id }, label = { Text(a.label) }) }
                }
                if (p.byTransfer && accounts.isEmpty()) Text("Da de alta la cuenta en Cuentas bancarias.",
                    color = MaterialTheme.colorScheme.error, style = MaterialTheme.typography.bodySmall)
            }
        },
        confirmButton = { Button(onClick = { onConfirm(from) }, enabled = from.isNotEmpty()) { Text("Pagar") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancelar") } }
    )
}

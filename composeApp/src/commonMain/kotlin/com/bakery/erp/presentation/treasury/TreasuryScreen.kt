package com.bakery.erp.presentation.treasury

import com.bakery.erp.util.toDecimalOrNull
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.clickable
import com.bakery.erp.domain.StatementMonth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import com.bakery.erp.util.fmtTrim
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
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
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.AccountBalance
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Payments
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Checkbox
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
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
import com.bakery.erp.domain.TreasuryGap
import com.bakery.erp.domain.isAutomatic
import com.bakery.erp.domain.treasuryStatement
import com.bakery.erp.model.BankAccount
import com.bakery.erp.model.MoneyAccount
import com.bakery.erp.model.MoneyAccountKind
import com.bakery.erp.model.PendingPickup
import com.bakery.erp.model.TreasuryMovement
import com.bakery.erp.model.TreasuryMovementType
import com.bakery.erp.model.User
import com.bakery.erp.model.formatPeriodLabel
import com.bakery.erp.ui.AdaptiveContainer
import com.bakery.erp.ui.BrandTopAppBar
import com.bakery.erp.ui.LoadingOverlay
import com.bakery.erp.ui.theme.BrandChip
import com.bakery.erp.ui.theme.BrandColors
import com.bakery.erp.ui.theme.ChipTone
import com.bakery.erp.util.fmtMoney
import kotlinx.datetime.TimeZone
import kotlinx.datetime.toLocalDateTime
import kotlin.math.abs
import kotlin.time.Clock
import kotlin.time.Instant

/** Qué diálogo está abierto. Uno a la vez. */
private sealed interface TreasuryDialog {
    data class Account(val existing: MoneyAccount?, val kind: String, val name: String) : TreasuryDialog
    data class Simple(val type: String) : TreasuryDialog
    data object Transfer : TreasuryDialog
    data class Count(val accountId: String) : TreasuryDialog
    data class Pickup(val pickup: PendingPickup) : TreasuryDialog
    data object Salary : TreasuryDialog
    data object PaySalary : TreasuryDialog
    data class Movement(val movement: TreasuryMovement) : TreasuryDialog
    data class AccountMenu(val account: AccountWithBalance) : TreasuryDialog
    data class OpenBank(val bank: BankAccount) : TreasuryDialog
    data class PayFixed(val payable: com.bakery.erp.model.FixedPayable) : TreasuryDialog
    data object AdminAccount : TreasuryDialog
    data class CardCharge(val entry: com.bakery.erp.domain.StatementEntry) : TreasuryDialog
    data class DaySummary(val date: kotlinx.datetime.LocalDate) : TreasuryDialog
}

@OptIn(ExperimentalMaterial3Api::class, ExperimentalLayoutApi::class, ExperimentalFoundationApi::class)
@Composable
fun TreasuryScreen(
    user: User?,
    onNavigateBack: () -> Unit,
    onNavigateToBankAccounts: () -> Unit,
    viewModel: TreasuryViewModel
) {
    val state by viewModel.uiState.collectAsState()
    val snackbar = remember { SnackbarHostState() }
    var dialog by remember { mutableStateOf<TreasuryDialog?>(null) }
    // Cuenta del estado de cuenta; null = todas juntas.
    var statementAccount by rememberSaveable { mutableStateOf<String?>(null) }
    // Mes que se ve en Movimientos (de uno en uno) y la búsqueda dentro de él.
    val tz = TimeZone.currentSystemDefault()
    val thisMonth = remember { StatementMonth.of(Clock.System.now().toEpochMilliseconds(), tz) }
    var monthYear by rememberSaveable { mutableStateOf(thisMonth.year) }
    var monthNumber by rememberSaveable { mutableStateOf(thisMonth.month) }
    val shownMonth = StatementMonth(monthYear, monthNumber)
    var query by rememberSaveable { mutableStateOf("") }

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
                title = { Text("Tesorería") },
                navigationIcon = {
                    IconButton(onClick = onNavigateBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, "Atrás") }
                },
                actions = {
                    if (state.isRefreshing) {
                        CircularProgressIndicator(Modifier.size(20.dp), color = Color.White, strokeWidth = 2.dp)
                    } else {
                        IconButton(onClick = viewModel::refresh) { Icon(Icons.Default.Refresh, "Actualizar") }
                    }
                    IconButton(onClick = onNavigateToBankAccounts) { Icon(Icons.Default.AccountBalance, "Cuentas bancarias") }
                    IconButton(onClick = { dialog = TreasuryDialog.Account(null, MoneyAccountKind.CASH, "") }) {
                        Icon(Icons.Default.Add, "Agregar caja de efectivo")
                    }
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
            BoxWithConstraints(Modifier.fillMaxSize()) {
            val isWide = maxWidth >= 600.dp
            // Una cuenta archivada o borrada deja de ser filtro.
            val accountFilter = statementAccount?.takeIf { id -> state.activeAccounts.any { it.account.id == id } }
            val monthStatement = remember(state.accounts, state.movements, accountFilter, shownMonth) {
                treasuryStatement(state.accounts.map { it.account }, state.movements, accountFilter, tz, month = shownMonth)
            }
            val statement = remember(monthStatement, query) { monthStatement.filtered(query, state::accountName) }
            // Hasta el mes en que se abrió la primera cuenta: antes no hay nada que ver.
            val firstMonth = state.activeAccounts.minOfOrNull { it.account.openingDate }
                ?.let { StatementMonth.of(it, tz) } ?: thisMonth
            LazyColumn(
                modifier = Modifier.fillMaxSize(),
                contentPadding = androidx.compose.foundation.layout.PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                if (state.accounts.isEmpty() && state.banksWithoutOpening.isEmpty()) {
                    item {
                        EmptyStart(
                            onAddCash = { dialog = TreasuryDialog.Account(null, MoneyAccountKind.CASH, "Caja general") },
                            onBanks = onNavigateToBankAccounts
                        )
                    }
                    return@LazyColumn
                }
                if (state.accounts.isNotEmpty()) item { TotalsCard(state) }
                if (state.accounts.none { it.account.kind == MoneyAccountKind.CASH }) {
                    item {
                        OutlinedButton(
                            onClick = { dialog = TreasuryDialog.Account(null, MoneyAccountKind.CASH, "Caja general") },
                            modifier = Modifier.fillMaxWidth()
                        ) { Text("Agregar caja general") }
                    }
                }
                items(state.activeAccounts, key = { it.account.id }) { a ->
                    AccountCard(a, onClick = { dialog = TreasuryDialog.AccountMenu(a) })
                }
                items(state.banksWithoutOpening, key = { "open_" + it.id }) { b ->
                    NeedsOpeningCard(b, onClick = { dialog = TreasuryDialog.OpenBank(b) })
                }
                if (state.gaps.isNotEmpty()) {
                    item { SectionTitle("Por resolver") }
                    items(state.gaps, key = { "gap_" + it.title }) { g -> GapCard(g) }
                }
                if (state.fixedPayables.isNotEmpty()) {
                    val today = Clock.System.now().toLocalDateTime(TimeZone.currentSystemDefault()).date
                    item { SectionTitle("Por pagar · Q${state.payablesTotal.fmtMoney()}") }
                    items(state.fixedPayables, key = { "pagar_" + it.expenseId }) { p ->
                        PayableCard(p, p.isOverdue(today), onPay = { dialog = TreasuryDialog.PayFixed(p) })
                    }
                }
                if (state.pendingPickups.isNotEmpty()) {
                    item { SectionTitle("En camino · Q${state.pendingTotal.fmtMoney()}") }
                    items(state.pendingPickups, key = { it.key }) { p ->
                        PickupCard(p, onReceive = { dialog = TreasuryDialog.Pickup(p) })
                    }
                }
                item {
                    SalaryCard(
                        state = state,
                        onEdit = { dialog = TreasuryDialog.Salary },
                        onPay = { dialog = TreasuryDialog.PaySalary },
                        onAdminAccount = { dialog = TreasuryDialog.AdminAccount }
                    )
                }
                item {
                    SectionTitle("Anotar")
                    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf(
                            TreasuryMovementType.OWNER_DRAW,
                            TreasuryMovementType.OWNER_CONTRIBUTION,
                            TreasuryMovementType.BANK_FEE,
                            TreasuryMovementType.OTHER_IN,
                            TreasuryMovementType.OTHER_OUT
                        ).forEach { type ->
                            OutlinedButton(onClick = { dialog = TreasuryDialog.Simple(type) }) {
                                Text(TreasuryMovementType.label(type))
                            }
                        }
                        OutlinedButton(
                            onClick = { dialog = TreasuryDialog.Transfer },
                            enabled = state.activeAccounts.size >= 2
                        ) { Text("Traslado entre cuentas") }
                    }
                }
                item {
                    SectionTitle("Movimientos")
                    Text(
                        "Todo lo que entró y salió de la caja general y los bancos, como el estado de cuenta " +
                            "del banco. \"Quedó\" es el saldo después de cada renglón.",
                        color = BrandColors.MutedSlate, style = MaterialTheme.typography.bodySmall
                    )
                }
                // Se queda clavado arriba al bajar por la lista; sube con ella al volver arriba.
                stickyHeader(key = "st_toolbar") {
                    StatementToolbar(
                        month = shownMonth,
                        canGoBack = shownMonth > firstMonth,
                        canGoForward = shownMonth < thisMonth,
                        onMonth = { monthYear = it.year; monthNumber = it.month },
                        query = query,
                        onQuery = { query = it },
                        accounts = state.activeAccounts,
                        selectedAccount = accountFilter,
                        onAccount = { statementAccount = it },
                        shown = statement
                    )
                }
                if (statement.days.isEmpty()) {
                    item {
                        Text(
                            if (query.isNotBlank()) "Nada en ${shownMonth.label().lowercase()} coincide con \"$query\"."
                            else "No hay movimientos en ${shownMonth.label().lowercase()}.",
                            color = BrandColors.MutedSlate
                        )
                    }
                }
                statementItems(
                    statement = statement,
                    isWide = isWide,
                    showAccount = accountFilter == null && state.activeAccounts.size > 1,
                    accountName = state::accountName,
                    onOpen = { e ->
                        dialog = if (e.isGroup) TreasuryDialog.CardCharge(e) else TreasuryDialog.Movement(e.main)
                    },
                    onDaySummary = { day -> dialog = TreasuryDialog.DaySummary(day.date) }
                )
                item { Spacer(Modifier.height(24.dp)) }
            }
            }
        }
        LoadingOverlay(visible = state.isSaving, message = "Guardando…")
    }

    val u = user ?: return
    when (val d = dialog) {
        null -> Unit
        is TreasuryDialog.Account -> AccountDialog(d, onDismiss = { dialog = null }, onSave = viewModel::saveAccount)
        is TreasuryDialog.AccountMenu -> AlertDialog(
            onDismissRequest = { dialog = null },
            title = { Text(d.account.name) },
            text = { Text("Saldo en el sistema: Q${d.account.balance.fmtMoney()}") },
            confirmButton = {
                TextButton(onClick = { dialog = TreasuryDialog.Count(d.account.account.id) }) { Text("Contar (arqueo)") }
            },
            dismissButton = {
                TextButton(onClick = {
                    val a = d.account.account
                    dialog = TreasuryDialog.Account(a, a.kind, a.name)
                }) { Text("Editar") }
            }
        )
        is TreasuryDialog.Simple -> AmountDialog(
            title = TreasuryMovementType.label(d.type),
            hint = simpleHint(d.type),
            accounts = state.activeAccounts,
            defaultAccountId = defaultAccountFor(d.type, state),
            onDismiss = { dialog = null },
            onSave = { accountId, amount, date, note -> viewModel.addSimpleMovement(u, d.type, accountId, amount, date, note) }
        )
        TreasuryDialog.Transfer -> TransferDialog(state.activeAccounts, onDismiss = { dialog = null }) { from, to, amount, date, note ->
            viewModel.transfer(u, from, to, amount, date, note)
        }
        is TreasuryDialog.Count -> {
            val a = state.accounts.first { it.account.id == d.accountId }
            CountDialog(a, onDismiss = { dialog = null }) { counted, note ->
                viewModel.recordCount(u, a.account.id, counted, Clock.System.now().toEpochMilliseconds(), note)
            }
        }
        is TreasuryDialog.Pickup -> PickupDialog(d.pickup, state.activeAccounts, onDismiss = { dialog = null }) { accountId, amount, note ->
            viewModel.receivePickup(u, d.pickup, accountId, amount, note)
        }
        TreasuryDialog.Salary -> SalaryDialog(state.settings.ownerSalary, onDismiss = { dialog = null }, onSave = viewModel::saveOwnerSalary)
        TreasuryDialog.PaySalary -> AmountDialog(
            title = "Pagar sueldo de ${formatPeriodLabel(TreasuryViewModel.currentPeriod()).lowercase()}",
            hint = "Sale de la cuenta y cuenta como gasto general del mes." +
                (state.adminAccount?.balance?.takeIf { it > 0.004 }?.let {
                    " Se descuentan hasta Q${it.fmtMoney()} a cuenta del administrador (sale el resto)."
                } ?: ""),
            accounts = state.activeAccounts,
            defaultAccountId = state.activeAccounts.firstOrNull { it.account.kind == MoneyAccountKind.CASH }?.account?.id,
            initialAmount = state.settings.ownerSalary,
            showDate = false,
            onDismiss = { dialog = null },
            onSave = { accountId, amount, _, _ -> viewModel.payOwnerSalary(u, accountId, amount) }
        )
        is TreasuryDialog.Movement -> MovementDialog(d.movement, state, onDismiss = { dialog = null }) {
            viewModel.deleteMovement(d.movement)
        }
        TreasuryDialog.AdminAccount -> AdminAccountDialog(state.adminAccount, onDismiss = { dialog = null })
        is TreasuryDialog.DaySummary -> {
            // Todas las cuentas aunque el estado de cuenta esté filtrado: el cuadre es del día entero.
            val summary = remember(state.movements, d.date) {
                com.bakery.erp.domain.treasuryDaySummary(state.movements, d.date, TimeZone.currentSystemDefault())
            }
            DaySummaryDialog(summary, state::accountName, onDismiss = { dialog = null })
        }
        is TreasuryDialog.CardCharge -> CardChargeDialog(d.entry, state.accountName(d.entry.accountId), onDismiss = { dialog = null })
        is TreasuryDialog.PayFixed -> PayFixedDialog(d.payable, state.activeAccounts, onDismiss = { dialog = null }) { accountId, amount ->
            viewModel.payFixed(d.payable, accountId, amount)
        }
        is TreasuryDialog.OpenBank -> OpenBankDialog(d.bank, onDismiss = { dialog = null }) { amount ->
            viewModel.openBankAccount(d.bank, amount)
        }
    }
}

private fun simpleHint(type: String) = when (type) {
    TreasuryMovementType.OWNER_DRAW -> "Lo que sacas además de tu sueldo. No baja la ganancia: es repartirla."
    TreasuryMovementType.OWNER_CONTRIBUTION -> "Dinero tuyo que pones en el negocio. No es venta."
    TreasuryMovementType.BANK_FEE -> "Cargos de la cuenta: manejo de cuenta, chequera, estado de cuenta. Baja el banco y " +
        "cuenta como gasto general del mes. La comisión del POS no va aquí: se descuenta sola."
    TreasuryMovementType.OTHER_IN -> "Dinero que entró y no es venta ni aporte."
    else -> "Dinero que salió y NO es gasto (un préstamo, dinero que pasaste a una cuenta fuera del sistema). " +
        "Solo baja el saldo: no cuenta en la ganancia. Un gasto o una compra se anotan en \"Anotar gasto\"."
}

private fun automaticSource(type: String) = when (type) {
    TreasuryMovementType.DRAWER_PICKUP -> "el cierre de caja"
    TreasuryMovementType.CARD_SALES, TreasuryMovementType.TRANSFER_SALES -> "las ventas del turno"
    TreasuryMovementType.POS_COMMISSION, TreasuryMovementType.POS_COMMISSION_VAT,
    TreasuryMovementType.POS_TAX_RETENTION, TreasuryMovementType.POS_RENT -> "la terminal POS (Cuentas bancarias)"
    TreasuryMovementType.BANK_DEPOSIT -> "el depósito de la caja"
    TreasuryMovementType.PURCHASE_PAYMENT -> "la compra en Compras"
    TreasuryMovementType.EXPENSE_PAYMENT -> "el gasto en Gastos"
    TreasuryMovementType.PAYROLL_PAYMENT -> "la planilla (Planilla del mes)"
    else -> "otro documento"
}

private fun defaultAccountFor(type: String, state: TreasuryUiState): String? {
    val kind = if (type == TreasuryMovementType.BANK_FEE) MoneyAccountKind.BANK else MoneyAccountKind.CASH
    return (state.activeAccounts.firstOrNull { it.account.kind == kind } ?: state.activeAccounts.firstOrNull())?.account?.id
}

// ── Piezas ──────────────────────────────────────────────────────────────────

@Composable
private fun SectionTitle(text: String) {
    Text(
        text,
        style = MaterialTheme.typography.titleSmall,
        color = BrandColors.Primary,
        fontWeight = FontWeight.Bold,
        modifier = Modifier.padding(top = 8.dp, bottom = 4.dp)
    )
}

@Composable
private fun EmptyStart(onAddCash: () -> Unit, onBanks: () -> Unit) {
    Card(colors = CardDefaults.cardColors(containerColor = Color.White)) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text("Empieza anotando cuánto hay hoy", style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold)
            Text(
                "Cuenta la caja general y revisa el saldo de cada banco. Esos montos son el punto de " +
                    "partida: desde ahí el sistema suma y resta solo.",
                color = BrandColors.MutedSlate
            )
            Button(onClick = onAddCash, modifier = Modifier.fillMaxWidth()) {
                Text("Agregar caja general")
            }
            OutlinedButton(onClick = onBanks, modifier = Modifier.fillMaxWidth()) {
                Text("Agregar cuentas de banco")
            }
        }
    }
}

@Composable
private fun NeedsOpeningCard(bank: BankAccount, onClick: () -> Unit) {
    Card(
        modifier = Modifier.fillMaxWidth().clickable(onClick = onClick),
        colors = CardDefaults.cardColors(containerColor = BrandColors.AccentSoft)
    ) {
        Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Default.AccountBalance, null, tint = BrandColors.Primary, modifier = Modifier.size(28.dp))
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(bank.label, fontWeight = FontWeight.SemiBold, color = BrandColors.TextSlate)
                Text("Falta el saldo de inicio: toca para escribir lo que dice la app del banco.",
                    color = BrandColors.MutedSlate, style = MaterialTheme.typography.bodySmall)
            }
        }
    }
}

@Composable
private fun GapCard(g: TreasuryGap) {
    Card(colors = CardDefaults.cardColors(containerColor = BrandColors.AccentSoft)) {
        Row(Modifier.fillMaxWidth().padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(g.title, fontWeight = FontWeight.SemiBold, color = BrandColors.TextSlate)
                Text(g.detail, color = BrandColors.MutedSlate, style = MaterialTheme.typography.bodySmall)
            }
            Spacer(Modifier.width(8.dp))
            Text("Q${g.amount.fmtMoney()}", fontWeight = FontWeight.Bold, color = BrandColors.Primary)
        }
    }
}

@Composable
private fun OpenBankDialog(bank: BankAccount, onDismiss: () -> Unit, onSave: (Double) -> Unit) {
    var text by rememberSaveable { mutableStateOf("") }
    val amount = parseAmount(text)
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(bank.label) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("Escribe el saldo que muestra la app del banco ahora. Desde este momento el sistema suma y resta solo.",
                    color = BrandColors.MutedSlate, style = MaterialTheme.typography.bodySmall)
                AmountField(text, { text = it }, label = "Saldo hoy en el banco (Q)")
            }
        },
        confirmButton = { Button(enabled = amount != null, onClick = { onSave(amount!!) }) { Text("Guardar") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancelar") } }
    )
}

@Composable
private fun TotalsCard(state: TreasuryUiState) {
    Card(colors = CardDefaults.cardColors(containerColor = BrandColors.Primary)) {
        Column(Modifier.fillMaxWidth().padding(16.dp)) {
            Text("Dinero del negocio", color = Color.White.copy(alpha = 0.85f))
            Text("Q${state.total.fmtMoney()}", color = Color.White, style = MaterialTheme.typography.headlineMedium, fontWeight = FontWeight.Bold)
            Spacer(Modifier.height(6.dp))
            Text(
                "Efectivo Q${state.cashTotal.fmtMoney()} · Bancos Q${state.bankTotal.fmtMoney()}",
                color = Color.White.copy(alpha = 0.9f)
            )
            if (state.pendingTotal > 0) {
                Text("En camino Q${state.pendingTotal.fmtMoney()} (todavía no suma)", color = Color.White.copy(alpha = 0.9f))
            }
            Text("Sin contar lo que hay en las gavetas.", color = Color.White.copy(alpha = 0.75f), style = MaterialTheme.typography.bodySmall)
        }
    }
}

@Composable
private fun AccountCard(a: AccountWithBalance, onClick: () -> Unit) {
    Card(
        modifier = Modifier.fillMaxWidth().clickable(onClick = onClick),
        colors = CardDefaults.cardColors(containerColor = Color.White)
    ) {
        Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(
                if (a.account.kind == MoneyAccountKind.BANK) Icons.Default.AccountBalance else Icons.Default.Payments,
                null, tint = BrandColors.Primary, modifier = Modifier.size(28.dp)
            )
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(a.name, fontWeight = FontWeight.SemiBold, color = BrandColors.TextSlate)
                Text("Desde ${dateLabel(a.account.openingDate)} · apertura Q${a.account.openingBalance.fmtMoney()}",
                    color = BrandColors.MutedSlate, style = MaterialTheme.typography.bodySmall)
            }
            Text(
                "Q${a.balance.fmtMoney()}",
                fontWeight = FontWeight.Bold,
                color = if (a.balance < 0) BrandColors.Danger else BrandColors.TextSlate
            )
        }
    }
}

@Composable
private fun PayableCard(p: com.bakery.erp.model.FixedPayable, overdue: Boolean, onPay: () -> Unit) {
    Card(colors = CardDefaults.cardColors(containerColor = Color.White)) {
        Row(Modifier.fillMaxWidth().padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(p.name, fontWeight = FontWeight.SemiBold, color = BrandColors.TextSlate)
                val month = formatPeriodLabel(p.period).lowercase()
                Text(
                    listOfNotNull(
                        p.where.takeIf { it.isNotBlank() },
                        p.dueDate?.let { "vence el ${it.dayOfMonth} ${MONTHS[it.monthNumber - 1]}" } ?: month
                    ).joinToString(" · "),
                    color = BrandColors.MutedSlate, style = MaterialTheme.typography.bodySmall
                )
                Text("Q${p.amount.fmtMoney()}", fontWeight = FontWeight.Bold, color = BrandColors.Primary)
                if (overdue) BrandChip("Vencido", ChipTone.DANGER)
            }
            Button(onClick = onPay) { Text("Pagar") }
        }
    }
}

@Composable
private fun PayFixedDialog(
    p: com.bakery.erp.model.FixedPayable,
    accounts: List<AccountWithBalance>,
    onDismiss: () -> Unit,
    onSave: (accountId: String, amount: Double) -> Unit
) {
    var accountId by rememberSaveable {
        mutableStateOf(accounts.firstOrNull { it.account.kind == MoneyAccountKind.CASH }?.account?.id ?: accounts.firstOrNull()?.account?.id)
    }
    // Pagado antes de que la tesorería contara (o por fuera): se marca sin mover dinero.
    var alreadyPaid by rememberSaveable { mutableStateOf(false) }
    var amountText by rememberSaveable { mutableStateOf(p.amount.fmtMoney().replace(",", "")) }
    val amount = parseAmount(amountText)
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Pagar ${p.name}") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    "Costo fijo de ${formatPeriodLabel(p.period).lowercase()}. Si el recibo vino distinto (la luz), " +
                        "escribe lo que pagaste: así queda el gasto del mes.",
                    color = BrandColors.MutedSlate, style = MaterialTheme.typography.bodySmall
                )
                AmountField(amountText, { amountText = it }, label = "Lo que pagaste (Q)")
                if (!alreadyPaid) AccountPicker(accounts, accountId, { accountId = it }, label = "Sale de")
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Checkbox(checked = alreadyPaid, onCheckedChange = { alreadyPaid = it })
                    Text("Ya estaba pagado (no mover dinero)", style = MaterialTheme.typography.bodyMedium)
                }
            }
        },
        confirmButton = {
            Button(
                enabled = amount != null && amount > 0 && (alreadyPaid || accountId != null),
                onClick = { onSave(if (alreadyPaid) "" else accountId.orEmpty(), amount!!) }
            ) { Text("Pagar") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancelar") } }
    )
}

@Composable
private fun PickupCard(p: PendingPickup, onReceive: () -> Unit) {
    Card(colors = CardDefaults.cardColors(containerColor = BrandColors.AccentSoft)) {
        Row(Modifier.fillMaxWidth().padding(12.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(p.label, fontWeight = FontWeight.SemiBold, color = BrandColors.TextSlate)
                Text((if (p.isMidShift) "Retiro a medio turno " else "Cerró ") +
                    "${dateTimeLabel(p.closedAt)}${if (p.closedByName.isNotBlank()) " · ${p.closedByName}" else ""}",
                    color = BrandColors.MutedSlate, style = MaterialTheme.typography.bodySmall)
                Text("Q${p.amount.fmtMoney()}", fontWeight = FontWeight.Bold, color = BrandColors.Primary)
            }
            Button(onClick = onReceive) { Text("Recibí") }
        }
    }
}

@Composable
private fun SalaryCard(state: TreasuryUiState, onEdit: () -> Unit, onPay: () -> Unit, onAdminAccount: () -> Unit) {
    val month = formatPeriodLabel(TreasuryViewModel.currentPeriod()).substringBefore(' ').lowercase()
    Card(colors = CardDefaults.cardColors(containerColor = Color.White)) {
        Column(Modifier.fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Column(Modifier.weight(1f)) {
                    Text("Mi sueldo", fontWeight = FontWeight.SemiBold, color = BrandColors.TextSlate)
                    Text(
                        if (state.settings.ownerSalary > 0) "Q${state.settings.ownerSalary.fmtMoney()} al mes" else "Sin definir",
                        color = BrandColors.MutedSlate
                    )
                }
                TextButton(onClick = onEdit) { Text("Cambiar") }
            }
            val paid = state.salaryPaidThisMonth
            if (paid != null) {
                BrandChip(
                    "Pagado el ${dateLabel(paid.date)} · Q${abs(paid.amount).fmtMoney()}" +
                        if (paid.adminAccountDeducted > 0.004) " (− Q${paid.adminAccountDeducted.fmtMoney()} a cuenta)" else "",
                    ChipTone.SUCCESS
                )
            } else {
                Button(onClick = onPay, enabled = state.activeAccounts.isNotEmpty(), modifier = Modifier.fillMaxWidth()) {
                    Text("Pagar sueldo de $month")
                }
            }
            val admin = state.adminAccount
            if (admin != null && admin.charges.isNotEmpty()) {
                Row(
                    Modifier.fillMaxWidth().clickable(onClick = onAdminAccount).padding(vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(Modifier.weight(1f)) {
                        Text("A cuenta del administrador", fontWeight = FontWeight.Medium, color = BrandColors.TextSlate)
                        Text(
                            if (admin.balance > 0.004)
                                "Q${admin.balance.fmtMoney()} pendiente · se descuenta del próximo sueldo"
                            else "Al día: todo se descontó del sueldo",
                            color = BrandColors.MutedSlate, style = MaterialTheme.typography.bodySmall
                        )
                    }
                    TextButton(onClick = onAdminAccount) { Text("Ver") }
                }
            }
            Text(
                "Lo que saques además de tu sueldo anótalo como \"Retiro del dueño\".",
                color = BrandColors.MutedSlate, style = MaterialTheme.typography.bodySmall
            )
        }
    }
}

/**
 * Lo que se llevaron los dueños desde "Sacar de estantería", a costo. El saldo es cargos − lo
 * descontado en sueldos (ver [com.bakery.erp.model.adminAccountStatus]).
 */
@Composable
private fun AdminAccountDialog(status: com.bakery.erp.model.AdminAccountStatus?, onDismiss: () -> Unit) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("A cuenta del administrador") },
        text = {
            Column(
                Modifier.heightIn(max = 480.dp).verticalScroll(rememberScrollState()),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                if (status == null) {
                    Text("Leyendo…", color = BrandColors.MutedSlate)
                    return@Column
                }
                Text(
                    "Cargado Q${status.charged.fmtMoney()} · descontado Q${status.deducted.fmtMoney()} · " +
                        "pendiente Q${status.balance.fmtMoney()}",
                    fontWeight = FontWeight.SemiBold, color = BrandColors.TextSlate
                )
                status.charges.forEach { r ->
                    Column {
                        Text(
                            r.lines.joinToString { "${it.quantity.fmtTrim()} ${it.productName}" },
                            fontWeight = FontWeight.Medium, color = BrandColors.TextSlate
                        )
                        Text(
                            "${dateLabel(r.createdAt)} · ${r.branchName} · entregó ${r.createdByUserName} · Q${r.chargeAmount.fmtMoney()} a costo",
                            color = BrandColors.MutedSlate, style = MaterialTheme.typography.bodySmall
                        )
                    }
                    HorizontalDivider(color = BrandColors.ChartTrack)
                }
            }
        },
        confirmButton = { TextButton(onClick = onDismiss) { Text("Cerrar") } }
    )
}

// ── Diálogos ────────────────────────────────────────────────────────────────

private fun parseAmount(text: String): Double? = text.toDecimalOrNull()

@Composable
private fun AmountField(value: String, onChange: (String) -> Unit, label: String = "Monto (Q)") {
    OutlinedTextField(
        value = value,
        onValueChange = { v -> onChange(v.filter { it.isDigit() || it == '.' || it == ',' }) },
        label = { Text(label) },
        singleLine = true,
        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
        modifier = Modifier.fillMaxWidth()
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun AccountPicker(accounts: List<AccountWithBalance>, selected: String?, onSelect: (String) -> Unit, label: String = "Cuenta") {
    Text(label, style = MaterialTheme.typography.labelMedium, color = BrandColors.MutedSlate)
    FlowRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        accounts.forEach { a ->
            FilterChip(selected = a.account.id == selected, onClick = { onSelect(a.account.id) }, label = { Text(a.name) })
        }
    }
}

/** Hoy o ayer: lo de días anteriores casi siempre es "se me olvidó anotarlo anoche". */
@Composable
private fun DayPicker(daysAgo: Int, onChange: (Int) -> Unit) {
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        listOf(0 to "Hoy", 1 to "Ayer", 2 to "Anteayer").forEach { (d, label) ->
            FilterChip(selected = daysAgo == d, onClick = { onChange(d) }, label = { Text(label) })
        }
    }
}

private fun dateForDaysAgo(daysAgo: Int): Long {
    val now = Clock.System.now().toEpochMilliseconds()
    return now - daysAgo * 86_400_000L
}

@Composable
private fun AccountDialog(d: TreasuryDialog.Account, onDismiss: () -> Unit, onSave: (MoneyAccount) -> Unit) {
    val existing = d.existing
    var name by rememberSaveable { mutableStateOf(d.name) }
    val kind = d.kind
    var opening by rememberSaveable { mutableStateOf(existing?.openingBalance?.takeIf { it != 0.0 }?.fmtMoney()?.replace(",", "") ?: "") }
    var active by rememberSaveable { mutableStateOf(existing?.active ?: true) }
    val amount = parseAmount(opening)
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (existing == null) "Nueva cuenta" else "Editar cuenta") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                // Los bancos nacen en Cuentas bancarias (banco y número); aquí solo su saldo.
                if (kind == MoneyAccountKind.BANK) {
                    Text("El banco y el número se cambian en Cuentas bancarias.", color = BrandColors.MutedSlate,
                        style = MaterialTheme.typography.bodySmall)
                } else {
                    OutlinedTextField(
                        value = name, onValueChange = { name = it }, singleLine = true,
                        label = { Text("Nombre (Caja general, caja fuerte…)") },
                        modifier = Modifier.fillMaxWidth()
                    )
                }
                AmountField(opening, { opening = it }, label = if (kind == MoneyAccountKind.BANK) "Saldo hoy en el banco (Q)" else "Lo que contaste hoy (Q)")
                Text(
                    if (existing == null) "Cuenta desde este momento: lo de antes queda dentro de este saldo. Lo que recibas después (retiros de caja, pagos) se anota aparte."
                    else "Cuenta desde ${dateLabel(existing.openingDate)}. Cambiar el saldo de apertura mueve el saldo de hoy en lo mismo.",
                    color = BrandColors.MutedSlate, style = MaterialTheme.typography.bodySmall
                )
                if (existing != null) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        FilterChip(selected = !active, onClick = { active = !active }, label = { Text("Ya no se usa (archivar)") })
                    }
                }
            }
        },
        confirmButton = {
            Button(
                enabled = name.isNotBlank() && amount != null,
                onClick = {
                    onSave(
                        (existing ?: MoneyAccount(openingDate = Clock.System.now().toEpochMilliseconds())).copy(
                            name = name.trim(), kind = kind, openingBalance = amount ?: 0.0, active = active
                        )
                    )
                }
            ) { Text("Guardar") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancelar") } }
    )
}

@Composable
private fun AmountDialog(
    title: String,
    hint: String,
    accounts: List<AccountWithBalance>,
    defaultAccountId: String?,
    initialAmount: Double = 0.0,
    showDate: Boolean = true,
    onDismiss: () -> Unit,
    onSave: (accountId: String, amount: Double, date: Long, note: String) -> Unit
) {
    var accountId by rememberSaveable { mutableStateOf(defaultAccountId) }
    var amountText by rememberSaveable { mutableStateOf(initialAmount.takeIf { it > 0 }?.fmtMoney()?.replace(",", "") ?: "") }
    var note by rememberSaveable { mutableStateOf("") }
    var daysAgo by rememberSaveable { mutableStateOf(0) }
    val amount = parseAmount(amountText)
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(title) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(hint, color = BrandColors.MutedSlate, style = MaterialTheme.typography.bodySmall)
                AccountPicker(accounts, accountId, { accountId = it })
                AmountField(amountText, { amountText = it })
                if (showDate) DayPicker(daysAgo) { daysAgo = it }
                OutlinedTextField(value = note, onValueChange = { note = it }, label = { Text("Nota (opcional)") }, modifier = Modifier.fillMaxWidth())
            }
        },
        confirmButton = {
            Button(
                enabled = accountId != null && amount != null && amount > 0,
                onClick = { onSave(accountId!!, amount!!, dateForDaysAgo(daysAgo), note) }
            ) { Text("Guardar") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancelar") } }
    )
}

@Composable
private fun TransferDialog(
    accounts: List<AccountWithBalance>,
    onDismiss: () -> Unit,
    onSave: (from: String, to: String, amount: Double, date: Long, note: String) -> Unit
) {
    var from by rememberSaveable { mutableStateOf<String?>(null) }
    var to by rememberSaveable { mutableStateOf<String?>(null) }
    var amountText by rememberSaveable { mutableStateOf("") }
    var note by rememberSaveable { mutableStateOf("") }
    var daysAgo by rememberSaveable { mutableStateOf(0) }
    val amount = parseAmount(amountText)
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Traslado entre cuentas") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("Sacaste del cajero, depositaste efectivo o pasaste de un banco a otro. No es gasto.",
                    color = BrandColors.MutedSlate, style = MaterialTheme.typography.bodySmall)
                AccountPicker(accounts, from, { from = it }, label = "Sale de")
                AccountPicker(accounts.filter { it.account.id != from }, to, { to = it }, label = "Entra a")
                AmountField(amountText, { amountText = it })
                DayPicker(daysAgo) { daysAgo = it }
                OutlinedTextField(value = note, onValueChange = { note = it }, label = { Text("Nota (opcional)") }, modifier = Modifier.fillMaxWidth())
            }
        },
        confirmButton = {
            Button(
                enabled = from != null && to != null && from != to && amount != null && amount > 0,
                onClick = { onSave(from!!, to!!, amount!!, dateForDaysAgo(daysAgo), note) }
            ) { Text("Guardar") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancelar") } }
    )
}

@Composable
private fun CountDialog(a: AccountWithBalance, onDismiss: () -> Unit, onSave: (counted: Double, note: String) -> Unit) {
    var countedText by rememberSaveable { mutableStateOf("") }
    var note by rememberSaveable { mutableStateOf("") }
    val counted = parseAmount(countedText)
    val diff = counted?.let { it - a.balance }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Arqueo · ${a.name}") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("El sistema dice Q${a.balance.fmtMoney()}. Escribe lo que hay de verdad.",
                    color = BrandColors.MutedSlate)
                AmountField(countedText, { countedText = it }, label = if (a.account.kind == MoneyAccountKind.BANK) "Saldo en la app del banco (Q)" else "Lo que contaste (Q)")
                if (diff != null) {
                    when {
                        abs(diff) < 0.01 -> BrandChip("Cuadra", ChipTone.SUCCESS)
                        diff > 0 -> BrandChip("Sobran Q${diff.fmtMoney()}", ChipTone.ATTENTION)
                        else -> BrandChip("Faltan Q${(-diff).fmtMoney()}", ChipTone.DANGER)
                    }
                    if (abs(diff) >= 0.01) {
                        Text("Casi siempre es algo que no se anotó (una compra, un retiro). Si lo encuentras, anótalo y vuelve a contar.",
                            color = BrandColors.MutedSlate, style = MaterialTheme.typography.bodySmall)
                    }
                }
                OutlinedTextField(value = note, onValueChange = { note = it }, label = { Text("Nota (opcional)") }, modifier = Modifier.fillMaxWidth())
            }
        },
        confirmButton = {
            Button(enabled = counted != null, onClick = { onSave(counted!!, note) }) { Text("Guardar arqueo") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancelar") } }
    )
}

@Composable
private fun PickupDialog(
    p: PendingPickup,
    accounts: List<AccountWithBalance>,
    onDismiss: () -> Unit,
    onSave: (accountId: String, amount: Double, note: String) -> Unit
) {
    var accountId by rememberSaveable {
        mutableStateOf(accounts.firstOrNull { it.account.kind == MoneyAccountKind.CASH }?.account?.id ?: accounts.firstOrNull()?.account?.id)
    }
    var amountText by rememberSaveable { mutableStateOf(p.amount.fmtMoney().replace(",", "")) }
    var note by rememberSaveable { mutableStateOf("") }
    val amount = parseAmount(amountText)
    val diff = amount?.let { it - p.amount }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Recibir retiro") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("${p.label}: la caja dijo que salieron Q${p.amount.fmtMoney()}.", color = BrandColors.MutedSlate)
                AccountPicker(accounts, accountId, { accountId = it }, label = "Lo guardas en")
                AmountField(amountText, { amountText = it }, label = "Lo que recibiste (Q)")
                if (diff != null && abs(diff) >= 0.01) {
                    BrandChip(
                        if (diff < 0) "Llegaron Q${(-diff).fmtMoney()} menos" else "Llegaron Q${diff.fmtMoney()} de más",
                        if (diff < 0) ChipTone.DANGER else ChipTone.ATTENTION
                    )
                    OutlinedTextField(value = note, onValueChange = { note = it }, label = { Text("¿Qué pasó?") }, modifier = Modifier.fillMaxWidth())
                }
            }
        },
        confirmButton = {
            Button(
                enabled = accountId != null && amount != null && amount >= 0 &&
                    (diff == null || abs(diff) < 0.01 || note.isNotBlank()),
                onClick = { onSave(accountId!!, amount!!, note) }
            ) { Text("Recibí") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancelar") } }
    )
}

@Composable
private fun SalaryDialog(current: Double, onDismiss: () -> Unit, onSave: (Double) -> Unit) {
    var text by rememberSaveable { mutableStateOf(current.takeIf { it > 0 }?.fmtMoney()?.replace(",", "") ?: "") }
    val amount = parseAmount(text)
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("Mi sueldo mensual") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("Es lo que te pagarías si fueras un empleado más. Si lo cambias, aplica desde el próximo pago.",
                    color = BrandColors.MutedSlate, style = MaterialTheme.typography.bodySmall)
                AmountField(text, { text = it })
                Text("No lo pongas también en Costos fijos: se contaría dos veces.",
                    color = BrandColors.MutedSlate, style = MaterialTheme.typography.bodySmall)
            }
        },
        confirmButton = { Button(enabled = amount != null, onClick = { onSave(amount!!) }) { Text("Guardar") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancelar") } }
    )
}

@Composable
private fun MovementDialog(m: TreasuryMovement, state: TreasuryUiState, onDismiss: () -> Unit, onDelete: () -> Unit) {
    var confirming by remember { mutableStateOf(false) }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = {
            Text(
                if (m.type == TreasuryMovementType.PURCHASE_PAYMENT && m.sourceLabel.isNotBlank()) "Pago a ${m.sourceLabel}"
                else TreasuryMovementType.label(m.type)
            )
        },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                Text("${if (m.amount >= 0) "Entró" else "Salió"} Q${abs(m.amount).fmtMoney()} · ${state.accountName(m.accountId)}")
                Text(dateTimeLabel(m.date), color = BrandColors.MutedSlate)
                if (m.counterpartAccountId.isNotEmpty()) {
                    Text("${if (m.amount < 0) "Hacia" else "Desde"} ${state.accountName(m.counterpartAccountId)}", color = BrandColors.MutedSlate)
                }
                if (m.type == TreasuryMovementType.COUNT_ADJUSTMENT) {
                    Text("Sistema Q${m.expectedAmount.fmtMoney()} · contado Q${m.countedAmount.fmtMoney()}", color = BrandColors.MutedSlate)
                }
                if (m.type == TreasuryMovementType.DRAWER_PICKUP && abs(m.amount - m.expectedAmount) >= 0.01) {
                    Text("La caja dijo Q${m.expectedAmount.fmtMoney()}", color = BrandColors.Danger)
                }
                if (m.sourceLabel.isNotBlank() && m.type != TreasuryMovementType.PURCHASE_PAYMENT)
                    Text(m.sourceLabel, color = BrandColors.MutedSlate)
                if (m.description.isNotBlank()) Text(m.description)
                if (m.isAutomatic) Text(
                    "Automático: sale de ${automaticSource(m.type)}. Si está mal, se corrige allá y aquí se recalcula solo.",
                    color = BrandColors.MutedSlate, style = MaterialTheme.typography.bodySmall
                )
                if (m.createdByUserName.isNotBlank()) Text("Anotó ${m.createdByUserName}", color = BrandColors.MutedSlate, style = MaterialTheme.typography.bodySmall)
                if (confirming) {
                    Text(
                        when (m.type) {
                            TreasuryMovementType.TRANSFER -> "Se borran los dos lados del traslado."
                            TreasuryMovementType.OWNER_SALARY -> "Se borra también el gasto del sueldo del mes."
                            TreasuryMovementType.BANK_FEE -> "Se borra también su gasto del mes."
                            TreasuryMovementType.DRAWER_PICKUP -> "El retiro vuelve a quedar \"en camino\"."
                            else -> "El saldo de la cuenta se recalcula."
                        },
                        color = BrandColors.Danger
                    )
                }
            }
        },
        confirmButton = {
            if (confirming) Button(onClick = onDelete) { Text("Sí, borrar") }
            else TextButton(onClick = onDismiss) { Text("Cerrar") }
        },
        dismissButton = {
            // Los automáticos salen de su documento (la compra, el depósito, la caja): se
            // corrigen allá y aquí se recalculan solos.
            if (m.isAutomatic) Unit
            else if (confirming) TextButton(onClick = { confirming = false }) { Text("No") }
            else TextButton(onClick = { confirming = true }) { Text("Borrar", color = BrandColors.Danger) }
        }
    )
}

// ── Fechas ──────────────────────────────────────────────────────────────────

private val MONTHS = listOf("ene", "feb", "mar", "abr", "may", "jun", "jul", "ago", "sep", "oct", "nov", "dic")

private fun dateLabel(millis: Long): String {
    if (millis <= 0) return "—"
    val d = Instant.fromEpochMilliseconds(millis).toLocalDateTime(TimeZone.currentSystemDefault())
    return "${d.dayOfMonth} ${MONTHS[d.monthNumber - 1]}"
}

private fun dateTimeLabel(millis: Long): String {
    if (millis <= 0) return "—"
    val d = Instant.fromEpochMilliseconds(millis).toLocalDateTime(TimeZone.currentSystemDefault())
    return "${d.dayOfMonth} ${MONTHS[d.monthNumber - 1]} ${d.hour}:${d.minute.toString().padStart(2, '0')}"
}

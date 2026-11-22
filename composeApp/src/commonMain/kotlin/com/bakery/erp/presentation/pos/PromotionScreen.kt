package com.bakery.erp.presentation.pos

import com.bakery.erp.util.toDecimalOrNull
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ExperimentalLayoutApi
import androidx.compose.foundation.layout.FlowRow
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.imePadding
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.ExtendedFloatingActionButton
import androidx.compose.material3.FilterChip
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
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextDecoration
import androidx.compose.ui.unit.dp
import com.bakery.erp.model.Product
import com.bakery.erp.model.Promotion
import com.bakery.erp.model.PromotionKind
import com.bakery.erp.model.PromotionStatus
import com.bakery.erp.model.discountGiven
import com.bakery.erp.model.priceFor
import com.bakery.erp.model.remainingUnits
import com.bakery.erp.model.roundPromo
import com.bakery.erp.model.statusAt
import com.bakery.erp.presentation.auth.AuthViewModel
import com.bakery.erp.presentation.transfers.ChipRow
import com.bakery.erp.ui.AdaptiveContainer
import com.bakery.erp.ui.BrandTopAppBar
import com.bakery.erp.ui.theme.BrandChip
import com.bakery.erp.ui.theme.BrandColors
import com.bakery.erp.ui.theme.ChipTone
import com.bakery.erp.util.fmt
import com.bakery.erp.util.fmtMoney
import kotlin.time.Clock
import kotlinx.datetime.DatePeriod
import kotlinx.datetime.LocalDate
import kotlinx.datetime.TimeZone
import kotlinx.datetime.plus
import kotlinx.datetime.toLocalDateTime

/**
 * Ofertas de una sucursal: lista (activas, programadas, terminadas) y el formulario. La caja
 * aplica la oferta sola; aquí solo se crea y se termina. Ver `model/Promotion.kt`.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PromotionScreen(
    initialBranchId: String?,
    onNavigateBack: () -> Unit,
    authViewModel: AuthViewModel,
    viewModel: PromotionViewModel
) {
    val state by viewModel.uiState.collectAsState()
    val authState by authViewModel.uiState.collectAsState()
    val user = authState.user
    val companyId = user?.orgId.orEmpty()
    val snackbar = remember { SnackbarHostState() }
    var branchId by rememberSaveable { mutableStateOf(initialBranchId.orEmpty()) }
    var showForm by rememberSaveable { mutableStateOf(false) }
    var toEnd by remember { mutableStateOf<Promotion?>(null) }

    LaunchedEffect(companyId, user?.id) { if (companyId.isNotEmpty() && user != null) viewModel.load(companyId, user) }
    // Con una sola sucursal (la encargada) no hay nada que elegir.
    LaunchedEffect(state.branches) {
        if (branchId.isEmpty() || state.branches.none { it.id == branchId }) {
            state.branches.firstOrNull()?.let { branchId = it.id }
        }
    }
    LaunchedEffect(companyId, branchId) { if (companyId.isNotEmpty()) viewModel.observe(companyId, branchId) }
    LaunchedEffect(state.saved) { if (state.saved) { showForm = false; viewModel.clearSaved() } }
    LaunchedEffect(state.notice) { state.notice?.let { viewModel.clearNotice(); snackbar.showSnackbar(it) } }
    LaunchedEffect(state.error) { state.error?.let { viewModel.clearError(); snackbar.showSnackbar(it) } }

    val branch = state.branches.firstOrNull { it.id == branchId }
    val now = remember { Clock.System.now().toLocalDateTime(TimeZone.currentSystemDefault()) }
    val today = now.date
    val minute = now.hour * 60 + now.minute
    val weekday = now.dayOfWeek.ordinal + 1

    Scaffold(
        topBar = {
            BrandTopAppBar(
                title = { Text(if (showForm) "Nueva oferta" else "Ofertas", fontWeight = FontWeight.SemiBold) },
                navigationIcon = {
                    IconButton(onClick = { if (showForm) showForm = false else onNavigateBack() }) {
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
        floatingActionButton = {
            if (!showForm && branch != null) {
                ExtendedFloatingActionButton(
                    onClick = { showForm = true },
                    containerColor = BrandColors.Accent,
                    contentColor = BrandColors.OnAccent,
                    modifier = Modifier.navigationBarsPadding()
                ) {
                    Icon(Icons.Default.Add, null)
                    Spacer(Modifier.width(6.dp))
                    Text("Nueva oferta", fontWeight = FontWeight.SemiBold)
                }
            }
        },
        snackbarHost = { SnackbarHost(snackbar) },
        containerColor = BrandColors.Ivory
    ) { padding ->
        AdaptiveContainer(modifier = Modifier.padding(padding)) {
            if (showForm && branch != null && user != null) {
                PromotionForm(
                    branchName = branch.name,
                    products = state.products,
                    today = today,
                    canExceedCap = viewModel.canExceedCap(user),
                    isSaving = state.isSaving,
                    problemOf = { viewModel.problemOf(it, user) },
                    onSave = { draft -> viewModel.create(companyId, branch, draft, user) }
                )
                return@AdaptiveContainer
            }
            val sorted = remember(state.promotions, today) {
                val order = listOf(PromotionStatus.ACTIVE, PromotionStatus.SCHEDULED, PromotionStatus.SOLD_OUT, PromotionStatus.ENDED)
                state.promotions.sortedBy { order.indexOf(it.statusAt(today.toString(), weekday, minute)) }
            }
            LazyColumn(
                modifier = Modifier.fillMaxSize().padding(horizontal = 12.dp),
                verticalArrangement = Arrangement.spacedBy(8.dp)
            ) {
                if (state.branches.size > 1) item {
                    Box(Modifier.padding(top = 8.dp)) {
                        ChipRow {
                            state.branches.forEach { b ->
                                FilterChip(selected = branchId == b.id, onClick = { branchId = b.id }, label = { Text(b.name) })
                            }
                        }
                    }
                }
                item {
                    Text(
                        "La caja cobra el precio de oferta sola, mientras esté vigente y queden unidades. " +
                            "Cuando se acaba, vuelve al precio normal.",
                        style = MaterialTheme.typography.bodySmall,
                        color = BrandColors.MutedSlate,
                        modifier = Modifier.padding(top = 8.dp)
                    )
                }
                if (state.isLoading && state.promotions.isEmpty()) item {
                    Box(Modifier.fillMaxWidth().padding(32.dp)) { CircularProgressIndicator() }
                } else if (sorted.isEmpty()) item {
                    Text("No hay ofertas en esta sucursal.", color = BrandColors.MutedSlate, modifier = Modifier.padding(24.dp))
                }
                items(sorted, key = { it.id }) { p ->
                    PromotionCard(
                        p = p,
                        status = p.statusAt(today.toString(), weekday, minute),
                        onEnd = { toEnd = p }
                    )
                }
                item { Spacer(Modifier.height(88.dp)) }
            }
        }
    }

    toEnd?.let { p ->
        AlertDialog(
            onDismissRequest = { toEnd = null },
            title = { Text("¿Terminar la oferta?") },
            text = { Text("${p.productName} vuelve a su precio normal en todas las cajas desde ya.") },
            confirmButton = {
                TextButton(onClick = { toEnd = null; user?.let { viewModel.end(companyId, p, it) } }) {
                    Text("Terminar", fontWeight = FontWeight.SemiBold)
                }
            },
            dismissButton = { TextButton(onClick = { toEnd = null }) { Text("Cancelar") } }
        )
    }
}

private val WEEKDAY_LETTERS = listOf("L", "M", "M", "J", "V", "S", "D")

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun PromotionCard(p: Promotion, status: String, onEnd: () -> Unit) {
    val price = p.priceFor(p.regularPrice)
    Card(
        colors = CardDefaults.cardColors(containerColor = androidx.compose.ui.graphics.Color.White),
        shape = RoundedCornerShape(12.dp),
        elevation = CardDefaults.cardElevation(1.dp)
    ) {
        Column(Modifier.fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                Text(p.productName, fontWeight = FontWeight.SemiBold, color = BrandColors.TextSlate,
                    modifier = Modifier.weight(1f))
                BrandChip(
                    PromotionStatus.label(status),
                    when (status) {
                        PromotionStatus.ACTIVE -> ChipTone.SUCCESS
                        PromotionStatus.SCHEDULED -> ChipTone.INFO
                        PromotionStatus.SOLD_OUT -> ChipTone.ATTENTION
                        else -> ChipTone.NEUTRAL
                    }
                )
            }
            Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                Text("Q ${p.regularPrice.fmtMoney(2)}", style = MaterialTheme.typography.bodyMedium,
                    color = BrandColors.MutedSlate, textDecoration = TextDecoration.LineThrough)
                Spacer(Modifier.width(8.dp))
                Text("Q ${price.fmtMoney(2)}", style = MaterialTheme.typography.titleMedium,
                    fontWeight = FontWeight.Bold, color = BrandColors.Primary)
                Spacer(Modifier.width(8.dp))
                Text("${((1 - price / p.regularPrice) * 100).fmt(0)}% menos", style = MaterialTheme.typography.labelMedium,
                    color = BrandColors.AccentDeep)
            }
            Text(
                buildString {
                    append(if (p.startDate == p.endDate) "Solo el ${p.startDate}" else "Del ${p.startDate} al ${p.endDate}")
                    if (p.weekdays.isNotEmpty()) append(" · ${p.weekdays.joinToString(" ") { WEEKDAY_LETTERS[it - 1] }}")
                    when {
                        p.fromTime.isNotEmpty() && p.untilTime.isNotEmpty() -> append(" · de ${p.fromTime} a ${p.untilTime}")
                        p.fromTime.isNotEmpty() -> append(" · desde las ${p.fromTime}")
                        p.untilTime.isNotEmpty() -> append(" · hasta las ${p.untilTime}")
                    }
                },
                style = MaterialTheme.typography.bodySmall, color = BrandColors.TextSlate
            )
            Text(
                (p.quantityLimit?.let { "Vendidas ${p.soldUnits.fmt(0)} de ${it.fmt(0)} · quedan ${(p.remainingUnits ?: 0.0).fmt(0)}" }
                    ?: "Vendidas ${p.soldUnits.fmt(0)} · sin límite") +
                    (if (p.discountGiven > 0.004) " · se dejó de cobrar Q ${p.discountGiven.fmtMoney(2)}" else ""),
                style = MaterialTheme.typography.bodySmall, color = BrandColors.TextSlate
            )
            Text(
                "Por ${p.createdByUserName}" + (if (p.note.isNotEmpty()) " · ${p.note}" else "") +
                    (if (!p.active && p.endedByUserName.isNotEmpty()) " · la terminó ${p.endedByUserName}" else ""),
                style = MaterialTheme.typography.labelSmall, color = BrandColors.MutedSlate
            )
            if (status == PromotionStatus.ACTIVE || status == PromotionStatus.SCHEDULED) {
                OutlinedButton(onClick = onEnd) { Text("Terminar oferta") }
            }
        }
    }
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun PromotionForm(
    branchName: String,
    products: List<Product>,
    today: LocalDate,
    canExceedCap: Boolean,
    isSaving: Boolean,
    problemOf: (PromotionDraft) -> String?,
    onSave: (PromotionDraft) -> Unit
) {
    var query by rememberSaveable { mutableStateOf("") }
    var productId by rememberSaveable { mutableStateOf("") }
    var kind by rememberSaveable { mutableStateOf(PromotionKind.PRICE) }
    var valueText by rememberSaveable { mutableStateOf("") }
    var limitText by rememberSaveable { mutableStateOf("") }
    // Empieza: 0 hoy, 1 mañana. Dura: días contando el de inicio.
    var startOffset by rememberSaveable { mutableStateOf(0) }
    var durationDays by rememberSaveable { mutableStateOf(1) }
    var weekdaysText by rememberSaveable { mutableStateOf("") }
    var fromTime by rememberSaveable { mutableStateOf("") }
    var untilTime by rememberSaveable { mutableStateOf("") }
    var note by rememberSaveable { mutableStateOf("") }

    val product = products.firstOrNull { it.id == productId }
    val weekdays = weekdaysText.split(",").mapNotNull { it.toIntOrNull() }
    val start = today.plus(DatePeriod(days = startOffset))
    val end = start.plus(DatePeriod(days = durationDays - 1))
    val draft = product?.let {
        PromotionDraft(
            product = it, kind = kind, value = valueText.toDecimalOrNull() ?: 0.0,
            quantityLimit = limitText.toDecimalOrNull(), startDate = start.toString(), endDate = end.toString(),
            weekdays = weekdays, fromTime = fromTime, untilTime = untilTime, note = note
        )
    }
    val problem = if (draft == null) "Elige el producto." else problemOf(draft)

    LazyColumn(
        modifier = Modifier.fillMaxSize().imePadding().padding(horizontal = 12.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        item { Text("Sucursal: $branchName", style = MaterialTheme.typography.labelLarge, color = BrandColors.Primary,
            modifier = Modifier.padding(top = 8.dp)) }
        item { FormLabel("1. Producto") }
        if (product == null) {
            item {
                OutlinedTextField(value = query, onValueChange = { query = it }, singleLine = true,
                    label = { Text("Buscar producto") }, modifier = Modifier.fillMaxWidth())
            }
            val matches = products.filter { query.isNotBlank() && it.name.contains(query.trim(), ignoreCase = true) }.take(8)
            items(matches, key = { it.id }) { p ->
                Text("${p.name} · Q ${p.salePrice.fmtMoney(2)}",
                    modifier = Modifier.fillMaxWidth().clickable { productId = p.id; query = "" }.padding(vertical = 10.dp),
                    color = BrandColors.TextSlate)
            }
        } else item {
            Row(verticalAlignment = androidx.compose.ui.Alignment.CenterVertically) {
                Text("${product.name} · precio normal Q ${product.salePrice.fmtMoney(2)}",
                    fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                TextButton(onClick = { productId = "" }) { Text("Cambiar") }
            }
        }

        item { FormLabel("2. Precio de oferta") }
        item {
            ChipRow {
                FilterChip(selected = kind == PromotionKind.PRICE, onClick = { kind = PromotionKind.PRICE; valueText = "" },
                    label = { Text("Precio fijo") })
                FilterChip(selected = kind == PromotionKind.PERCENT, onClick = { kind = PromotionKind.PERCENT; valueText = "" },
                    label = { Text("% de descuento") })
            }
        }
        item {
            OutlinedTextField(
                value = valueText,
                onValueChange = { valueText = it.filter { c -> c.isDigit() || c == '.' } },
                singleLine = true,
                label = { Text(if (kind == PromotionKind.PRICE) "Precio de oferta (Q)" else "Descuento (%)") },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal),
                modifier = Modifier.fillMaxWidth()
            )
            if (product != null && (valueText.toDecimalOrNull() ?: 0.0) > 0) {
                val v = valueText.toDecimalOrNull() ?: 0.0
                val price = if (kind == PromotionKind.PRICE) v else roundPromo(product.salePrice * (1 - v / 100))
                Text("Q ${product.salePrice.fmtMoney(2)} → Q ${price.fmtMoney(2)} " +
                        "(${((1 - price / product.salePrice) * 100).fmt(0)}% menos)",
                    style = MaterialTheme.typography.bodyMedium, color = BrandColors.Primary, fontWeight = FontWeight.SemiBold)
            }
            if (!canExceedCap) Text("Hasta 50% de descuento.", style = MaterialTheme.typography.labelSmall, color = BrandColors.MutedSlate)
        }

        item { FormLabel("3. ¿Cuántas unidades? (opcional)") }
        item {
            OutlinedTextField(
                value = limitText,
                onValueChange = { limitText = it.filter { c -> c.isDigit() } },
                singleLine = true,
                label = { Text("Solo estas unidades") },
                placeholder = { Text("Vacío = todas") },
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Number),
                modifier = Modifier.fillMaxWidth()
            )
        }

        item { FormLabel("4. ¿Cuándo?") }
        item {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                ChipRow {
                    FilterChip(selected = startOffset == 0, onClick = { startOffset = 0 }, label = { Text("Empieza hoy") })
                    FilterChip(selected = startOffset == 1, onClick = { startOffset = 1 }, label = { Text("Empieza mañana") })
                }
                ChipRow {
                    listOf(1 to "1 día", 2 to "2 días", 3 to "3 días", 7 to "1 semana", 30 to "1 mes").forEach { (d, label) ->
                        FilterChip(selected = durationDays == d, onClick = { durationDays = d }, label = { Text(label) })
                    }
                }
                Text(if (start == end) "Solo el $start" else "Del $start al $end",
                    style = MaterialTheme.typography.bodySmall, color = BrandColors.TextSlate)
                Text("Solo estos días (ninguno = todos):", style = MaterialTheme.typography.labelMedium)
                FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                    WEEKDAY_LETTERS.forEachIndexed { i, letter ->
                        val day = i + 1
                        FilterChip(selected = day in weekdays, onClick = {
                            val next = if (day in weekdays) weekdays - day else weekdays + day
                            weekdaysText = next.sorted().joinToString(",")
                        }, label = { Text(letter) })
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    OutlinedTextField(value = fromTime, onValueChange = { fromTime = timeInput(it) }, singleLine = true,
                        label = { Text("Desde (HH:mm)") }, placeholder = { Text("18:00") }, modifier = Modifier.weight(1f))
                    OutlinedTextField(value = untilTime, onValueChange = { untilTime = timeInput(it) }, singleLine = true,
                        label = { Text("Hasta (HH:mm)") }, modifier = Modifier.weight(1f))
                }
                Text("Horas vacías = todo el día.", style = MaterialTheme.typography.labelSmall, color = BrandColors.MutedSlate)
            }
        }
        item {
            OutlinedTextField(value = note, onValueChange = { note = it.take(200) }, singleLine = true,
                label = { Text("Motivo (opcional)") }, placeholder = { Text("Vence hoy") }, modifier = Modifier.fillMaxWidth())
        }
        item {
            if (problem != null) Text(problem, color = BrandColors.Danger, style = MaterialTheme.typography.labelMedium)
            Button(
                onClick = { draft?.let(onSave) },
                enabled = problem == null && !isSaving,
                modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp).navigationBarsPadding()
            ) { Text(if (isSaving) "Guardando…" else "Guardar oferta", fontWeight = FontWeight.SemiBold) }
        }
    }
}

@Composable
private fun FormLabel(text: String) {
    Text(text, fontWeight = FontWeight.SemiBold, color = BrandColors.Primary)
}

/** Solo dígitos y ":" y como mucho 5 caracteres ("18:00"). */
private fun timeInput(text: String) = text.filter { it.isDigit() || it == ':' }.take(5)

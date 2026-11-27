package com.bakery.erp.presentation.audit

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.automirrored.filled.ReceiptLong
import androidx.compose.material.icons.filled.FactCheck
import androidx.compose.material.icons.filled.Factory
import androidx.compose.material.icons.filled.Inventory
import androidx.compose.material.icons.filled.Inventory2
import androidx.compose.material.icons.filled.LocalShipping
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.ShoppingBasket
import androidx.compose.material.icons.filled.TaskAlt
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.bakery.erp.model.BranchAuditRow
import com.bakery.erp.model.BreadAuditReview
import com.bakery.erp.model.JourneyLink
import com.bakery.erp.model.JourneyPerson
import com.bakery.erp.model.JourneyStep
import com.bakery.erp.model.ShiftSlice
import com.bakery.erp.model.JourneyStepKind
import com.bakery.erp.model.JourneyTone
import com.bakery.erp.model.PlantAudit
import com.bakery.erp.model.ProductTrail
import com.bakery.erp.model.User
import com.bakery.erp.model.hasAny
import com.bakery.erp.ui.AdaptiveContainer
import com.bakery.erp.ui.BrandTopAppBar
import com.bakery.erp.ui.LoadingOverlay
import com.bakery.erp.ui.theme.BrandChip
import com.bakery.erp.ui.theme.BrandColors
import com.bakery.erp.ui.theme.ChipTone
import com.bakery.erp.util.fmtMoney
import com.bakery.erp.util.fmtTrim
import kotlin.math.abs

/**
 * Auditoría del pan — una sucursal. Arriba en qué va y dónde falló; luego el recorrido de
 * arriba hacia abajo (lo que cuadra en una línea, lo que no con su causa) o, en la otra
 * pestaña, cada pan con sus cinco números. El porqué de un paso abre en una hoja desde abajo
 * para no tener que bajar. "Marcar revisado" queda fijo abajo.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BreadAuditBranchScreen(
    user: User?,
    branchId: String,
    viewModel: BreadAuditViewModel,
    onNavigateBack: () -> Unit,
    onOpenCount: (String) -> Unit,
    /** Abre el pedido, lote, nota u hoja de reparto de un paso. */
    onOpenLink: (JourneyLink) -> Unit
) {
    val state by viewModel.uiState.collectAsState()
    val row = state.row(branchId)

    LaunchedEffect(user?.id, branchId, state.date) {
        user?.let {
            // Al volver de un proceso muerto la lista está vacía: se vuelve a leer el día.
            if (state.rows.isEmpty() && !state.isLoading) viewModel.reload(it)
            viewModel.loadHistory(it, branchId)
        }
    }

    var tab by rememberSaveable { mutableStateOf(0) }
    var sheetStep by remember { mutableStateOf<Pair<String, JourneyStep>?>(null) }
    var showReview by rememberSaveable { mutableStateOf(false) }

    val snackbar = remember { SnackbarHostState() }
    LaunchedEffect(state.message) { state.message?.let { snackbar.showSnackbar(it); viewModel.clearMessage() } }

    Scaffold(
        containerColor = BrandColors.Ivory,
        snackbarHost = { SnackbarHost(snackbar) },
        topBar = {
            BrandTopAppBar(
                title = {
                    Column {
                        Text(row?.branchName ?: "Sucursal", color = Color.White, fontWeight = FontWeight.Bold)
                        Text(auditDateLabel(state.date).replaceFirstChar { it.uppercase() },
                            color = Color.White.copy(alpha = 0.85f), style = MaterialTheme.typography.labelMedium)
                    }
                },
                navigationIcon = {
                    IconButton(onClick = onNavigateBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, null, tint = Color.White) }
                },
                actions = {
                    IconButton(onClick = { user?.let(viewModel::reload) }, enabled = !state.isLoading) {
                        Icon(Icons.Default.Refresh, "Actualizar", tint = Color.White)
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = BrandColors.Primary)
            )
        },
        bottomBar = {
            if (row != null) {
                Surface(color = Color.White, shadowElevation = 8.dp) {
                    Button(
                        onClick = { showReview = true },
                        enabled = !state.isSaving,
                        modifier = Modifier.fillMaxWidth().navigationBarsPadding().padding(horizontal = 16.dp, vertical = 10.dp),
                        colors = ButtonDefaults.buttonColors(containerColor = BrandColors.Primary)
                    ) {
                        Icon(Icons.Default.TaskAlt, null)
                        Spacer(Modifier.width(8.dp))
                        Text(if (row.isReviewed) "Revisar otra vez" else "Marcar revisado", fontWeight = FontWeight.Bold)
                    }
                }
            }
        }
    ) { padding ->
        Box(Modifier.fillMaxSize().padding(padding)) {
            AdaptiveContainer {
                when {
                    row == null && state.isLoading -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                        CircularProgressIndicator(color = BrandColors.Primary)
                    }
                    row == null -> Text("No hay datos de esta sucursal para el día.", color = BrandColors.MutedSlate,
                        modifier = Modifier.padding(24.dp))
                    else -> Column(Modifier.fillMaxSize()) {
                        if (state.isLoading) LinearProgressIndicator(Modifier.fillMaxWidth(), color = BrandColors.Primary)
                        TabRow(selectedTabIndex = tab, containerColor = Color.White, contentColor = BrandColors.Primary) {
                            Tab(selected = tab == 0, onClick = { tab = 0 }, text = { Text("Pasos") })
                            Tab(selected = tab == 1, onClick = { tab = 1 }, text = { Text("Por producto") })
                        }
                        if (tab == 0) {
                            StepsTab(
                                row = row,
                                history = state.history.takeIf { state.historyBranchId == branchId }.orEmpty(),
                                loadedAt = state.loadedAt,
                                onOpenStep = { plant, step -> sheetStep = plant to step },
                                onOpenCount = onOpenCount
                            )
                        } else {
                            ProductsTab(row)
                        }
                    }
                }
            }
            LoadingOverlay(visible = state.isSaving, message = "Guardando revisión…")
        }
    }

    sheetStep?.let { (plantName, step) ->
        ModalBottomSheet(onDismissRequest = { sheetStep = null }, containerColor = Color.White) {
            StepSheet(plantName = plantName, step = step, onOpenLink = { link ->
                sheetStep = null
                onOpenLink(link)
            })
        }
    }

    if (showReview && row != null) {
        ReviewDialog(
            row = row,
            onDismiss = { showReview = false },
            onConfirm = { note ->
                showReview = false
                user?.let { viewModel.markReviewed(it, branchId, note) }
            }
        )
    }
}

// ── Pestaña Pasos ────────────────────────────────────────────────────────────

@Composable
private fun StepsTab(
    row: BranchAuditRow,
    history: List<BreadAuditReview>,
    loadedAt: Long?,
    onOpenStep: (String, JourneyStep) -> Unit,
    onOpenCount: (String) -> Unit
) {
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp)
    ) {
        item { VerdictBanner(row, loadedAt) }
        if (row.plants.isEmpty()) {
            item { Text("No hay pedido este día.", color = BrandColors.MutedSlate) }
        }
        row.plants.forEach { plant ->
            item(key = "plant_${plant.plantId}") {
                PlantTimeline(plant, showTitle = row.plants.size > 1, onOpenStep = { onOpenStep(plant.plantName, it) })
            }
        }
        item { NightCard(row, onOpenCount) }
        if (history.isNotEmpty()) item { HistoryCard(history) }
        item { Spacer(Modifier.height(8.dp)) }
    }
}

@Composable
private fun VerdictBanner(row: BranchAuditRow, loadedAt: Long?) {
    val brk = row.firstBreak
    val (bg, fg) = when {
        brk != null || row.nightShortage > 0.005 -> BrandColors.DangerSoft to BrandColors.ErrorText
        row.progress < com.bakery.erp.model.AuditProgress.RECEIVED -> BrandColors.PurpleSoft to BrandColors.Purple
        else -> BrandColors.SuccessSoft to BrandColors.SuccessDeep
    }
    val title = when {
        brk != null -> "Empezó a faltar en ${brk.second.title.lowercase()}"
        row.nightShortage > 0.005 -> "El recorrido cuadra; faltó en la tienda"
        row.progress < com.bakery.erp.model.AuditProgress.RECEIVED -> "Sin faltantes hasta ahora"
        else -> "Todo lo que salió llegó y entró al inventario"
    }
    Surface(shape = RoundedCornerShape(14.dp), color = bg, modifier = Modifier.fillMaxWidth()) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Text(title, color = fg, fontWeight = FontWeight.Bold, style = MaterialTheme.typography.titleMedium)
            Text(
                buildString {
                    append("Va en: ").append(row.progress.label)
                    if (row.lost < -0.001) append(" · ${abs(row.lost).fmtTrim(1)} perdidas en el camino")
                    loadedAt?.let { append(" · a las ").append(hourLabel(it)) }
                },
                color = BrandColors.TextSlate,
                style = MaterialTheme.typography.bodySmall
            )
            row.review?.let { r ->
                Text(
                    if (row.changedSinceReview) "Revisaste a las ${hourLabel(r.reviewedAt)} (${r.progressAtReview}" +
                        (if (r.lostAtReview < -0.001) ", ${signedUnits(r.lostAtReview)}" else "") + "); cambió desde entonces"
                    else "✓ Revisada a las ${hourLabel(r.reviewedAt)} por ${r.reviewedByName}",
                    color = if (row.changedSinceReview) BrandColors.AccentDeep else BrandColors.MutedSlate,
                    fontWeight = FontWeight.SemiBold,
                    style = MaterialTheme.typography.bodySmall
                )
            }
        }
    }
}

private fun iconFor(kind: JourneyStepKind): ImageVector = when (kind) {
    JourneyStepKind.ORDERED -> Icons.AutoMirrored.Filled.ReceiptLong
    JourneyStepKind.IN_LOT -> Icons.Default.Factory
    JourneyStepKind.PACKED -> Icons.Default.Inventory
    JourneyStepKind.BASKETS -> Icons.Default.LocalShipping
    JourneyStepKind.COUNTED -> Icons.Default.FactCheck
    JourneyStepKind.IN_STOCK -> Icons.Default.Inventory2
}

private fun stepValue(step: JourneyStep): String = when {
    step.kind == JourneyStepKind.BASKETS ->
        if (step.tone == JourneyTone.NO_DATA) "—" else "${step.basketsReceived} de ${step.basketsSent}"
    step.units == null -> "—"
    else -> step.units.fmtTrim(1)
}

@Composable
private fun PlantTimeline(plant: PlantAudit, showTitle: Boolean, onOpenStep: (JourneyStep) -> Unit) {
    Card(
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = Color.White),
        elevation = CardDefaults.cardElevation(defaultElevation = 1.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(Modifier.padding(vertical = 10.dp)) {
            Text(
                if (showTitle) "De ${plant.plantName}" else "Recorrido desde ${plant.plantName}",
                fontWeight = FontWeight.Bold,
                style = MaterialTheme.typography.titleSmall,
                color = BrandColors.TextSlate,
                modifier = Modifier.padding(horizontal = 16.dp, vertical = 4.dp)
            )
            plant.journey.steps.forEachIndexed { i, step ->
                TimelineRow(
                    step = step,
                    isFirst = i == 0,
                    isLast = i == plant.journey.steps.lastIndex,
                    onClick = { onOpenStep(step) }
                )
            }
        }
    }
}

/** "Empacó: María Angélica, Obed" — una línea por rol, en el orden en que pasaron. */
private fun peopleLines(people: List<JourneyPerson>): List<String> =
    people.groupBy { it.role }.map { (role, ps) -> "$role: " + ps.map { it.name }.distinct().joinToString(", ") }

private fun sliceValue(step: JourneyStep, slice: ShiftSlice): String = when {
    step.kind == JourneyStepKind.BASKETS ->
        if (slice.tone == JourneyTone.NO_DATA) "—" else "${slice.basketsReceived} de ${slice.basketsSent}"
    slice.units == null -> "—"
    else -> slice.units.fmtTrim(1)
}

@Composable
private fun TimelineRow(step: JourneyStep, isFirst: Boolean, isLast: Boolean, onClick: () -> Unit) {
    val color = toneColor(step.tone)
    val open = step.tone == JourneyTone.SHORT || step.tone == JourneyTone.EXTRA || step.tone == JourneyTone.ADJUSTED
    Row(
        Modifier.fillMaxWidth().height(IntrinsicSize.Min).clickable(onClick = onClick).padding(horizontal = 16.dp)
    ) {
        // Riel: línea de arriba, círculo, línea de abajo.
        Column(Modifier.width(36.dp).fillMaxHeight(), horizontalAlignment = Alignment.CenterHorizontally) {
            Box(Modifier.width(3.dp).height(10.dp).background(if (isFirst) Color.Transparent else BrandColors.RoadTrack))
            Box(Modifier.size(32.dp).background(color, CircleShape), contentAlignment = Alignment.Center) {
                Icon(iconFor(step.kind), null, tint = Color.White, modifier = Modifier.size(17.dp))
            }
            Box(Modifier.width(3.dp).weight(1f).background(if (isLast) Color.Transparent else BrandColors.RoadTrack))
        }
        Spacer(Modifier.width(12.dp))
        Column(Modifier.weight(1f).padding(top = 12.dp, bottom = 12.dp), verticalArrangement = Arrangement.spacedBy(3.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text(step.title, style = MaterialTheme.typography.titleSmall, color = BrandColors.TextSlate,
                    fontWeight = FontWeight.SemiBold, modifier = Modifier.weight(1f))
                Text(stepValue(step), style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold,
                    color = BrandColors.TextSlate)
                DiffText(step.kind, step.diff, step.tone)
            }
            if (step.byShift.size > 1) {
                // Planta de dos turnos: cada uno con su número y su gente.
                step.byShift.forEach { slice -> ShiftSliceRow(step, slice) }
            } else {
                peopleLines(step.people).forEach {
                    Text(it, style = MaterialTheme.typography.bodySmall, color = BrandColors.TextSlate)
                }
            }
            if (open) {
                step.causes.forEach { c ->
                    Text("${c.label} ${signedUnits(c.units, step.kind)}", style = MaterialTheme.typography.bodySmall,
                        color = if (c.isLoss && c.units < 0) BrandColors.ErrorText else BrandColors.MutedSlate)
                }
                if (step.products.isNotEmpty()) {
                    Text("Ver ${step.products.size} producto${if (step.products.size == 1) "" else "s"} ›",
                        style = MaterialTheme.typography.bodySmall, color = BrandColors.Primary, fontWeight = FontWeight.SemiBold)
                }
            }
            if (step.note.isNotEmpty() && step.byShift.size < 2) {
                Text(step.note, style = MaterialTheme.typography.bodySmall,
                    color = if (step.tone == JourneyTone.SHORT) BrandColors.ErrorText else BrandColors.Purple)
            }
        }
    }
}

@Composable
private fun DiffText(kind: JourneyStepKind, diff: Double, tone: JourneyTone) {
    val text = when {
        kind == JourneyStepKind.ORDERED -> null
        abs(diff) > 0.001 -> signedUnits(diff, kind)
        tone == JourneyTone.OK -> "✓"
        else -> null
    } ?: return
    Text(text, modifier = Modifier.widthIn(min = 44.dp).padding(start = 8.dp), textAlign = TextAlign.End,
        fontWeight = FontWeight.Bold, style = MaterialTheme.typography.titleSmall, color = toneTextColor(tone))
}

@Composable
private fun ShiftSliceRow(step: JourneyStep, slice: ShiftSlice) {
    Surface(
        shape = RoundedCornerShape(10.dp),
        color = if (slice.tone == JourneyTone.SHORT) BrandColors.DangerSoft else BrandColors.Ivory,
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(Modifier.padding(horizontal = 10.dp, vertical = 6.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Turno ${slice.shiftName}", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.Bold,
                    color = BrandColors.TextSlate, modifier = Modifier.weight(1f))
                Text(sliceValue(step, slice), style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Bold,
                    color = BrandColors.TextSlate)
                DiffText(step.kind, slice.diff, slice.tone)
            }
            peopleLines(slice.people).forEach {
                Text(it, style = MaterialTheme.typography.bodySmall, color = BrandColors.TextSlate)
            }
            if (slice.note.isNotEmpty()) {
                Text(slice.note, style = MaterialTheme.typography.labelMedium,
                    color = if (slice.tone == JourneyTone.SHORT) BrandColors.ErrorText else BrandColors.Purple)
            }
        }
    }
}

@Composable
private fun StepSheet(plantName: String, step: JourneyStep, onOpenLink: (JourneyLink) -> Unit) {
    Column(
        Modifier.fillMaxWidth().verticalScroll(rememberScrollState()).padding(horizontal = 20.dp).padding(bottom = 24.dp)
            .navigationBarsPadding(),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(step.title, fontWeight = FontWeight.Bold, style = MaterialTheme.typography.titleLarge, color = BrandColors.TextSlate)
                Text("Desde $plantName", style = MaterialTheme.typography.labelMedium, color = BrandColors.MutedSlate)
            }
            BrandChip(text = toneLabel(step.tone), tone = toneChip(step.tone))
        }
        Text(explainStep(step.kind), style = MaterialTheme.typography.bodyMedium, color = BrandColors.MutedSlate)
        // Arriba, antes de la lista de productos: es lo que se busca al tocar el paso.
        step.links.forEach { link ->
            OutlinedButton(onClick = { onOpenLink(link) }, modifier = Modifier.fillMaxWidth()) {
                Text(link.label, modifier = Modifier.weight(1f))
                Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, null)
            }
        }
        if (step.note.isNotEmpty()) Text(step.note, style = MaterialTheme.typography.bodyMedium, color = BrandColors.Purple)
        step.causes.forEach { c ->
            Row(Modifier.fillMaxWidth()) {
                Text(c.label, modifier = Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium, color = BrandColors.TextSlate)
                Text(signedUnits(c.units, step.kind), fontWeight = FontWeight.Bold,
                    color = if (c.isLoss && c.units < 0) BrandColors.ErrorText else BrandColors.TextSlate)
            }
        }
        if (step.byShift.size > 1) {
            step.byShift.forEach { slice -> ShiftSliceRow(step, slice) }
        } else {
            peopleLines(step.people).forEach {
                Text(it, style = MaterialTheme.typography.bodyMedium, color = BrandColors.TextSlate, fontWeight = FontWeight.SemiBold)
            }
        }
        if (step.products.isNotEmpty()) {
            HorizontalDivider(color = BrandColors.DividerGray)
            step.products.forEach { p ->
                Column(Modifier.fillMaxWidth().padding(vertical = 4.dp)) {
                    Row {
                        Text(p.productName, modifier = Modifier.weight(1f), style = MaterialTheme.typography.bodyMedium,
                            color = BrandColors.TextSlate, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(signedUnits(p.diff, step.kind), fontWeight = FontWeight.Bold,
                            color = if (p.diff < 0) BrandColors.ErrorText else BrandColors.TextSlate)
                    }
                    val detail = (p.shifts.map { "Turno $it" } + p.reasons).joinToString(" · ")
                    if (detail.isNotEmpty()) {
                        Text(detail, style = MaterialTheme.typography.labelMedium, color = BrandColors.MutedSlate)
                    }
                }
            }
        } else if (step.tone == JourneyTone.OK) {
            Text("Todo cuadra en este paso.", style = MaterialTheme.typography.bodyMedium, color = BrandColors.SuccessDeep)
        }
    }
}

@Composable
private fun NightCard(row: BranchAuditRow, onOpenCount: (String) -> Unit) {
    val count = row.nightCount
    Card(
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = Color.White),
        elevation = CardDefaults.cardElevation(defaultElevation = 1.dp),
        modifier = Modifier.fillMaxWidth().then(if (count != null) Modifier.clickable { onOpenCount(count.id) } else Modifier)
    ) {
        Row(Modifier.padding(16.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Default.ShoppingBasket, null, tint = BrandColors.Primary, modifier = Modifier.size(22.dp))
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text("Ya en la tienda: conteo de la noche", fontWeight = FontWeight.Bold,
                    style = MaterialTheme.typography.titleSmall, color = BrandColors.TextSlate)
                if (count == null) {
                    Text("Todavía no se cierra el conteo de este día.", style = MaterialTheme.typography.bodySmall,
                        color = BrandColors.MutedSlate)
                } else {
                    Text(
                        buildString {
                            if (count.countedByUserName.isNotBlank()) append("Contó ${count.countedByUserName}")
                            if (count.totalSurplusValue > 0.005) {
                                if (isNotEmpty()) append(" · ")
                                append("sobró Q${count.totalSurplusValue.fmtMoney()}")
                            }
                        }.ifEmpty { "Conteo cerrado" },
                        style = MaterialTheme.typography.bodySmall, color = BrandColors.MutedSlate
                    )
                }
                Text(
                    "Aparte del recorrido: junta lo que ya había, lo vendido y las mermas.",
                    style = MaterialTheme.typography.labelSmall, color = BrandColors.MutedSlate
                )
            }
            if (count != null) {
                Text(
                    if (count.totalShortageValue > 0.005) "−Q${count.totalShortageValue.fmtMoney()}" else "✓",
                    fontWeight = FontWeight.Bold,
                    style = MaterialTheme.typography.titleMedium,
                    color = if (count.totalShortageValue > 0.005) BrandColors.ErrorText else BrandColors.SuccessDeep
                )
                Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, null, tint = BrandColors.MutedSlate)
            }
        }
    }
}

@Composable
private fun HistoryCard(history: List<BreadAuditReview>) {
    Card(
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = Color.White),
        elevation = CardDefaults.cardElevation(defaultElevation = 1.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text("Revisiones de este día", fontWeight = FontWeight.Bold, style = MaterialTheme.typography.titleSmall,
                color = BrandColors.TextSlate)
            history.forEach { r ->
                Column {
                    Text(
                        "${hourLabel(r.reviewedAt)} · ${r.reviewedByName} · ${r.progressAtReview}" +
                            if (r.lostAtReview < -0.001) " · ${signedUnits(r.lostAtReview)}" else "",
                        style = MaterialTheme.typography.bodySmall, fontWeight = FontWeight.SemiBold, color = BrandColors.TextSlate
                    )
                    if (r.note.isNotBlank()) {
                        Text(r.note, style = MaterialTheme.typography.bodySmall, color = BrandColors.MutedSlate)
                    }
                }
            }
        }
    }
}

// ── Pestaña Por producto ─────────────────────────────────────────────────────

private val TRAIL_LABELS = listOf("Pedido", "Lote", "Empacó", "Contó", "Inventario")

@Composable
private fun ProductsTab(row: BranchAuditRow) {
    val all = row.plants.flatMap { p -> p.products.filter { it.hasAny }.map { p to it } }
    val anyBreak = all.any { it.second.breakAt != null }
    var onlyBreaks by rememberSaveable(row.branchId) { mutableStateOf(anyBreak) }
    val shown = if (onlyBreaks) all.filter { it.second.breakAt != null } else all

    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
        verticalArrangement = Arrangement.spacedBy(8.dp)
    ) {
        item {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                FilterChip(
                    selected = onlyBreaks,
                    onClick = { onlyBreaks = !onlyBreaks },
                    label = { Text("Solo los que faltaron (${all.count { it.second.breakAt != null }})") }
                )
            }
        }
        item {
            Text(
                "Cada paso cuenta solo lo que ya pasó por él; \"…\" = todavía no llega. En rojo, donde empezó a faltar.",
                style = MaterialTheme.typography.labelSmall, color = BrandColors.MutedSlate
            )
        }
        if (shown.isEmpty()) {
            item {
                Text(if (onlyBreaks) "Ningún pan faltó." else "Sin productos.", color = BrandColors.SuccessDeep,
                    modifier = Modifier.padding(vertical = 16.dp))
            }
        }
        items(shown, key = { (p, t) -> "${p.plantId}_${t.productId}" }) { (plant, trail) ->
            ProductTrailCard(trail, plantName = plant.plantName.takeIf { row.plants.size > 1 })
        }
    }
}

@Composable
private fun ProductTrailCard(trail: ProductTrail, plantName: String?) {
    Card(
        shape = RoundedCornerShape(12.dp),
        colors = CardDefaults.cardColors(containerColor = Color.White),
        elevation = CardDefaults.cardElevation(defaultElevation = 0.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(Modifier.padding(horizontal = 12.dp, vertical = 10.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(trail.productName, fontWeight = FontWeight.SemiBold, color = BrandColors.TextSlate,
                    modifier = Modifier.weight(1f), maxLines = 1, overflow = TextOverflow.Ellipsis)
                if (trail.breakAt != null) {
                    Text(signedUnits(trail.breakDiff), fontWeight = FontWeight.Bold, color = BrandColors.ErrorText)
                } else if (trail.isPartial) {
                    BrandChip("en curso", ChipTone.PROGRESS)
                }
            }
            plantName?.let { Text("De $it", style = MaterialTheme.typography.labelSmall, color = BrandColors.MutedSlate) }
            if (trail.breakShifts.isNotEmpty()) {
                Text("Faltó en el turno ${trail.breakShifts.joinToString(" y ")}", style = MaterialTheme.typography.labelMedium,
                    color = BrandColors.ErrorText, fontWeight = FontWeight.SemiBold)
            }
            val values = listOf(trail.ordered, trail.inLot, trail.packed, trail.received, trail.inStock)
            val breakIndex = when (trail.breakAt) {
                JourneyStepKind.PACKED -> 2
                JourneyStepKind.COUNTED -> 3
                JourneyStepKind.IN_STOCK -> 4
                else -> -1
            }
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(4.dp)) {
                values.forEachIndexed { i, v ->
                    val isBreak = i == breakIndex
                    Column(
                        Modifier.weight(1f)
                            .background(if (isBreak) BrandColors.DangerSoft else BrandColors.Ivory, RoundedCornerShape(8.dp))
                            .padding(vertical = 6.dp),
                        horizontalAlignment = Alignment.CenterHorizontally
                    ) {
                        Text(v?.fmtTrim(1) ?: "…", fontWeight = FontWeight.Bold,
                            color = if (isBreak) BrandColors.ErrorText else BrandColors.TextSlate,
                            style = MaterialTheme.typography.bodyMedium, maxLines = 1)
                        Text(TRAIL_LABELS[i], style = MaterialTheme.typography.labelSmall,
                            color = if (isBreak) BrandColors.ErrorText else BrandColors.MutedSlate, maxLines = 1)
                    }
                }
            }
        }
    }
}

// ── Revisado ─────────────────────────────────────────────────────────────────

@Composable
private fun ReviewDialog(row: BranchAuditRow, onDismiss: () -> Unit, onConfirm: (String) -> Unit) {
    var note by rememberSaveable { mutableStateOf("") }
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(if (row.isReviewed) "Revisar otra vez" else "Marcar revisado") },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text(
                    "Se guarda cómo está ahora: ${row.progress.label}" +
                        (if (row.lost < -0.001) ", ${signedUnits(row.lost)} en el camino" else "") +
                        (if (row.nightShortage > 0.005) ", −Q${row.nightShortage.fmtMoney()} en la noche" else "") +
                        ". Si después cambia algo, la sucursal vuelve a aparecer arriba.",
                    style = MaterialTheme.typography.bodySmall, color = BrandColors.MutedSlate
                )
                OutlinedTextField(
                    value = note,
                    onValueChange = { note = it },
                    label = { Text("¿Qué encontraste? (opcional)") },
                    placeholder = { Text("Ej.: Rosa dice que llegó quebrado") },
                    minLines = 2,
                    modifier = Modifier.fillMaxWidth()
                )
            }
        },
        confirmButton = { Button(onClick = { onConfirm(note) }) { Text("Guardar") } },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancelar") } }
    )
}

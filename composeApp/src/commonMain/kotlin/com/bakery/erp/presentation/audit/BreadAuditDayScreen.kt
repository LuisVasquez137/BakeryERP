package com.bakery.erp.presentation.audit

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.ChevronLeft
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.bakery.erp.model.AuditStatus
import com.bakery.erp.model.BranchAuditRow
import com.bakery.erp.model.User
import com.bakery.erp.ui.AdaptiveContainer
import com.bakery.erp.ui.BrandTopAppBar
import com.bakery.erp.ui.ListSkeleton
import com.bakery.erp.ui.theme.BrandChip
import com.bakery.erp.ui.theme.BrandColors
import com.bakery.erp.ui.theme.ChipTone
import com.bakery.erp.util.fmtMoney
import com.bakery.erp.util.fmtTrim

/**
 * Auditoría del pan — el día. Todas las sucursales en una lista, lo que hay que ver primero
 * arriba: faltantes sin revisar, revisadas con novedades, en curso, las que cuadran, y al
 * final las ya revisadas. Sirve a cualquier hora: a mediodía muestra en qué va cada una.
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun BreadAuditDayScreen(
    user: User?,
    viewModel: BreadAuditViewModel,
    onNavigateBack: () -> Unit,
    onOpenBranch: (String) -> Unit
) {
    val state by viewModel.uiState.collectAsState()
    LaunchedEffect(user?.id) { user?.let(viewModel::open) }

    val snackbar = remember { SnackbarHostState() }
    LaunchedEffect(state.error) {
        state.error?.let { snackbar.showSnackbar(it); viewModel.clearError() }
    }

    Scaffold(
        containerColor = BrandColors.Ivory,
        snackbarHost = { SnackbarHost(snackbar) },
        topBar = {
            BrandTopAppBar(
                title = { Text("Auditoría del pan", color = Color.White, fontWeight = FontWeight.Bold) },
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
        }
    ) { padding ->
        AdaptiveContainer(modifier = Modifier.padding(padding)) {
            Column(Modifier.fillMaxSize()) {
                if (state.isLoading && state.rows.isNotEmpty()) {
                    LinearProgressIndicator(Modifier.fillMaxWidth(), color = BrandColors.Primary)
                }
                LazyColumn(
                    modifier = Modifier.fillMaxSize(),
                    contentPadding = PaddingValues(horizontal = 16.dp, vertical = 12.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp)
                ) {
                    item {
                        DayNavigator(
                            label = (if (state.isToday) "Hoy · " else "") + auditDateLabel(state.date),
                            isToday = state.isToday,
                            onPrev = { user?.let(viewModel::prev) },
                            onNext = { user?.let(viewModel::next) },
                            onToday = { user?.let(viewModel::goToday) }
                        )
                    }
                    state.loadedAt?.let { at ->
                        item {
                            Text(
                                "Actualizado a las ${hourLabel(at)}" +
                                    if (state.isToday) " · toca ↻ para ver lo último" else "",
                                style = MaterialTheme.typography.labelSmall,
                                color = BrandColors.MutedSlate
                            )
                        }
                    }
                    if (state.isLoading && state.rows.isEmpty()) {
                        item { ListSkeleton(rows = 5, contentPadding = PaddingValues(0.dp)) }
                    } else {
                        val active = state.rows.filter { it.status != AuditStatus.NO_ORDERS }
                        val idle = state.rows.filter { it.status == AuditStatus.NO_ORDERS }
                        if (active.isNotEmpty()) item { DaySummary(active) }
                        if (active.isEmpty() && !state.isLoading) {
                            item {
                                Text("Ninguna sucursal tiene pedido este día.", color = BrandColors.MutedSlate,
                                    style = MaterialTheme.typography.bodyMedium, modifier = Modifier.padding(vertical = 24.dp))
                            }
                        }
                        items(active, key = { it.branchId }) { row ->
                            BranchAuditCard(row, onClick = { onOpenBranch(row.branchId) })
                        }
                        if (idle.isNotEmpty()) {
                            item {
                                Text(
                                    "Sin pedido este día: " + idle.joinToString(", ") { it.branchName },
                                    style = MaterialTheme.typography.labelSmall,
                                    color = BrandColors.MutedSlate,
                                    modifier = Modifier.padding(top = 4.dp)
                                )
                            }
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun DayNavigator(label: String, isToday: Boolean, onPrev: () -> Unit, onNext: () -> Unit, onToday: () -> Unit) {
    Card(
        shape = RoundedCornerShape(14.dp),
        colors = CardDefaults.cardColors(containerColor = Color.White),
        elevation = CardDefaults.cardElevation(defaultElevation = 0.dp),
        border = BorderStroke(1.dp, BrandColors.Primary.copy(alpha = 0.14f))
    ) {
        Row(Modifier.fillMaxWidth().padding(4.dp), verticalAlignment = Alignment.CenterVertically) {
            IconButton(onClick = onPrev) { Icon(Icons.Default.ChevronLeft, "Día anterior", tint = BrandColors.Primary) }
            Text(
                label.replaceFirstChar { it.uppercase() },
                modifier = Modifier.weight(1f),
                fontWeight = FontWeight.Bold,
                style = MaterialTheme.typography.titleMedium,
                color = BrandColors.TextSlate
            )
            if (!isToday) TextButton(onClick = onToday) { Text("Hoy") }
            IconButton(onClick = onNext) { Icon(Icons.Default.ChevronRight, "Día siguiente", tint = BrandColors.Primary) }
        }
    }
}

@Composable
private fun DaySummary(rows: List<BranchAuditRow>) {
    val pending = rows.filter { !it.isReviewed || it.changedSinceReview }
    val problems = pending.count { it.status == AuditStatus.PROBLEM }
    val inProgress = pending.count { it.status == AuditStatus.IN_PROGRESS }
    val ok = pending.count { it.status == AuditStatus.OK }
    val reviewed = rows.count { it.isReviewed && !it.changedSinceReview }
    FlowRowChips(
        listOfNotNull(
            ("$problems con faltante" to ChipTone.DANGER).takeIf { problems > 0 },
            ("$inProgress en curso" to ChipTone.PROGRESS).takeIf { inProgress > 0 },
            ("$ok cuadran" to ChipTone.SUCCESS).takeIf { ok > 0 },
            ("$reviewed revisada${if (reviewed == 1) "" else "s"}" to ChipTone.NEUTRAL).takeIf { reviewed > 0 }
        )
    )
}

@OptIn(ExperimentalLayoutApi::class)
@Composable
private fun FlowRowChips(chips: List<Pair<String, ChipTone>>) {
    FlowRow(horizontalArrangement = Arrangement.spacedBy(6.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
        chips.forEach { (text, tone) -> BrandChip(text = text, tone = tone) }
    }
}

@Composable
private fun BranchAuditCard(row: BranchAuditRow, onClick: () -> Unit) {
    val color = statusColor(row)
    val dimmed = row.isReviewed && !row.changedSinceReview
    Card(
        modifier = Modifier.fillMaxWidth().clickable(onClick = onClick),
        shape = RoundedCornerShape(14.dp),
        colors = CardDefaults.cardColors(containerColor = if (dimmed) BrandColors.Sand.copy(alpha = 0.5f) else Color.White),
        elevation = CardDefaults.cardElevation(defaultElevation = if (dimmed) 0.dp else 1.dp)
    ) {
        Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min), verticalAlignment = Alignment.CenterVertically) {
            Box(Modifier.width(6.dp).fillMaxHeight().background(color))
            Column(Modifier.weight(1f).padding(horizontal = 14.dp, vertical = 12.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                Text(
                    row.branchName,
                    fontWeight = FontWeight.Bold,
                    style = MaterialTheme.typography.titleMedium,
                    color = if (dimmed) BrandColors.MutedSlate else BrandColors.TextSlate
                )
                Text(
                    row.headline,
                    style = MaterialTheme.typography.bodyMedium,
                    color = BrandColors.MutedSlate,
                    maxLines = 2,
                    overflow = TextOverflow.Ellipsis
                )
                val review = row.review
                when {
                    review != null && row.changedSinceReview -> Text(
                        "Hay novedades desde tu revisión de las ${hourLabel(review.reviewedAt)}",
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.SemiBold,
                        color = BrandColors.AccentDeep
                    )
                    review != null -> Text(
                        "✓ Revisada a las ${hourLabel(review.reviewedAt)}" +
                            (if (review.note.isNotBlank()) " · ${review.note}" else ""),
                        style = MaterialTheme.typography.labelMedium,
                        color = BrandColors.MutedSlate,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
            }
            Column(horizontalAlignment = Alignment.End, modifier = Modifier.padding(end = 4.dp)) {
                when {
                    row.lost < -0.001 -> Text(
                        signedUnits(row.lost),
                        fontWeight = FontWeight.Bold,
                        style = MaterialTheme.typography.titleLarge,
                        color = if (dimmed) BrandColors.MutedSlate else BrandColors.ErrorText
                    )
                    row.status == AuditStatus.OK -> Text("✓", style = MaterialTheme.typography.titleLarge,
                        color = if (dimmed) BrandColors.MutedSlate else BrandColors.SuccessDeep, fontWeight = FontWeight.Bold)
                }
                if (row.nightShortage > 0.005) {
                    Text(
                        "−Q${row.nightShortage.fmtMoney()} noche",
                        style = MaterialTheme.typography.labelMedium,
                        fontWeight = FontWeight.Bold,
                        color = if (dimmed) BrandColors.MutedSlate else BrandColors.ErrorText
                    )
                }
                if (row.status == AuditStatus.IN_PROGRESS && row.lost >= -0.001) {
                    val units = row.plants.sumOf { p -> p.journey.steps.firstOrNull()?.units ?: 0.0 }
                    Text("${units.fmtTrim(0)} pedido", style = MaterialTheme.typography.labelMedium, color = BrandColors.MutedSlate)
                }
            }
            Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, null, tint = BrandColors.MutedSlate, modifier = Modifier.padding(end = 8.dp))
        }
    }
}

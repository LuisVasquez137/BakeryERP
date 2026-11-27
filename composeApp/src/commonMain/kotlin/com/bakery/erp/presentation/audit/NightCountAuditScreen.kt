package com.bakery.erp.presentation.audit

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.bakery.erp.model.BreadCountReason
import com.bakery.erp.model.NightCountItem
import com.bakery.erp.model.NightCountView
import com.bakery.erp.model.User
import com.bakery.erp.ui.AdaptiveContainer
import com.bakery.erp.ui.BrandTopAppBar
import com.bakery.erp.ui.theme.BrandColors
import com.bakery.erp.util.fmtMoney
import com.bakery.erp.util.fmtTrim

/**
 * El conteo de la noche en solo lectura, para la auditoría. Arriba lo que de verdad faltó
 * (con razón, nota y cuánto vale); el pan de grupo que cubrió la caja va aparte y cerrado,
 * porque su diferencia es venta, no pérdida (ver `buildNightCountView`).
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun NightCountAuditScreen(
    user: User?,
    countId: String,
    viewModel: BreadAuditViewModel,
    onNavigateBack: () -> Unit
) {
    val state by viewModel.uiState.collectAsState()
    LaunchedEffect(user?.id, countId) { user?.let { viewModel.openCount(it, countId) } }
    val view = state.countView?.takeIf { it.count.id == countId }

    Scaffold(
        containerColor = BrandColors.Ivory,
        topBar = {
            BrandTopAppBar(
                title = {
                    Column {
                        Text("Conteo de la noche", color = Color.White, fontWeight = FontWeight.Bold)
                        view?.let {
                            Text("${it.count.branchName} · ${it.count.countDate}", color = Color.White.copy(alpha = 0.85f),
                                style = MaterialTheme.typography.labelMedium)
                        }
                    }
                },
                navigationIcon = {
                    IconButton(onClick = onNavigateBack) { Icon(Icons.AutoMirrored.Filled.ArrowBack, null, tint = Color.White) }
                },
                colors = TopAppBarDefaults.topAppBarColors(containerColor = BrandColors.Primary)
            )
        }
    ) { padding ->
        AdaptiveContainer(modifier = Modifier.padding(padding)) {
            when {
                view == null && state.isCountLoading -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    CircularProgressIndicator(color = BrandColors.Primary)
                }
                view == null -> Text("No se pudo leer el conteo.", color = BrandColors.MutedSlate, modifier = Modifier.padding(24.dp))
                else -> CountContent(view)
            }
        }
    }
}

@Composable
private fun CountContent(view: NightCountView) {
    var showCovered by rememberSaveable { mutableStateOf(false) }
    LazyColumn(
        modifier = Modifier.fillMaxSize(),
        contentPadding = PaddingValues(horizontal = 16.dp, vertical = 14.dp),
        verticalArrangement = Arrangement.spacedBy(10.dp)
    ) {
        item { SummaryCard(view) }

        section("Faltó", view.missing.size)
        if (view.missing.isEmpty()) {
            item { Text("No faltó nada.", color = BrandColors.SuccessDeep, style = MaterialTheme.typography.bodyMedium) }
        }
        items(view.missing, key = { "m_${it.productId}" }) { MissingRow(it) }

        if (view.surplus.isNotEmpty()) {
            section("Sobró", view.surplus.size)
            items(view.surplus, key = { "s_${it.productId}" }) { SurplusRow(it) }
        }

        if (view.coveredByRegister.isNotEmpty()) {
            item {
                Row(
                    Modifier.fillMaxWidth().clickable { showCovered = !showCovered }.padding(top = 8.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(Modifier.weight(1f)) {
                        Text("Pan de grupo que cubrió la caja (${view.coveredByRegister.size})", fontWeight = FontWeight.Bold,
                            color = BrandColors.TextSlate, style = MaterialTheme.typography.titleSmall)
                        Text("Su diferencia se vendió como grupo: no es faltante.", style = MaterialTheme.typography.labelSmall,
                            color = BrandColors.MutedSlate)
                    }
                    Icon(if (showCovered) Icons.Default.ExpandLess else Icons.Default.ExpandMore, null, tint = BrandColors.MutedSlate)
                }
            }
            if (showCovered) items(view.coveredByRegister, key = { "c_${it.productId}" }) { CoveredRow(it) }
        }

        if (view.matchedCount > 0) {
            item {
                Text("${view.matchedCount} pan${if (view.matchedCount == 1) "" else "es"} cuadraron exacto.",
                    style = MaterialTheme.typography.bodySmall, color = BrandColors.MutedSlate, modifier = Modifier.padding(top = 6.dp))
            }
        }
    }
}

private fun LazyListScope.section(title: String, count: Int) {
    item(key = "h_$title") {
        Text("$title ($count)", fontWeight = FontWeight.Bold, style = MaterialTheme.typography.titleSmall,
            color = BrandColors.TextSlate, modifier = Modifier.padding(top = 8.dp))
    }
}

@Composable
private fun SummaryCard(view: NightCountView) {
    val c = view.count
    Card(
        shape = RoundedCornerShape(16.dp),
        colors = CardDefaults.cardColors(containerColor = Color.White),
        elevation = CardDefaults.cardElevation(defaultElevation = 1.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Text("Faltó", style = MaterialTheme.typography.titleMedium, color = BrandColors.TextSlate, modifier = Modifier.weight(1f))
                Text(
                    if (view.missingValue > 0.005) "Q${view.missingValue.fmtMoney()}" else "✓ nada",
                    fontWeight = FontWeight.Bold, style = MaterialTheme.typography.headlineSmall,
                    color = if (view.missingValue > 0.005) BrandColors.ErrorText else BrandColors.SuccessDeep
                )
            }
            if (view.surplusValue > 0.005) {
                Row {
                    Text("Sobró", style = MaterialTheme.typography.bodyMedium, color = BrandColors.TextSlate, modifier = Modifier.weight(1f))
                    Text("Q${view.surplusValue.fmtMoney()}", style = MaterialTheme.typography.bodyMedium, color = BrandColors.TextSlate)
                }
            }
            HorizontalDivider(color = BrandColors.DividerGray)
            Text(
                buildString {
                    if (c.countedByUserName.isNotBlank()) append("Contó ${c.countedByUserName}")
                    c.closedAt?.let { append(if (isEmpty()) "Cerrado a las " else " · cerrado a las ").append(hourLabel(it)) }
                },
                style = MaterialTheme.typography.bodySmall, color = BrandColors.TextSlate
            )
            if (view.registerUnits > 0.001) {
                Text(
                    "La caja cubrió ${view.registerUnits.fmtTrim(0)} panes de grupo (vendidos, de colaborador o en platillos). " +
                        "Eso no es faltante.",
                    style = MaterialTheme.typography.bodySmall, color = BrandColors.MutedSlate
                )
            }
            if (c.unexplainedGroupUnits > 0.001) {
                Text(
                    "Se cobraron ${c.unexplainedGroupUnits.fmtTrim(0)} panes de grupo más de los que faltaban en el conteo.",
                    style = MaterialTheme.typography.bodySmall, color = BrandColors.AccentDeep, fontWeight = FontWeight.SemiBold
                )
            }
        }
    }
}

@Composable
private fun ItemCard(content: @Composable ColumnScope.() -> Unit) {
    Card(
        shape = RoundedCornerShape(12.dp),
        colors = CardDefaults.cardColors(containerColor = Color.White),
        elevation = CardDefaults.cardElevation(defaultElevation = 0.dp),
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(Modifier.padding(horizontal = 14.dp, vertical = 10.dp), verticalArrangement = Arrangement.spacedBy(3.dp), content = content)
    }
}

@Composable
private fun NameAndAmount(name: String, amount: String, color: Color) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Text(name, fontWeight = FontWeight.SemiBold, color = BrandColors.TextSlate, modifier = Modifier.weight(1f),
            maxLines = 1, overflow = TextOverflow.Ellipsis)
        Text(amount, fontWeight = FontWeight.Bold, color = color)
    }
}

private fun reasonText(item: NightCountItem): String = when {
    item.reason == BreadCountReason.FALTANTE_GRUPO -> "Pan de grupo sin cobrar"
    item.reason.isNotBlank() -> BreadCountReason.label(item.reason)
    else -> "Sin razón"
}

@Composable
private fun MissingRow(item: NightCountItem) {
    ItemCard {
        NameAndAmount(item.productName, "−${item.waste.fmtTrim(1)} · Q${item.wasteValue.fmtMoney()}", BrandColors.ErrorText)
        Text(
            if (item.isGroup)
                "Esperaba ${item.expected.fmtTrim(1)}, contó ${item.counted.fmtTrim(1)}; la caja cubrió " +
                    "${item.coveredByRegister.fmtTrim(1)} y faltaron ${item.waste.fmtTrim(1)}"
            else "Esperaba ${item.expected.fmtTrim(1)}, contó ${item.counted.fmtTrim(1)}",
            style = MaterialTheme.typography.bodySmall, color = BrandColors.MutedSlate
        )
        Text(reasonText(item) + if (item.note.isNotBlank()) " · ${item.note}" else "",
            style = MaterialTheme.typography.bodySmall, color = BrandColors.TextSlate, fontWeight = FontWeight.SemiBold)
    }
}

@Composable
private fun SurplusRow(item: NightCountItem) {
    ItemCard {
        NameAndAmount(item.productName, "+${item.surplus.fmtTrim(1)} · Q${item.surplusValue.fmtMoney()}", BrandColors.TextSlate)
        Text("Esperaba ${item.expected.fmtTrim(1)}, contó ${item.counted.fmtTrim(1)}",
            style = MaterialTheme.typography.bodySmall, color = BrandColors.MutedSlate)
    }
}

@Composable
private fun CoveredRow(item: NightCountItem) {
    ItemCard {
        NameAndAmount(item.productName, "✓", BrandColors.SuccessDeep)
        Text(
            buildList {
                if (item.soldAsGroup > 0.001) add("${item.soldAsGroup.fmtTrim(1)} vendidos como grupo")
                if (item.staffBread > 0.001) add("${item.staffBread.fmtTrim(1)} de colaborador")
                if (item.restaurantBread > 0.001) add("${item.restaurantBread.fmtTrim(1)} en platillos")
            }.joinToString(" · "),
            style = MaterialTheme.typography.bodySmall, color = BrandColors.MutedSlate
        )
    }
}

package com.bakery.erp.presentation.preparations

import com.bakery.erp.ui.BrandTopAppBar

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Cake
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import com.bakery.erp.model.Permission
import com.bakery.erp.model.Preparation
import com.bakery.erp.model.PreparationUsage
import com.bakery.erp.presentation.products.baseSubtitle
import com.bakery.erp.ui.theme.BrandChip
import com.bakery.erp.ui.theme.ChipTone
import com.bakery.erp.model.canAccessBranch
import com.bakery.erp.model.hasPermission
import com.bakery.erp.presentation.auth.AuthViewModel
import com.bakery.erp.ui.AdaptiveContainer
import com.bakery.erp.ui.LoadingOverlay
import com.bakery.erp.ui.theme.BrandColors

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun PreparationListScreen(
    onNavigateBack: () -> Unit,
    onNavigateToDetail: (preparationId: String) -> Unit,
    onNavigateToForm: () -> Unit,
    /** Pastelería: masa → bizcochos → pasteles. */
    onNavigateToCakes: () -> Unit = {},
    authViewModel: AuthViewModel,
    viewModel: PreparationViewModel
) {
    val state by viewModel.uiState.collectAsState()
    val authState by authViewModel.uiState.collectAsState()
    val companyId = authState.user?.orgId ?: ""
    val canEdit = authState.user?.hasPermission(Permission.EDIT_PREPARATIONS) == true
    // Cada planta ve lo que hace ella; las que no tienen planta asignada les salen a todas.
    val visible = state.preparationList.filter { p ->
        val user = authState.user
        p.branchIds.isEmpty() || user == null || p.branchIds.any { user.canAccessBranch(it) }
    }
    val snackbarHostState = remember { SnackbarHostState() }

    LaunchedEffect(companyId) {
        if (companyId.isNotEmpty()) viewModel.loadPreparations(companyId)
    }
    LaunchedEffect(state.error) {
        state.error?.let { snackbarHostState.showSnackbar(it); viewModel.clearError() }
    }

    Box(Modifier.fillMaxSize()) {
    Scaffold(
        topBar = {
            BrandTopAppBar(
                title = { Text("Preparaciones", fontWeight = FontWeight.SemiBold) },
                navigationIcon = {
                    IconButton(onClick = onNavigateBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Volver")
                    }
                },
                actions = {
                    // Con bizcochos: el mapa de pastelería (qué pastel sale de qué bizcocho).
                    if (authState.usesBakedAhead || visible.any { it.isCounted }) {
                        androidx.compose.material3.TextButton(onClick = onNavigateToCakes) {
                            Text("Pasteles", color = MaterialTheme.colorScheme.onPrimary, fontWeight = FontWeight.Bold)
                        }
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.primary,
                    titleContentColor = MaterialTheme.colorScheme.onPrimary,
                    navigationIconContentColor = MaterialTheme.colorScheme.onPrimary
                )
            )
        },
        floatingActionButton = {
            if (canEdit) {
                FloatingActionButton(
                    onClick = onNavigateToForm,
                    containerColor = MaterialTheme.colorScheme.primary
                ) {
                    Icon(Icons.Default.Add, contentDescription = "Nueva preparación", tint = MaterialTheme.colorScheme.onPrimary)
                }
            }
        },
        snackbarHost = { SnackbarHost(snackbarHostState) }
    ) { padding ->
        Box(modifier = Modifier.fillMaxSize().padding(padding)) {
            when {
                state.isLoading && visible.isEmpty() ->
                    CircularProgressIndicator(modifier = Modifier.align(Alignment.Center))

                visible.isEmpty() ->
                    EmptyPreparationsPlaceholder()

                else -> AdaptiveContainer {
                    LazyColumn(
                        contentPadding = PaddingValues(12.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp),
                        modifier = Modifier.fillMaxSize()
                    ) {
                        // Por tipo, para que no se confunda la masa con el molde que sale de ella.
                        preparationSections(visible).forEach { section ->
                            item(key = "h_" + section.title) {
                                SectionTitle(section.title, section.hint)
                            }
                            section.rows.forEach { row ->
                                item(key = row.preparation.id) {
                                    PreparationListCard(
                                        preparation = row.preparation,
                                        nested = row.nested,
                                        onClick = { onNavigateToDetail(row.preparation.id) }
                                    )
                                }
                            }
                        }
                    }
                }
            }
        }
    }
    LoadingOverlay(visible = state.isLoading)
    }
}

/** Una fila de la lista: [nested] = bizcocho que va debajo de su masa. */
private data class PrepRow(val preparation: Preparation, val nested: Boolean = false)

private data class PrepSection(val title: String, val hint: String, val rows: List<PrepRow>)

/**
 * Pastelería (cada masa con sus bizcochos debajo), esponjas, adornos y al final las inactivas.
 * Un bizcocho cuya masa no se ve (inactiva o de otra planta) va suelto al final de Pastelería.
 */
private fun preparationSections(all: List<Preparation>): List<PrepSection> {
    val (active, inactive) = all.partition { it.active }
    fun byName(list: List<Preparation>) = list.sortedBy { it.name.lowercase() }
    val batters = byName(active.filter { it.usage == PreparationUsage.BATTER })
    val bases = byName(active.filter { it.usage == PreparationUsage.BASE })
    val batterIds = batters.map { it.id }.toSet()
    val pastry = batters.flatMap { b ->
        listOf(PrepRow(b)) + bases.filter { it.batterPreparationId == b.id }.map { PrepRow(it, nested = true) }
    } + bases.filter { it.batterPreparationId !in batterIds }.map { PrepRow(it) }
    return listOfNotNull(
        PrepSection(
            "Pastelería",
            "La MASA se bate con sus insumos. Debajo, los BIZCOCHOS que se hornean con ella: el molde que se cuenta y se guarda frío.",
            pastry
        ).takeIf { pastry.isNotEmpty() },
        PrepSection(
            "Esponjas y masa madre",
            "Se agregan a la masa del pan en el lote.",
            byName(active.filter { it.usage == PreparationUsage.DOUGH }).map { PrepRow(it) }
        ).takeIf { it.rows.isNotEmpty() },
        PrepSection(
            "Adornos y rellenos",
            "Van encima o adentro del producto, por peso.",
            byName(active.filter { it.usage == PreparationUsage.DECORATION }).map { PrepRow(it) }
        ).takeIf { it.rows.isNotEmpty() },
        PrepSection("Inactivas", "", byName(inactive).map { PrepRow(it) }).takeIf { it.rows.isNotEmpty() }
    )
}

@Composable
private fun SectionTitle(title: String, hint: String) {
    Column(Modifier.fillMaxWidth().padding(top = 8.dp, bottom = 2.dp)) {
        Text(title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, color = BrandColors.Primary)
        if (hint.isNotEmpty()) {
            Text(hint, style = MaterialTheme.typography.bodySmall, color = BrandColors.MutedSlate)
        }
    }
}

/** Qué es, en una palabra. */
private fun usageChip(p: Preparation): Pair<String, ChipTone> = when (p.usage) {
    PreparationUsage.BATTER -> "Masa" to ChipTone.BRAND
    PreparationUsage.BASE -> "Bizcocho" to ChipTone.PROGRESS
    PreparationUsage.DECORATION -> "Adorno" to ChipTone.NEUTRAL
    else -> "Esponja" to ChipTone.INFO
}

@Composable
private fun PreparationListCard(preparation: Preparation, nested: Boolean = false, onClick: () -> Unit) {
    Card(
        modifier = Modifier.fillMaxWidth().padding(start = if (nested) 28.dp else 0.dp).clickable(onClick = onClick),
        shape = RoundedCornerShape(12.dp),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        elevation = CardDefaults.cardElevation(defaultElevation = 2.dp)
    ) {
        Row(
            modifier = Modifier.fillMaxWidth().padding(14.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                modifier = Modifier
                    .size(44.dp)
                    .background(MaterialTheme.colorScheme.secondaryContainer, RoundedCornerShape(10.dp)),
                contentAlignment = Alignment.Center
            ) {
                Icon(
                    Icons.Default.Cake,
                    contentDescription = null,
                                        // El mosaico crema es el de Operaciones; el glifo va en su naranja para
                    // que la fila sea la misma ficha que se tocó en el lanzador. Los badges
                    // de al lado siguen en `onSecondaryContainer` azul: son TEXTO de 11sp y
                    // el naranja de icono se queda en 3:1, por debajo del 4.5:1 que pide.
                    tint = BrandColors.AccentIcon,
                    modifier = Modifier.size(24.dp)
                )
            }
            Spacer(Modifier.width(14.dp))
            Column(modifier = Modifier.weight(1f)) {
                Text(
                    text = preparation.name,
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                if (preparation.isCounted) {
                    // El bizcocho no tiene insumos: lo que dice es cuánta masa lleva el molde.
                    Text(
                        text = if (nested) baseSubtitle(preparation).substringAfter(" · ", "")
                            .ifEmpty { "Falta cuánta masa lleva" }
                        else baseSubtitle(preparation),
                        style = MaterialTheme.typography.labelSmall,
                        color = BrandColors.MutedSlate,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                }
                if (!preparation.active) {
                    Text(
                        text = "Inactiva",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.error
                    )
                }
            }
            val (chipText, chipTone) = usageChip(preparation)
            BrandChip(chipText, chipTone)
            if (preparation.ingredientCount > 0) {
                Spacer(Modifier.width(6.dp))
                Surface(
                    color = MaterialTheme.colorScheme.secondaryContainer,
                    shape = RoundedCornerShape(50)
                ) {
                    Text(
                        text = "${preparation.ingredientCount} insumo${if (preparation.ingredientCount != 1) "s" else ""}",
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSecondaryContainer,
                        modifier = Modifier.padding(horizontal = 8.dp, vertical = 3.dp)
                    )
                }
            }
        }
    }
}

@Composable
private fun EmptyPreparationsPlaceholder() {
    Column(
        modifier = Modifier.fillMaxSize(),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center
    ) {
        Icon(
            Icons.Default.Cake,
            contentDescription = null,
            tint = MaterialTheme.colorScheme.outline,
            modifier = Modifier.size(72.dp)
        )
        Spacer(Modifier.padding(6.dp))
        Text(
            text = "Sin preparaciones aún",
            style = MaterialTheme.typography.titleMedium,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Text(
            text = "Toca + para crear una preparación (concha, relleno, etc.)",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.outline
        )
    }
}

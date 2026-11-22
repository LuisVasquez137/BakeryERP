package com.bakery.erp.presentation.preparations

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBarDefaults
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import com.bakery.erp.model.CakeMapBase
import com.bakery.erp.model.Product
import com.bakery.erp.model.cakeMap
import com.bakery.erp.model.canAccessBranch
import com.bakery.erp.model.portionsPerBase
import com.bakery.erp.presentation.auth.AuthViewModel
import com.bakery.erp.presentation.products.ProductViewModel
import com.bakery.erp.presentation.products.baseSubtitle
import com.bakery.erp.presentation.recipes.RecipeViewModel
import com.bakery.erp.ui.AdaptiveContainer
import com.bakery.erp.ui.BrandTopAppBar
import com.bakery.erp.ui.theme.BrandChip
import com.bakery.erp.ui.theme.BrandColors
import com.bakery.erp.ui.theme.ChipTone

/**
 * Pastelería de un vistazo: masa → bizcochos → pasteles que salen de cada uno. Abajo lo que
 * quedó suelto (sin bizcocho ni receta) y lo que está en receta y bizcocho a la vez. Tocar un
 * pastel abre su producto; tocar un bizcocho, su preparación. Ver "Bizcochos" en
 * `arquitectura/catalogo.md`.
 */
@Composable
fun CakeMapScreen(
    onNavigateBack: () -> Unit,
    onOpenProduct: (productId: String) -> Unit,
    onOpenPreparation: (preparationId: String) -> Unit,
    authViewModel: AuthViewModel,
    preparationViewModel: PreparationViewModel,
    productViewModel: ProductViewModel,
    recipeViewModel: RecipeViewModel
) {
    val authState by authViewModel.uiState.collectAsState()
    val prepState by preparationViewModel.uiState.collectAsState()
    val productState by productViewModel.uiState.collectAsState()
    val recipeState by recipeViewModel.uiState.collectAsState()
    val companyId = authState.user?.orgId ?: ""

    LaunchedEffect(companyId) {
        if (companyId.isNotEmpty()) {
            preparationViewModel.loadPreparations(companyId)
            productViewModel.loadProducts(companyId)
            // Siempre fresco: acá se viene a revisar justo después de arreglar una receta.
            recipeViewModel.loadYieldIndex(companyId, force = true)
        }
    }

    val map = remember(prepState.preparationList, productState.productList, recipeState.recipeNamesByProduct, authState.user) {
        val user = authState.user
        // Cada planta ve sus bizcochos; los que no tienen planta asignada les salen a todas.
        val preps = prepState.preparationList.filter { p ->
            p.branchIds.isEmpty() || user == null || p.branchIds.any { user.canAccessBranch(it) }
        }
        cakeMap(preps, productState.productList, recipeState.recipeNamesByProduct)
    }
    val loading = (prepState.isLoading || productState.isLoading) && productState.productList.isEmpty()

    Scaffold(
        topBar = {
            BrandTopAppBar(
                title = { Text("Pastelería: masas y bizcochos", fontWeight = FontWeight.SemiBold) },
                navigationIcon = {
                    IconButton(onClick = onNavigateBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "Volver")
                    }
                },
                colors = TopAppBarDefaults.topAppBarColors(
                    containerColor = MaterialTheme.colorScheme.primary,
                    titleContentColor = MaterialTheme.colorScheme.onPrimary,
                    navigationIconContentColor = MaterialTheme.colorScheme.onPrimary
                )
            )
        }
    ) { padding ->
        AdaptiveContainer(modifier = Modifier.padding(padding)) {
            if (loading) {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { CircularProgressIndicator() }
                return@AdaptiveContainer
            }
            LazyColumn(
                Modifier.fillMaxSize(),
                contentPadding = androidx.compose.foundation.layout.PaddingValues(16.dp),
                verticalArrangement = Arrangement.spacedBy(12.dp)
            ) {
                item {
                    Text(
                        "Así se arma un pastel: la masa se bate y se echa en moldes; el bizcocho frío se " +
                            "guarda contado; cada pastel dice sobre qué bizcocho va y cuántos salen de uno. " +
                            "En el lote, los pasteles salen agrupados por su masa.",
                        style = MaterialTheme.typography.bodySmall,
                        color = BrandColors.MutedSlate
                    )
                }
                if (map.inRecipeToo.isNotEmpty()) {
                    item {
                        WarningCard(
                            title = "En receta y en bizcocho a la vez",
                            body = "La masa se descuenta dos veces y en el lote salen con el pan de la receta. " +
                                "Quítalos de \"Productos que genera\" de esa receta.",
                            rows = map.inRecipeToo.map { (p, names) -> p to "En: ${names.joinToString(", ")}" },
                            onOpenProduct = onOpenProduct
                        )
                    }
                }
                items(map.batters, key = { it.batterId }) { batter ->
                    Surface(shape = RoundedCornerShape(12.dp), color = MaterialTheme.colorScheme.surface, shadowElevation = 1.dp) {
                        Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                            Row(
                                Modifier.fillMaxWidth().clickable { onOpenPreparation(batter.batterId) },
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(Modifier.weight(1f)) {
                                    Text("MASA", style = MaterialTheme.typography.labelSmall, color = BrandColors.MutedSlate)
                                    Text(batter.batterName, style = MaterialTheme.typography.titleMedium,
                                        fontWeight = FontWeight.Bold, color = BrandColors.Primary)
                                }
                                Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = null, tint = BrandColors.Primary)
                            }
                            batter.bases.forEach { BaseBlock(it, onOpenProduct, onOpenPreparation) }
                        }
                    }
                }
                if (map.basesWithoutBatter.isNotEmpty()) {
                    item {
                        Surface(shape = RoundedCornerShape(12.dp), color = MaterialTheme.colorScheme.surface, shadowElevation = 1.dp) {
                            Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                                Text("Bizcochos sin masa", style = MaterialTheme.typography.titleMedium,
                                    fontWeight = FontWeight.Bold, color = BrandColors.AccentDeep)
                                Text("No se pueden hornear desde el lote hasta ponerles la masa y las onzas.",
                                    style = MaterialTheme.typography.bodySmall, color = BrandColors.MutedSlate)
                                map.basesWithoutBatter.forEach { BaseBlock(it, onOpenProduct, onOpenPreparation) }
                            }
                        }
                    }
                }
                if (map.looseCakes.isNotEmpty()) {
                    item {
                        WarningCard(
                            title = "Pasteles sin bizcocho (${map.looseCakes.size})",
                            body = "No tienen bizcocho ni receta: en el lote salen sueltos y no descuentan nada. " +
                                "Si van sobre bizcocho, ábrelos y prende \"¿Va sobre bizcocho?\". Si tienen masa " +
                                "propia (pie, cheesecake), ponlos en su receta.",
                            rows = map.looseCakes.map { it to "" },
                            onOpenProduct = onOpenProduct
                        )
                    }
                }
                if (map.batters.isEmpty() && map.basesWithoutBatter.isEmpty()) {
                    item {
                        Text(
                            "Todavía no hay bizcochos. En Preparaciones crea la masa (tipo \"Masa de bizcocho\") " +
                                "y después cada molde (tipo \"Bizcocho\").",
                            style = MaterialTheme.typography.bodyMedium,
                            color = BrandColors.MutedSlate
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun BaseBlock(
    block: CakeMapBase,
    onOpenProduct: (String) -> Unit,
    onOpenPreparation: (String) -> Unit
) {
    Surface(shape = RoundedCornerShape(10.dp), color = BrandColors.PrimaryContainer) {
        Column(Modifier.fillMaxWidth().padding(12.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Row(
                Modifier.fillMaxWidth().clickable { onOpenPreparation(block.base.id) },
                verticalAlignment = Alignment.CenterVertically
            ) {
                Column(Modifier.weight(1f)) {
                    Text("BIZCOCHO", style = MaterialTheme.typography.labelSmall, color = BrandColors.MutedSlate)
                    Text(block.base.name, style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.Bold, color = BrandColors.Primary)
                    Text(baseSubtitle(block.base), style = MaterialTheme.typography.labelSmall, color = BrandColors.TextSlate)
                }
                if (block.cakes.isEmpty()) BrandChip("Ningún pastel lo usa", ChipTone.ATTENTION)
            }
            if (block.cakes.isNotEmpty()) HorizontalDivider(color = BrandColors.Primary.copy(alpha = 0.12f))
            block.cakes.forEach { (product, deco) ->
                Row(
                    Modifier.fillMaxWidth().clickable { onOpenProduct(product.id) }.padding(vertical = 4.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Spacer(Modifier.width(8.dp))
                    Text(product.name, style = MaterialTheme.typography.bodyMedium,
                        fontWeight = FontWeight.Medium, modifier = Modifier.weight(1f))
                    Text(
                        when (val n = deco.portionsPerBase()) {
                            0 -> "sin porciones"
                            1 -> "1 bizcocho entero"
                            else -> "$n de 1 bizcocho"
                        },
                        style = MaterialTheme.typography.labelMedium,
                        color = BrandColors.MutedSlate
                    )
                    Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = null, tint = BrandColors.MutedSlate)
                }
            }
        }
    }
}

@Composable
private fun WarningCard(
    title: String,
    body: String,
    rows: List<Pair<Product, String>>,
    onOpenProduct: (String) -> Unit
) {
    Surface(shape = RoundedCornerShape(12.dp), color = BrandColors.AccentDeep.copy(alpha = 0.08f)) {
        Column(Modifier.fillMaxWidth().padding(14.dp), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            Text(title, style = MaterialTheme.typography.titleMedium, fontWeight = FontWeight.Bold, color = BrandColors.AccentDeep)
            Text(body, style = MaterialTheme.typography.bodySmall, color = BrandColors.TextSlate)
            rows.forEach { (p, note) ->
                Row(
                    Modifier.fillMaxWidth().clickable { onOpenProduct(p.id) }.padding(vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Column(Modifier.weight(1f)) {
                        Text(p.name, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
                        if (note.isNotEmpty()) Text(note, style = MaterialTheme.typography.labelSmall, color = BrandColors.MutedSlate)
                    }
                    Icon(Icons.AutoMirrored.Filled.KeyboardArrowRight, contentDescription = null, tint = BrandColors.AccentDeep)
                }
            }
        }
    }
}

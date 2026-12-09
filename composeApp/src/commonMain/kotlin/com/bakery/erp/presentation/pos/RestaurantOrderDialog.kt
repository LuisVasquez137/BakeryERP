package com.bakery.erp.presentation.pos

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Remove
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.bakery.erp.model.MAX_RESTAURANT_QTY
import com.bakery.erp.model.RestaurantMenuDish
import com.bakery.erp.model.RestaurantMenuOption
import com.bakery.erp.model.RestaurantOrderLine
import com.bakery.erp.ui.BrandTopAppBar
import com.bakery.erp.ui.LoadingOverlay
import com.bakery.erp.ui.ProductImage
import com.bakery.erp.ui.theme.BrandColors
import com.bakery.erp.util.fmt

/**
 * Orden del restaurante para llevar, tomada en la caja. Va a la cocina de ComandaYa como si la
 * hubiera tomado un mesero; la cuenta regresa sola al carrito y se cobra con el cobro de siempre.
 *
 * Los precios son del menú espejo y se muestran como referencia: el precio final lo pone
 * ComandaYa al crear la orden, y es el de la cuenta que llega al carrito.
 */
@Composable
fun RestaurantOrderDialog(
    state: RestaurantOrderUiState,
    onAddDish: (RestaurantMenuDish, Int, List<RestaurantMenuOption>, String) -> Unit,
    onChangeQuantity: (key: String, delta: Int) -> Unit,
    onRemoveLine: (key: String) -> Unit,
    onCustomerName: (String) -> Unit,
    onSend: () -> Unit,
    onClearDraft: () -> Unit,
    onDismissError: () -> Unit,
    onDismiss: () -> Unit
) {
    val menu = state.menu ?: return
    val branch = state.externalBranchId.orEmpty()
    var query by rememberSaveable { mutableStateOf("") }
    var categoryId by rememberSaveable { mutableStateOf<String?>(null) }
    var picking by remember { mutableStateOf<RestaurantMenuDish?>(null) }
    var showDraftOnPhone by rememberSaveable { mutableStateOf(false) }

    val categories = remember(menu) { menu.visibleCategories() }
    val dishes = remember(menu, query, categoryId) {
        val q = query.trim().lowercase()
        menu.dishes
            .filter { it.available }
            .filter { categoryId == null || it.categoryId == categoryId }
            .filter { q.isEmpty() || it.name.lowercase().contains(q) || it.description.lowercase().contains(q) }
    }
    val units = state.lines.sumOf { it.quantity }

    Dialog(
        onDismissRequest = { if (!state.isSending) onDismiss() },
        properties = DialogProperties(usePlatformDefaultWidth = false)
    ) {
        Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
            Box(Modifier.fillMaxSize()) {
                Column(Modifier.fillMaxSize()) {
                    BrandTopAppBar(
                        title = {
                            Column {
                                Text("Restaurante para llevar", fontWeight = FontWeight.SemiBold)
                                Text("Va a la cocina de ComandaYa", style = MaterialTheme.typography.labelSmall)
                            }
                        },
                        navigationIcon = {
                            IconButton(onClick = onDismiss, enabled = !state.isSending) {
                                Icon(Icons.Default.Close, "Cerrar")
                            }
                        }
                    )
                    BoxWithConstraints(Modifier.weight(1f).fillMaxWidth()) {
                        val wide = maxWidth >= 700.dp
                        if (wide) {
                            Row(Modifier.fillMaxSize()) {
                                MenuPane(
                                    modifier = Modifier.weight(1.4f).fillMaxHeight(),
                                    query = query, onQuery = { query = it },
                                    categories = categories.map { it.id to it.name },
                                    categoryId = categoryId, onCategory = { categoryId = it },
                                    dishes = dishes, branch = branch, onPick = { picking = it }
                                )
                                VerticalDivider()
                                DraftPane(
                                    modifier = Modifier.weight(1f).fillMaxHeight(),
                                    state = state, branch = branch,
                                    onChangeQuantity = onChangeQuantity, onRemoveLine = onRemoveLine,
                                    onCustomerName = onCustomerName, onSend = onSend, onClearDraft = onClearDraft
                                )
                            }
                        } else if (showDraftOnPhone) {
                            DraftPane(
                                modifier = Modifier.fillMaxSize(),
                                state = state, branch = branch,
                                onChangeQuantity = onChangeQuantity, onRemoveLine = onRemoveLine,
                                onCustomerName = onCustomerName, onSend = onSend, onClearDraft = onClearDraft,
                                onBackToMenu = { showDraftOnPhone = false }
                            )
                        } else {
                            Column(Modifier.fillMaxSize()) {
                                MenuPane(
                                    modifier = Modifier.weight(1f).fillMaxWidth(),
                                    query = query, onQuery = { query = it },
                                    categories = categories.map { it.id to it.name },
                                    categoryId = categoryId, onCategory = { categoryId = it },
                                    dishes = dishes, branch = branch, onPick = { picking = it }
                                )
                                if (units > 0) {
                                    Surface(color = BrandColors.Primary, modifier = Modifier.fillMaxWidth()) {
                                        Row(
                                            Modifier
                                                .clickable { showDraftOnPhone = true }
                                                .navigationBarsPadding()
                                                .padding(horizontal = 16.dp, vertical = 14.dp),
                                            verticalAlignment = Alignment.CenterVertically
                                        ) {
                                            Text(
                                                "$units platillo${if (units == 1) "" else "s"} · Q ${state.draftTotal.fmt(2)}",
                                                color = MaterialTheme.colorScheme.onPrimary,
                                                fontWeight = FontWeight.SemiBold,
                                                modifier = Modifier.weight(1f)
                                            )
                                            Text("Ver orden", color = MaterialTheme.colorScheme.onPrimary)
                                        }
                                    }
                                }
                            }
                        }
                    }
                }
                LoadingOverlay(visible = state.isSending, message = "Enviando a cocina…")
            }
        }
    }

    picking?.let { dish ->
        DishOptionsDialog(
            dish = dish,
            branch = branch,
            onAdd = { qty, options, note -> onAddDish(dish, qty, options, note); picking = null },
            onDismiss = { picking = null }
        )
    }

    state.error?.let { message ->
        AlertDialog(
            onDismissRequest = onDismissError,
            title = { Text("No se envió") },
            text = { Text(message) },
            confirmButton = { TextButton(onClick = onDismissError) { Text("Entendido") } }
        )
    }
}

@Composable
private fun MenuPane(
    modifier: Modifier,
    query: String,
    onQuery: (String) -> Unit,
    categories: List<Pair<String, String>>,
    categoryId: String?,
    onCategory: (String?) -> Unit,
    dishes: List<RestaurantMenuDish>,
    branch: String,
    onPick: (RestaurantMenuDish) -> Unit
) {
    Column(modifier) {
        OutlinedTextField(
            value = query,
            onValueChange = onQuery,
            leadingIcon = { Icon(Icons.Default.Search, null) },
            placeholder = { Text("Buscar platillo") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth().padding(horizontal = 12.dp, vertical = 8.dp)
        )
        LazyRow(
            contentPadding = PaddingValues(horizontal = 12.dp),
            horizontalArrangement = Arrangement.spacedBy(6.dp)
        ) {
            item {
                FilterChip(selected = categoryId == null, onClick = { onCategory(null) }, label = { Text("Todo") })
            }
            items(categories, key = { it.first }) { (id, name) ->
                FilterChip(selected = categoryId == id, onClick = { onCategory(id) }, label = { Text(name) })
            }
        }
        if (dishes.isEmpty()) {
            Text(
                "No hay platillos con ese nombre.",
                color = BrandColors.MutedSlate,
                modifier = Modifier.padding(16.dp)
            )
        }
        LazyColumn(
            contentPadding = PaddingValues(12.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
            modifier = Modifier.fillMaxSize()
        ) {
            items(dishes, key = { it.id }) { dish ->
                Card(
                    onClick = { onPick(dish) },
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Row(Modifier.padding(10.dp), verticalAlignment = Alignment.CenterVertically) {
                        ProductImage(
                            imageUrl = dish.imageUrl.ifBlank { null },
                            contentDescription = dish.name,
                            modifier = Modifier.size(52.dp).clip(RoundedCornerShape(10.dp))
                        )
                        Spacer(Modifier.width(12.dp))
                        Column(Modifier.weight(1f)) {
                            Text(dish.name, fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis)
                            if (dish.description.isNotBlank() && dish.description != ".") {
                                Text(
                                    dish.description,
                                    style = MaterialTheme.typography.bodySmall,
                                    color = BrandColors.MutedSlate,
                                    maxLines = 1,
                                    overflow = TextOverflow.Ellipsis
                                )
                            }
                        }
                        Text(
                            if (dish.needsOption) "Según opción" else "Q ${dish.priceFor(branch).fmt(2)}",
                            fontWeight = FontWeight.SemiBold,
                            color = BrandColors.Primary
                        )
                    }
                }
            }
        }
    }
}

@Composable
private fun DraftPane(
    modifier: Modifier,
    state: RestaurantOrderUiState,
    branch: String,
    onChangeQuantity: (String, Int) -> Unit,
    onRemoveLine: (String) -> Unit,
    onCustomerName: (String) -> Unit,
    onSend: () -> Unit,
    onClearDraft: () -> Unit,
    onBackToMenu: (() -> Unit)? = null
) {
    Column(modifier.padding(12.dp)) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Text(
                "Orden para llevar",
                style = MaterialTheme.typography.titleMedium,
                fontWeight = FontWeight.SemiBold,
                color = BrandColors.Primary,
                modifier = Modifier.weight(1f)
            )
            onBackToMenu?.let { TextButton(onClick = it) { Text("Agregar más") } }
        }
        OutlinedTextField(
            value = state.customerName,
            onValueChange = onCustomerName,
            label = { Text("Nombre del cliente (opcional)") },
            singleLine = true,
            modifier = Modifier.fillMaxWidth().padding(vertical = 8.dp)
        )
        if (state.lines.isEmpty()) {
            Text(
                "Tocá un platillo del menú para agregarlo.",
                color = BrandColors.MutedSlate,
                modifier = Modifier.padding(vertical = 16.dp)
            )
        }
        LazyColumn(Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(6.dp)) {
            items(state.lines, key = { it.key }) { line -> DraftLineRow(line, branch, onChangeQuantity, onRemoveLine) }
        }
        HorizontalDivider(Modifier.padding(vertical = 8.dp))
        Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
            Text("Total", style = MaterialTheme.typography.titleMedium, modifier = Modifier.weight(1f))
            Text(
                "Q ${state.draftTotal.fmt(2)}",
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.Bold,
                color = BrandColors.Primary
            )
        }
        Text(
            "Se cobra cuando la cuenta llegue al carrito (unos segundos), junto con el pan si el cliente lleva.",
            style = MaterialTheme.typography.labelSmall,
            color = BrandColors.MutedSlate,
            modifier = Modifier.padding(vertical = 6.dp)
        )
        Row(Modifier.fillMaxWidth().navigationBarsPadding(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            OutlinedButton(
                onClick = onClearDraft,
                enabled = state.lines.isNotEmpty() && !state.isSending
            ) { Text("Vaciar") }
            Button(
                onClick = onSend,
                enabled = state.lines.isNotEmpty() && !state.isSending,
                colors = ButtonDefaults.buttonColors(containerColor = BrandColors.Primary),
                modifier = Modifier.weight(1f)
            ) { Text("Enviar a cocina", fontWeight = FontWeight.SemiBold) }
        }
    }
}

@Composable
private fun DraftLineRow(
    line: RestaurantOrderLine,
    branch: String,
    onChangeQuantity: (String, Int) -> Unit,
    onRemoveLine: (String) -> Unit
) {
    Surface(shape = RoundedCornerShape(10.dp), color = BrandColors.PrimaryContainer) {
        Row(Modifier.padding(horizontal = 10.dp, vertical = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            Column(Modifier.weight(1f)) {
                Text(line.dish.name, fontWeight = FontWeight.SemiBold, maxLines = 2, overflow = TextOverflow.Ellipsis)
                val detail = (line.options.map { it.name.trim() } + listOfNotNull(line.note.ifBlank { null }))
                if (detail.isNotEmpty()) {
                    Text(detail.joinToString(" · "), style = MaterialTheme.typography.bodySmall, color = BrandColors.MutedSlate)
                }
                Text("Q ${line.total(branch).fmt(2)}", style = MaterialTheme.typography.bodySmall, color = BrandColors.Primary)
            }
            IconButton(onClick = { onChangeQuantity(line.key, -1) }) { Icon(Icons.Default.Remove, "Uno menos") }
            Text("${line.quantity}", fontWeight = FontWeight.Bold)
            IconButton(
                onClick = { onChangeQuantity(line.key, +1) },
                enabled = line.quantity < MAX_RESTAURANT_QTY
            ) { Icon(Icons.Default.Add, "Uno más") }
            IconButton(onClick = { onRemoveLine(line.key) }) { Icon(Icons.Default.Delete, "Quitar") }
        }
    }
}

@Composable
private fun DishOptionsDialog(
    dish: RestaurantMenuDish,
    branch: String,
    onAdd: (Int, List<RestaurantMenuOption>, String) -> Unit,
    onDismiss: () -> Unit
) {
    var qty by remember { mutableStateOf(1) }
    var selected by remember { mutableStateOf(setOf<String>()) }
    var note by remember { mutableStateOf("") }
    val options = dish.options.filter { it.available }
    val chosen = options.filter { it.name in selected }
    val unit = dish.priceFor(branch) + chosen.sumOf { it.additionalPrice }

    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text(dish.name) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                if (options.isNotEmpty()) {
                    Text(
                        if (dish.needsOption) "Elegí una opción (define el precio)" else "Opciones",
                        style = MaterialTheme.typography.labelLarge
                    )
                    options.forEach { opt ->
                        Row(
                            Modifier
                                .fillMaxWidth()
                                .clip(RoundedCornerShape(8.dp))
                                .clickable { selected = if (opt.name in selected) selected - opt.name else selected + opt.name }
                                .padding(vertical = 2.dp),
                            verticalAlignment = Alignment.CenterVertically
                        ) {
                            Checkbox(checked = opt.name in selected, onCheckedChange = null)
                            Text(opt.name.trim(), modifier = Modifier.weight(1f).padding(start = 8.dp))
                            if (opt.additionalPrice > 0) Text("+Q ${opt.additionalPrice.fmt(2)}", color = BrandColors.MutedSlate)
                        }
                    }
                }
                OutlinedTextField(
                    value = note,
                    onValueChange = { note = it.take(200) },
                    label = { Text("Nota para cocina (opcional)") },
                    modifier = Modifier.fillMaxWidth()
                )
                Row(verticalAlignment = Alignment.CenterVertically) {
                    Text("Cantidad", modifier = Modifier.weight(1f))
                    IconButton(onClick = { if (qty > 1) qty-- }) { Icon(Icons.Default.Remove, "Uno menos") }
                    Text("$qty", fontWeight = FontWeight.Bold)
                    IconButton(onClick = { if (qty < MAX_RESTAURANT_QTY) qty++ }) { Icon(Icons.Default.Add, "Uno más") }
                }
            }
        },
        confirmButton = {
            Button(
                onClick = { onAdd(qty, chosen, note) },
                enabled = unit > 0.0,
                colors = ButtonDefaults.buttonColors(containerColor = BrandColors.Primary)
            ) { Text("Agregar · Q ${(unit * qty).fmt(2)}") }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancelar") } }
    )
}

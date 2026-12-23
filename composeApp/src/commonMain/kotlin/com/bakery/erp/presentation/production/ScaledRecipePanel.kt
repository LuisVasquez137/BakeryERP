package com.bakery.erp.presentation.production

import androidx.compose.animation.core.RepeatMode
import androidx.compose.animation.core.animateFloat
import androidx.compose.animation.core.infiniteRepeatable
import androidx.compose.animation.core.rememberInfiniteTransition
import androidx.compose.animation.core.tween
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.KeyboardArrowDown
import androidx.compose.runtime.Composable
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.material.icons.automirrored.filled.MenuBook
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.foundation.border
import com.bakery.erp.util.fmt
import com.bakery.erp.util.fmtTrim
import com.bakery.erp.util.formatBakerWeight
import kotlinx.coroutines.launch
import com.bakery.erp.ui.theme.BrandColors.Primary as PrimaryBlue
import com.bakery.erp.ui.theme.BrandColors.Accent as OrangeAccent
import com.bakery.erp.ui.theme.BrandColors.Ivory
import com.bakery.erp.ui.theme.BrandColors

private fun formatWeight(grams: Double): String = formatBakerWeight(grams)

/** "≈ 6 u" / "≈ 10.6 u" — lo que el panadero cuenta, al lado de lo que pesa. */
private fun formatCount(qty: Double, unit: String): String {
    // "yemas"/"claras" se leen tal cual: el panadero cuenta yemas, no huevos.
    val label = when (unit) { "docena" -> "doc"; "unidad", "" -> "u"; else -> unit }
    return "≈ ${qty.fmtTrim(1)} $label"
}

/** "28 g" → ("28", "g"). Separa el número de la unidad para poder darles
 *  estilos distintos (número grande y en negrita, unidad chica y suave) sin
 *  tener que separarlos con espacio extra — el contraste es de tipografía, no
 *  de distancia. */
private fun splitWeightParts(formatted: String): Pair<String, String> {
    val idx = formatted.lastIndexOf(' ')
    return if (idx <= 0) formatted to "" else formatted.substring(0, idx) to formatted.substring(idx + 1)
}


@Composable
fun ScaledRecipePanel(
    view: ScaledRecipeView,
    modifier: Modifier = Modifier,
    onClose: (() -> Unit)? = null,
    /**
     * `false` cuando el panel va DENTRO de otra lista que ya scrollea (la hoja de
     * ajustes de producción lo pinta en un `item()` de su `LazyColumn`).
     *
     * No es cosmético: un componente con `verticalScroll` dentro de un `item()` recibe
     * altura máxima infinita y Compose lanza `IllegalStateException` en el measure —
     * la pantalla se cae entera al dibujar, no al tocar nada. Con `false` el scroll lo
     * hace la lista de afuera, que es lo correcto: dos scrolls anidados en el mismo eje
     * dejan al usuario adivinando cuál se va a mover.
     */
    scrollable: Boolean = true,
    /** Controles dentro de la tarjeta de una parte (las ollas de la masa y del recado). */
    sectionExtra: @Composable ColumnScope.(section: String) -> Unit = {},
    headerExtra: @Composable ColumnScope.() -> Unit = {}
) {
    val sponge = view.sponge
    val hasSponge = sponge != null
    val scrollState = rememberScrollState()
    val coroutineScope = rememberCoroutineScope()
    var showSteps by remember(view.productName) { mutableStateOf(false) }
    if (showSteps) {
        RecipeStepsDialog(recipeName = view.productName, steps = view.steps, onDismiss = { showSteps = false })
    }

    Box(modifier = modifier.fillMaxWidth().background(Ivory)) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .then(if (scrollable) Modifier.verticalScroll(scrollState) else Modifier)
                .padding(20.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            // ── Card de masa: arriba de todo, nombre en blanco y grande, libras
            // debajo más chico — es lo primero que el panadero necesita ver, antes
            // de la esponja o la tabla. ──────────────────────────────────────────
            Surface(
                shape = RoundedCornerShape(10.dp),
                color = PrimaryBlue,
                modifier = Modifier.fillMaxWidth()
            ) {
                Box(modifier = Modifier.fillMaxWidth()) {
                    Row(
                        modifier = Modifier.padding(16.dp).padding(end = if (onClose != null) 32.dp else 0.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(12.dp)
                    ) {
                        Column(modifier = Modifier.weight(1f)) {
                            Text(
                                view.productName,
                                style = MaterialTheme.typography.headlineSmall,
                                fontWeight = FontWeight.Bold,
                                color = Color.White
                            )
                            Text(
                                view.batchLabel
                                    ?: "${formatWeight(view.totalDoughGrams)} de masa total  ·  ${view.totalDoughGrams.fmt(0)} g",
                                style = MaterialTheme.typography.bodySmall,
                                color = Color.White.copy(alpha = 0.82f),
                                modifier = Modifier.padding(top = 4.dp)
                            )
                        }
                        // Instrucciones a la DERECHA del nombre, no debajo: debajo empujaba la
                        // tabla de ingredientes hacia abajo y le quitaba alto a la receta.
                        if (view.steps.isNotEmpty()) {
                            Surface(
                                onClick = { showSteps = true },
                                shape = RoundedCornerShape(50),
                                color = Color.White
                            ) {
                                Row(
                                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 8.dp),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp)
                                ) {
                                    Icon(
                                        Icons.AutoMirrored.Filled.MenuBook,
                                        contentDescription = null,
                                        tint = PrimaryBlue,
                                        modifier = Modifier.size(20.dp)
                                    )
                                    Text(
                                        "Instrucciones (${view.steps.size})",
                                        style = MaterialTheme.typography.labelLarge,
                                        fontWeight = FontWeight.Bold,
                                        color = PrimaryBlue,
                                        maxLines = 1
                                    )
                                }
                            }
                        }
                    }
                    if (onClose != null) {
                        IconButton(
                            onClick = onClose,
                            modifier = Modifier.align(Alignment.TopEnd).padding(6.dp).size(32.dp)
                        ) {
                            Icon(Icons.Default.Close, contentDescription = "Cerrar", tint = Color.White)
                        }
                    }
                }
            }

            // ── Esponja: debajo de la card de masa — es decisión del panadero, no
            // de la encargada, así que vive junto al resto de controles del lote. ─
            headerExtra()
            if (hasSponge && sponge != null) {
                Surface(
                    shape = RoundedCornerShape(8.dp),
                    color = BrandColors.AccentDeep.copy(alpha = 0.10f),
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.padding(12.dp), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                        Text(
                            "Con esponja activa: ${sponge.preparationName}",
                            style = MaterialTheme.typography.labelMedium,
                            fontWeight = FontWeight.SemiBold,
                            color = BrandColors.AccentDeep
                        )
                        Text(
                            "Usa ${formatWeight(sponge.gramsUsed)} de esponja. El sistema descuenta los ingredientes que ya trae.",
                            style = MaterialTheme.typography.labelSmall,
                            color = BrandColors.AccentDeep
                        )
                    }
                }
            }

            // ── Tabla de ingredientes: solo cantidad y nombre — zebra striping
            // para no perder la fila al bajar. ────────────────────────────────
            // Receta en partes (masa y recado del pache, nov 2026): una tarjeta por parte con
            // su rótulo arriba, así la pachera prepara la masa sin mezclarla con el recado (el
            // agua y la sal de cada una se leen por separado). Se agrupa por nombre de parte y
            // no por filas seguidas: si una receta vieja quedó con el orden revuelto, la parte
            // sigue saliendo una sola vez.
            val quantityTitle = if (view.batchLabel != null) "Cantidad" else "A pesar"
            val sections = view.rows.groupBy { it.section }
            if (sections.keys.any { it.isNotEmpty() }) {
                sections.entries.forEachIndexed { i, (name, rows) ->
                    RecipeSectionCard(
                        title = name.ifEmpty { "Otros" },
                        number = i + 1,
                        count = rows.size,
                        quantityTitle = quantityTitle,
                        rows = rows,
                        extra = { sectionExtra(name) }
                    )
                }
            } else {
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = Color.White,
                    shadowElevation = 1.dp,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column(modifier = Modifier.fillMaxWidth()) {
                        IngredientHeader(quantityTitle)
                        HorizontalDivider(color = BrandColors.DividerGray)
                        view.rows.forEachIndexed { idx, row ->
                            if (idx > 0) HorizontalDivider(color = Color(0xFFF0F0F0))
                            IngredientRow(row = row, zebra = idx % 2 == 1)
                        }
                    }
                }
            }

            // ── Adornos ──────────────────────────────────────────────────────────
            if (view.decorations.isNotEmpty()) {
                Text(
                    if (view.batchLabel != null) "Relleno" else "Adornos",
                    style = MaterialTheme.typography.titleSmall,
                    fontWeight = FontWeight.Bold,
                    color = PrimaryBlue,
                    modifier = Modifier.padding(top = 4.dp)
                )
                Surface(
                    shape = RoundedCornerShape(10.dp),
                    color = Color.White,
                    shadowElevation = 1.dp,
                    modifier = Modifier.fillMaxWidth()
                ) {
                    Column {
                        view.decorations.forEachIndexed { idx, dec ->
                            Row(
                                modifier = Modifier.fillMaxWidth().padding(12.dp),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Column(modifier = Modifier.weight(1f)) {
                                    Text(dec.preparationName, style = MaterialTheme.typography.bodyMedium, fontWeight = FontWeight.Medium)
                                    Text(
                                        if (dec.totalUnits > 0.0) "Del inventario de bizcochos, el más viejo"
                                        else if (dec.totalPieces > 0.0) "${com.bakery.erp.model.piecesLabel(dec.piecesPerUnit)} por pieza"
                                        else "${dec.gramsPerUnit.fmt(1)} g/unidad",
                                        style = MaterialTheme.typography.labelSmall,
                                        color = Color.Gray
                                    )
                                }
                                Text(
                                    if (dec.totalUnits > 0.0) dec.totalUnits.fmtTrim(2)
                                    else if (dec.totalPieces > 0.0) com.bakery.erp.model.piecesLabel(kotlin.math.ceil(dec.totalPieces))
                                    else formatWeight(dec.totalGrams),
                                    style = MaterialTheme.typography.bodyLarge,
                                    fontWeight = FontWeight.Bold,
                                    color = PrimaryBlue
                                )
                            }
                            if (idx < view.decorations.lastIndex) HorizontalDivider(color = Color(0xFFF0F0F0))
                        }
                    }
                }
            }

            Spacer(modifier = Modifier.height(12.dp))
        }

        // ── Indicador de scroll: aparece solo si la receta no cabe entera en
        // lo que se ve y todavía queda algo abajo; desaparece al llegar al
        // final. Tocarlo baja de una vez hasta el fondo. ─────────────────────
        // Sin scroll propio no hay nada que indicar: la receta se ve entera dentro de
        // la lista de afuera, y el botón bajaría un scroll que no existe.
        val canScrollMore = scrollable &&
            scrollState.maxValue > 0 && scrollState.value < scrollState.maxValue - 4
        if (canScrollMore) {
            val infiniteTransition = rememberInfiniteTransition(label = "scrollHint")
            val bounce by infiniteTransition.animateFloat(
                initialValue = 0f,
                targetValue = 7f,
                animationSpec = infiniteRepeatable(tween(650), RepeatMode.Reverse),
                label = "scrollHintBounce"
            )
            Surface(
                onClick = { coroutineScope.launch { scrollState.animateScrollTo(scrollState.maxValue) } },
                shape = CircleShape,
                color = PrimaryBlue,
                shadowElevation = 6.dp,
                modifier = Modifier
                    .align(Alignment.BottomEnd)
                    .padding(16.dp)
                    .size(46.dp)
                    .offset(y = bounce.dp)
            ) {
                Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Icon(
                        Icons.Default.KeyboardArrowDown,
                        contentDescription = "Sigue más receta abajo",
                        tint = Color.White
                    )
                }
            }
        }
    }
}

/**
 * Una parte de la receta ("Masa", "Recado", "Para envolver") en su propia tarjeta: franja azul
 * con el número de paso y el nombre en grande, y debajo sus ingredientes.
 */
@Composable
private fun RecipeSectionCard(
    title: String,
    number: Int,
    count: Int,
    quantityTitle: String,
    rows: List<ScaledRecipeRow>,
    extra: @Composable ColumnScope.() -> Unit = {}
) {
    Surface(
        shape = RoundedCornerShape(10.dp),
        color = Color.White,
        shadowElevation = 1.dp,
        modifier = Modifier.fillMaxWidth()
    ) {
        Column(modifier = Modifier.fillMaxWidth()) {
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .background(PrimaryBlue)
                    .padding(horizontal = 14.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(10.dp)
            ) {
                Box(
                    modifier = Modifier.size(28.dp).background(Color.White, CircleShape),
                    contentAlignment = Alignment.Center
                ) {
                    Text(
                        "$number",
                        style = MaterialTheme.typography.titleSmall,
                        fontWeight = FontWeight.ExtraBold,
                        color = PrimaryBlue
                    )
                }
                Text(
                    title.uppercase(),
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.ExtraBold,
                    color = Color.White,
                    modifier = Modifier.weight(1f)
                )
                Text(
                    if (count == 1) "1 ingrediente" else "$count ingredientes",
                    style = MaterialTheme.typography.labelMedium,
                    color = Color.White.copy(alpha = 0.85f)
                )
            }
            extra()
            IngredientHeader(quantityTitle)
            HorizontalDivider(color = BrandColors.DividerGray)
            rows.forEachIndexed { idx, row ->
                if (idx > 0) HorizontalDivider(color = Color(0xFFF0F0F0))
                IngredientRow(row = row, zebra = idx % 2 == 1)
            }
        }
    }
}

@Composable
private fun IngredientHeader(quantityTitle: String) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(Color(0xFFF6F4EE))
            .padding(horizontal = 14.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            quantityTitle,
            style = MaterialTheme.typography.labelMedium,
            fontWeight = FontWeight.Bold,
            color = PrimaryBlue,
            modifier = Modifier.width(QUANTITY_COLUMN_WIDTH)
        )
        Text(
            "Ingrediente",
            style = MaterialTheme.typography.labelMedium,
            fontWeight = FontWeight.Bold,
            color = PrimaryBlue,
            modifier = Modifier.weight(1f)
        )
    }
}

@Composable
private fun IngredientRow(row: ScaledRecipeRow, zebra: Boolean) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .background(if (zebra) Color(0xFFF6F6F4) else Color.Transparent)
            .padding(horizontal = 14.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        // Cantidad primero y más grande: es el dato que el panadero necesita
        // leer de un vistazo. Antes iba al final de la fila y en letra chica.
        Column(modifier = Modifier.width(QUANTITY_COLUMN_WIDTH)) {
            val (weightNumber, weightUnit) = splitWeightParts(row.displayQuantity ?: formatWeight(row.finalGrams))
            Row(verticalAlignment = Alignment.Bottom) {
                Text(
                    weightNumber,
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.ExtraBold,
                    color = PrimaryBlue,
                    modifier = Modifier.alignByBaseline()
                )
                if (weightUnit.isNotEmpty()) {
                    Spacer(Modifier.width(5.dp))
                    WeightUnitLabel(number = weightNumber, unit = weightUnit, modifier = Modifier.alignByBaseline())
                }
            }
            if (row.gramsFromSponge > 0.0) {
                Text(
                    row.spongeNote.ifEmpty { "receta ${row.totalGrams.fmt(0)}g − esp. ${row.gramsFromSponge.fmt(0)}g" },
                    style = MaterialTheme.typography.labelSmall,
                    color = Color.Gray
                )
            }
            // El huevo se cuenta, no se pesa: el peso es el dato exacto, esto es
            // la lectura práctica en la mesa de trabajo.
            if (row.countEquivalent != null && row.countEquivalent > 0.0) {
                Text(
                    formatCount(row.countEquivalent, row.countUnit),
                    style = MaterialTheme.typography.labelSmall,
                    color = BrandColors.AccentDeep
                )
            }
        }
        Row(modifier = Modifier.weight(1f), verticalAlignment = Alignment.CenterVertically) {
            // Espacio de ancho fijo para la estrella, siempre presente aunque no
            // sea base: así el nombre arranca en la misma columna en toda la
            // tabla, en vez de correrse a la derecha solo en las filas base.
            Box(modifier = Modifier.width(16.dp), contentAlignment = Alignment.Center) {
                if (row.isBase) {
                    Text("★", color = BrandColors.AccentDeep, style = MaterialTheme.typography.labelMedium, fontWeight = FontWeight.Bold)
                }
            }
            // Negrita y tamaño uniforme para TODOS los ingredientes, no solo el
            // base — la estrella ya distingue el base, no hace falta que además
            // se vea distinto en tamaño.
            Text(
                row.ingredientName,
                // Un poco más grande que bodyLarge (16sp) con interlineado apretado: si el nombre
                // parte en dos renglones, la fila crece lo menos posible.
                style = MaterialTheme.typography.bodyLarge.copy(fontSize = 18.sp, lineHeight = 21.sp),
                fontWeight = FontWeight.Bold,
                color = PrimaryBlue
            )
        }
    }
}

/** Ancho de la columna de cantidad (encabezado y filas): cabe "12.25" + la etiqueta "LIBRAS". */
private val QUANTITY_COLUMN_WIDTH = 140.dp

private enum class WeightUnitKind(val singular: String, val plural: String) {
    POUND("LIBRA", "LIBRAS"), OUNCE("ONZA", "ONZAS"), GRAM("GRAMO", "GRAMOS")
}

private fun weightUnitKind(unit: String): WeightUnitKind? = when (unit.lowercase().trimEnd('.')) {
    "lb", "lbs", "libra", "libras" -> WeightUnitKind.POUND
    "oz", "onza", "onzas" -> WeightUnitKind.OUNCE
    "g", "gr", "grs", "gramo", "gramos" -> WeightUnitKind.GRAM
    else -> null
}

/**
 * La unidad como etiqueta con la palabra completa, no "lb"/"oz" sueltos: los panaderos
 * confundían libras con onzas porque ambas eran dos letras chicas al lado del número. Cada
 * unidad se distingue por TRES cosas a la vez, así no depende solo del color:
 * - la palabra: LIBRAS / ONZAS / GRAMOS (formas muy distintas entre sí);
 * - el relleno: libras azul sólido, onzas naranja sólido, gramos solo contorno gris;
 * - el peso visual: la libra (lo que más pesa en la masa) es la más fuerte.
 * No se agranda ni se pone en negrita grande: se confundiría con el número.
 * Lo que no es peso (u., lt, manojo) sigue como antes: texto suave, sin etiqueta.
 */
@Composable
private fun WeightUnitLabel(number: String, unit: String, modifier: Modifier = Modifier) {
    val kind = weightUnitKind(unit)
    if (kind == null) {
        Text(
            unit,
            style = MaterialTheme.typography.bodyMedium,
            fontWeight = FontWeight.SemiBold,
            color = BrandColors.MutedSlate,
            modifier = modifier
        )
        return
    }
    val (fill, ink) = when (kind) {
        WeightUnitKind.POUND -> PrimaryBlue to Color.White
        WeightUnitKind.OUNCE -> BrandColors.AccentDeep to Color.White
        WeightUnitKind.GRAM -> Color.Transparent to BrandColors.MutedSlate
    }
    val shape = RoundedCornerShape(4.dp)
    Text(
        if (number.trim() == "1") kind.singular else kind.plural,
        style = MaterialTheme.typography.labelSmall.copy(letterSpacing = 0.3.sp),
        fontWeight = FontWeight.ExtraBold,
        color = ink,
        maxLines = 1,
        modifier = modifier
            .background(fill, shape)
            .then(if (kind == WeightUnitKind.GRAM) Modifier.border(1.5.dp, BrandColors.MutedSlate, shape) else Modifier)
            .padding(horizontal = 5.dp, vertical = 2.dp)
    )
}

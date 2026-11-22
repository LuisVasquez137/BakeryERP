package com.bakery.erp.model

/*
 * Cómo se arma un pastel, en un solo lugar (ver "Bizcochos" en `arquitectura/catalogo.md`):
 *
 *   Masa de bizcocho (BATTER) → Bizcocho / molde (BASE, se cuenta) → Pastel (producto)
 *
 * El pastel dice sobre qué bizcocho va y cuántos salen de uno. La masa la pone el bizcocho: el
 * pastel NO va en "Productos que genera" de ninguna receta (se descontaría dos veces).
 */

/** Es el bizcocho del pastel (no un adorno): por el número, o porque la preparación es un molde. */
fun ProductDecoration.isCakeBase(basesById: Map<String, Preparation>): Boolean =
    isCounted || (preparationId.isNotEmpty() && basesById[preparationId]?.isCounted == true)

/** Lo que el pastel lleva de bizcocho (normalmente uno). */
fun Product.cakeBases(basesById: Map<String, Preparation>): List<ProductDecoration> =
    decorations.filter { it.isCakeBase(basesById) }

/** "Porciones por bizcocho" que se muestran: 1 = pastel entero, 24 = porción de plancha. */
fun ProductDecoration.portionsPerBase(): Int =
    if (unitsPerProduct > 0.0) kotlin.math.round(1.0 / unitsPerProduct).toInt() else 0

/**
 * Pide pastel o porción de bizcocho: se hace en la planta, con inventario propio. Las porciones
 * que se cortan en tienda ([Product.portionOfProductId]) y las bolsas/cajitas no.
 */
val Product.isCakeCandidate: Boolean
    get() = active && isInHouseProduced && portionOfProductId.isEmpty() && stockFromProductId.isEmpty() &&
        category == "Pastelería"

/** Qué le falta o le sobra a un pastel para salir bien en producción. */
enum class CakeIssue {
    /** Va sobre bizcocho y además está en una receta: la masa se descontaría dos veces. */
    BASE_AND_RECIPE,
    /** Pastelería sin bizcocho ni receta: sale suelto en el lote y no descuenta masa. */
    NO_BASE_NO_RECIPE,
    /** El bizcocho que lleva no tiene masa (o no tiene onzas): no se puede hornear. */
    BASE_UNCONFIGURED
}

fun cakeIssues(
    product: Product,
    basesById: Map<String, Preparation>,
    recipeNames: List<String>
): Set<CakeIssue> {
    val bases = product.cakeBases(basesById)
    val issues = mutableSetOf<CakeIssue>()
    if (bases.isNotEmpty() && recipeNames.isNotEmpty()) issues += CakeIssue.BASE_AND_RECIPE
    if (bases.isEmpty() && recipeNames.isEmpty() && product.isCakeCandidate) issues += CakeIssue.NO_BASE_NO_RECIPE
    if (bases.any { d ->
            val b = basesById[d.preparationId]
            b == null || b.batterPreparationId.isEmpty() || b.batterGramsPerUnit <= 0.0
        }
    ) issues += CakeIssue.BASE_UNCONFIGURED
    return issues
}

/**
 * La línea con el bizcocho que el pastel lleva HOY. El lote copia los adornos al crearse; si
 * después le ponen (o le cambian) el bizcocho al pastel, la línea no se enteraba y el pastel
 * salía suelto. Los adornos por peso se quedan como estaban (llevan el lote de relleno ya
 * elegido); solo el bizcocho se pone al día. Sin producto (pedido especial) no se toca.
 */
fun ProductionLotLine.withLiveCakeBases(product: Product?, basesById: Map<String, Preparation>): ProductionLotLine {
    if (product == null || isSpecial) return this
    val live = product.cakeBases(basesById).filter { it.isCounted }.map {
        ProductionLotDecoration(
            preparationId = it.preparationId,
            preparationName = it.preparationName,
            unitsPerProduct = it.unitsPerProduct
        )
    }
    val current = decorationsSnapshot.filter { it.isCounted }
    if (current.map { it.preparationId to it.unitsPerProduct } == live.map { it.preparationId to it.unitsPerProduct }) return this
    return copy(decorationsSnapshot = decorationsSnapshot.filterNot { it.isCounted } + live)
}

/** Un bizcocho con los pasteles que salen de él. */
data class CakeMapBase(val base: Preparation, val cakes: List<Pair<Product, ProductDecoration>>)

/** Una masa con sus bizcochos. */
data class CakeMapBatter(val batterId: String, val batterName: String, val bases: List<CakeMapBase>)

/** Todo el árbol de pastelería, más lo que quedó suelto o mal puesto. */
data class CakeMap(
    val batters: List<CakeMapBatter>,
    /** Bizcochos sin masa: no se pueden hornear hasta configurarlos. */
    val basesWithoutBatter: List<CakeMapBase>,
    /** Pasteles de Pastelería sin bizcocho ni receta. */
    val looseCakes: List<Product>,
    /** Pasteles con bizcocho y además en una receta (pastel → recetas). */
    val inRecipeToo: List<Pair<Product, List<String>>>
)

fun cakeMap(
    preparations: List<Preparation>,
    products: List<Product>,
    recipeNamesByProduct: Map<String, List<String>>
): CakeMap {
    val active = preparations.filter { it.active }
    val bases = active.filter { it.isCounted }
    val basesById = bases.associateBy { it.id }
    val battersById = active.filter { it.usage == PreparationUsage.BATTER }.associateBy { it.id }
    val activeProducts = products.filter { it.active }
    fun cakesOf(base: Preparation) = activeProducts.flatMap { p ->
        p.decorations.filter { it.preparationId == base.id && it.isCakeBase(basesById) }.map { p to it }
    }.sortedBy { it.first.name.lowercase() }

    val withBatter = bases.filter { it.batterPreparationId.isNotEmpty() }
    val batters = withBatter.groupBy { it.batterPreparationId }.map { (batterId, bs) ->
        CakeMapBatter(
            batterId = batterId,
            batterName = battersById[batterId]?.name ?: bs.first().batterPreparationName,
            bases = bs.sortedBy { it.name.lowercase() }.map { CakeMapBase(it, cakesOf(it)) }
        )
    }.sortedBy { it.batterName.lowercase() }
    val noBatter = bases.filter { it.batterPreparationId.isEmpty() }
        .sortedBy { it.name.lowercase() }.map { CakeMapBase(it, cakesOf(it)) }
    val loose = activeProducts.filter {
        it.isCakeCandidate && it.cakeBases(basesById).isEmpty() && recipeNamesByProduct[it.id].isNullOrEmpty()
    }.sortedBy { it.name.lowercase() }
    val twice = activeProducts.mapNotNull { p ->
        val names = recipeNamesByProduct[p.id].orEmpty()
        if (names.isNotEmpty() && p.cakeBases(basesById).isNotEmpty()) p to names else null
    }.sortedBy { it.first.name.lowercase() }
    return CakeMap(batters, noBatter, loose, twice)
}

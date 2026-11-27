package com.bakery.erp.model

import com.bakery.erp.util.fmtTrim

/**
 * Pedir, mandar y recibir por bolsa / cajita (24 nov 2026). Lo que se embolsa en la planta
 * (espumillas, chiquiadores, galletas, rosca de panela, piedras) se pide por presentación porque
 * a las sucursales se les hacía difícil pensar en unidades ("¿100 espumillas son cuántas
 * cajitas?"). El INVENTARIO sigue en unidades del pan base: una sola existencia de la que salen
 * la bolsa de 5 y la cajita de 13 al venderse (`Product.stockFromProductId`). Estas cuentas solo
 * traducen lo que la persona dice en bolsas a las unidades que se guardan, y guardan la etiqueta
 * para que la otra punta lea lo mismo. Tests en `PackCountTest`.
 */
data class PackOption(
    /** Id del producto presentación (la "cajita x13"). */
    val productId: String,
    /** "cajita x13". */
    val label: String,
    /** Unidades del pan base que lleva una. */
    val unitsPerPack: Double
)

/** Cuántas de una presentación. */
data class PackCount(
    val productId: String,
    val label: String,
    val unitsPerPack: Double,
    val count: Double
) {
    val units: Double get() = count * unitsPerPack
}

/**
 * Las presentaciones activas de [baseId], de la más grande a la más chica (la cajita primero:
 * es la que se cuenta primero en la mesa). Vacío si el pan no tiene presentaciones.
 */
fun packOptionsFor(baseId: String, products: List<Product>): List<PackOption> =
    products.filter { it.active && it.isPresentation && it.stockFromProductId == baseId }
        .sortedByDescending { it.stockUnitsPerSale }
        .map { PackOption(it.id, packLabelOf(it), it.stockUnitsPerSale) }

/** Mapa pan base → sus presentaciones, solo de los que tienen. */
fun packOptionsByBase(products: List<Product>): Map<String, List<PackOption>> =
    products.filter { it.active && it.isPresentation }
        .map { it.stockFromProductId }.distinct()
        .associateWith { packOptionsFor(it, products) }
        .filterValues { it.isNotEmpty() }

/** "cajita x13" (la unidad del producto + cuántas lleva). */
fun packLabelOf(presentation: Product): String =
    "${presentation.unit.ifBlank { "bolsa" }.lowercase()} x${presentation.stockUnitsPerSale.fmtTrim(2)}"

/** Unidades del pan base que suman estas presentaciones más [looseUnits] sueltas. */
fun packTotalUnits(packs: List<PackCount>, looseUnits: Double = 0.0): Double =
    packs.sumOf { it.units } + looseUnits

/**
 * "2 cajita x13 + 4 bolsa x5 + 3 sueltas". Las que van en 0 no se escriben. Vacío si no hay
 * nada.
 */
fun packsLabel(packs: List<PackCount>, looseUnits: Double = 0.0): String {
    val parts = packs.filter { it.count > 0.0 }.map { "${it.count.fmtTrim(0)} ${it.label}" } +
        (if (looseUnits > 0.0) listOf("${looseUnits.fmtTrim(0)} ${if (looseUnits == 1.0) "suelta" else "sueltas"}") else emptyList())
    return parts.joinToString(" + ")
}

/** [counts] = productId de la presentación → cuántas. Las que no están o van en 0 se omiten. */
fun packCountsOf(options: List<PackOption>, counts: Map<String, Int>): List<PackCount> =
    options.mapNotNull { o ->
        val n = counts[o.productId] ?: 0
        if (n <= 0) null else PackCount(o.productId, o.label, o.unitsPerPack, n.toDouble())
    }

/**
 * Las presentaciones con las que se puede escribir una línea: las del catálogo y, si una ya no
 * está (la borraron después de pedir), la que trae la línea, para poder leerla igual.
 */
fun packOptionsWith(catalog: List<PackOption>, stored: List<PackCount>): List<PackOption> =
    catalog + stored.filter { s -> catalog.none { it.productId == s.productId } }
        .map { PackOption(it.productId, it.label, it.unitsPerPack) }

/**
 * Cómo se guarda en Firestore: un texto por línea (GitLive no guarda listas de objetos y una
 * línea puede llevar varias presentaciones). "id\tetiqueta\tunidades\tcuántas" separadas por
 * salto de línea.
 */
fun encodePacks(packs: List<PackCount>): String =
    packs.filter { it.count > 0.0 }.joinToString("\n") {
        listOf(it.productId, it.label.replace('\t', ' ').replace('\n', ' '), it.unitsPerPack.toString(), it.count.toString())
            .joinToString("\t")
    }

fun decodePacks(text: String): List<PackCount> =
    text.split('\n').mapNotNull { row ->
        val f = row.split('\t')
        if (f.size < 4) return@mapNotNull null
        val per = f[2].toDoubleOrNull() ?: return@mapNotNull null
        val n = f[3].toDoubleOrNull() ?: return@mapNotNull null
        if (per <= 0.0 || n <= 0.0) null else PackCount(f[0], f[1], per, n)
    }

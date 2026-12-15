package com.bakery.erp.model

/**
 * Una compra de un ítem (insumo, suministro o reventa) para su historial de precios.
 * Se arma de las facturas: no hay colección aparte que mantener, y una factura corregida
 * corrige su historial sola.
 */
data class PriceHistoryEntry(
    val purchaseId: String,
    val date: Long,
    val supplierName: String,
    val branchName: String,
    val line: PurchaseLine
)

/** [change] = contra la compra anterior de la MISMA presentación (positivo = subió). */
data class PriceHistoryRow(val entry: PriceHistoryEntry, val change: Double?)

/**
 * Presentación de la línea para comparar precios. Por formato cuando lo hay (el saco de 50 lb
 * de Gabriel); si no, proveedor + descripción: la caja de 24 y la unidad suelta no se comparan.
 */
private fun PriceHistoryEntry.presentationKey(): String =
    line.formatId.ifEmpty { "${supplierName.lowercase()}|${line.packageDescription.lowercase()}" }

/**
 * Del más nuevo al más viejo, cada compra con su diferencia contra la anterior de la misma
 * presentación. Se calcula del historial y no de [PurchaseLine.previousPackageCost] para que
 * también diga algo en las facturas anteriores al snapshot.
 */
fun List<PriceHistoryEntry>.withPriceChanges(): List<PriceHistoryRow> {
    val last = HashMap<String, Double>()
    return sortedBy { it.date }.map { e ->
        val key = e.presentationKey()
        val price = e.line.packageCost
        val prev = last[key]
        if (price > 0.0) last[key] = price
        val diff = if (prev != null && price > 0.0) price - prev else null
        PriceHistoryRow(e, diff?.takeIf { kotlin.math.abs(it) >= PRICE_CHANGE_EPSILON })
    }.reversed()
}

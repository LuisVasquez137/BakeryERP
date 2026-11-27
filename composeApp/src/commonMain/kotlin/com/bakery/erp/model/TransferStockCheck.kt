package com.bakery.erp.model

import com.bakery.erp.util.fmtTrim
import kotlin.math.max

/**
 * Revisión de existencia antes de enviar un traslado (27 nov 2026).
 *
 * Caso real: Bombero mandó a Calvario 4 Pan Tostado Molde Integral antes de que salieran del
 * horno. El saldo quedó en −4, el conteo de la noche lo "corrigió" con +4 sin decir nada y los
 * moldes que se tostaron nunca bajaron. El inventario del día es aproximado hasta el conteo, así
 * que no se bloquea todo lo que no cuadra; se distinguen dos casos:
 *
 * - **Está en un lote abierto de la planta** (se está horneando o tostando): se retiene. Hay que
 *   esperar a que el panadero lo cuente al cerrar el lote, porque ahí entra al inventario.
 * - **Cualquier otra diferencia**: se confirma con el saldo a la vista. Lo que se manda de más
 *   queda escrito en la línea ([StockTransferLine.sentWithoutStock]).
 */
data class TransferStockShort(
    val itemId: String,
    val itemName: String,
    val unit: String,
    val sending: Double,
    /** Saldo del origen al revisar (puede venir negativo). */
    val onHand: Double,
    /** Lo que trae un lote abierto de la planta (en lo que sale del lote), 0 = ninguno. */
    val inLot: Double = 0.0,
    /** "Turno noche del 26/11". */
    val lotLabel: String = ""
) {
    /** Lo que se manda sin tenerlo en el sistema. */
    val missing: Double get() = sending - max(onHand, 0.0)
    val isInOpenLot: Boolean get() = inLot > 0.004
}

/** Lo que viene en un lote abierto de la planta, por producto. */
data class OpenLotOutput(val productId: String, val quantity: Double, val lotLabel: String)

/**
 * Las líneas que mandan más de lo que el origen tiene. [productStock] y [ingredientStock] son el
 * saldo del origen por id, en la misma unidad que [StockTransferLine.quantity].
 */
fun transferStockShorts(
    lines: List<StockTransferLine>,
    productStock: Map<String, Double>,
    ingredientStock: Map<String, Double>,
    openLots: List<OpenLotOutput> = emptyList()
): List<TransferStockShort> = lines.filter { it.quantity > 0.004 }.mapNotNull { l ->
    val onHand = if (l.kind == StockTransferItemKind.PRODUCT) productStock[l.itemId] ?: 0.0
        else ingredientStock[l.itemId] ?: 0.0
    if (l.quantity <= onHand + 0.004) return@mapNotNull null
    val lots = if (l.kind == StockTransferItemKind.PRODUCT) openLots.filter { it.productId == l.itemId } else emptyList()
    TransferStockShort(
        itemId = l.itemId, itemName = l.itemName, unit = l.unit, sending = l.quantity, onHand = onHand,
        inLot = lots.sumOf { it.quantity },
        lotLabel = lots.map { it.lotLabel }.distinct().joinToString(", ")
    )
}

/**
 * Por qué no se puede enviar todavía, o null: algo de lo que falta se está haciendo en un lote
 * abierto. Hay que esperar a que se cuente al cerrar el lote.
 */
fun transferHoldMessage(originName: String, shorts: List<TransferStockShort>): String? {
    val held = shorts.filter { it.isInOpenLot }
    if (held.isEmpty()) return null
    return held.joinToString("\n") { s ->
        "$originName tiene ${max(s.onHand, 0.0).fmtTrim(1)} ${s.itemName}; hay ${s.inLot.fmtTrim(1)} " +
            "en el lote (${s.lotLabel})."
    } + "\nEnvíalo cuando el panadero los cuente al cerrar el lote: ahí entran al inventario."
}

/** El aviso para confirmar un envío de más (sin lote que lo explique). */
fun transferConfirmMessage(originName: String, shorts: List<TransferStockShort>): String =
    shorts.joinToString("\n") { s ->
        "${s.itemName}: $originName tiene ${s.onHand.fmtTrim(1)} y se mandan ${s.sending.fmtTrim(1)}" +
            (if (s.unit.isNotBlank()) " ${s.unit.lowercase()}" else "")
    } + "\n¿Ya lo tienes en la mano? Si salió del horno o se transformó y no se registró, regístralo " +
        "primero. Si lo mandas así, queda anotado en el traslado y el conteo de la noche lo marcará para revisar."

/** Las líneas con lo que se mandó sin existencia anotado. */
fun List<StockTransferLine>.withSentWithoutStock(shorts: List<TransferStockShort>): List<StockTransferLine> =
    map { l ->
        val s = shorts.firstOrNull { it.itemId == l.itemId }
        l.copy(sentWithoutStock = s?.missing?.coerceAtLeast(0.0) ?: 0.0)
    }

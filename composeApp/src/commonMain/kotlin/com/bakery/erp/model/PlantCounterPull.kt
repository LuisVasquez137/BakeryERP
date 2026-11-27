package com.bakery.erp.model

/**
 * El pan que se queda en la propia planta (oct 2026). Detalle en `arquitectura/distribucion.md`,
 * "Sacar a tienda y el cuadre del resto".
 *
 * En el empaque primero se cuenta lo de las sucursales, porque el piloto espera. Mientras
 * tanto, si hay clientes en el mostrador de la planta, se saca pan a la venta. Eso se anotaba
 * en un papelito y el punto de venta vendía en negativo hasta que se cerraba la nota de la
 * planta. Al final, cuando ya salió el piloto, se cuenta lo que quedó.
 *
 * Con esto, cada vez que se saca pan a la tienda entra al inventario en ese momento
 * ([DispatchNoteLine.counterPulledQuantity]). Al cerrar la nota de la planta se cuenta lo que
 * quedó en el estante, y el sistema lo compara con el conteo del panadero:
 * contó el panadero − se fue a las sucursales − ya está en tienda = debería quedar.
 */

/** La nota que la planta se manda a sí misma: el pan de su propio mostrador. */
val DispatchNote.isSelfDispatch: Boolean
    get() = originBranchId.isNotEmpty() && originBranchId == destinationBranchId

/**
 * Lo que falta entrar al inventario de la planta al cerrar su nota: lo que se quedó, menos lo
 * que ya entró al sacarlo a la tienda. Nunca negativo: lo sacado ya está en la tienda.
 */
fun DispatchNoteLine.stockStillToEnter(): Double =
    (packedQuantity - counterPulledQuantity).coerceAtLeast(0.0)

/**
 * ¿Se puede aplicar este movimiento de lo sacado a tienda? [delta] negativo es una corrección
 * (se tecleó de más). Devuelve el error para mostrar, o null si se puede.
 */
fun DispatchNoteLine.counterPullError(delta: Double): String? = when {
    delta == 0.0 -> "La cantidad no puede ser cero"
    counterPulledQuantity + delta < -1e-9 ->
        "En la tienda solo hay ${counterPulledQuantity.toInt()} de $productName sacados de este empaque"
    else -> null
}

/**
 * El cuadre de un pan en la planta.
 *
 * @property bakerCount lo bueno que contó el panadero en el lote (pedido + de más). Null
 *   mientras no termine de contar: sin ese número no hay contra qué comparar.
 * @property sentToBranches lo empacado para las demás sucursales del turno.
 * @property pulledToCounter lo que ya se sacó a la tienda de la planta.
 */
data class PlantRemainder(
    val bakerCount: Double?,
    val sentToBranches: Double,
    val pulledToCounter: Double
) {
    /** Lo que debería seguir en el estante. Null si el panadero todavía no contó. */
    val expectedOnRack: Double?
        get() = bakerCount?.let { (it - sentToBranches - pulledToCounter).coerceAtLeast(0.0) }

    /**
     * Diferencia del conteo final contra el panadero: positivo = sobra, negativo = falta.
     * Null si no hay conteo del panadero.
     */
    fun differenceFor(countedOnRack: Double): Double? =
        bakerCount?.let { countedOnRack + pulledToCounter + sentToBranches - it }
}

/**
 * Arma el cuadre de [productId] en la planta [plantId] con las notas y las líneas de lote del
 * turno.
 *
 * El panadero cuenta por lote, y un pan puede salir en más de un lote del turno: se suman. Si
 * alguna línea de ese pan todavía no se contó, el cuadre queda sin conteo del panadero en vez
 * de comparar contra la mitad.
 */
fun plantRemainderFor(
    productId: String,
    plantId: String,
    notes: List<DispatchNote>,
    lotLines: List<ProductionLotLine>
): PlantRemainder {
    val lines = lotLines.filter { it.productId == productId }
    val counted = lines.isNotEmpty() && lines.none { it.producedQuantity <= 0.0 && it.plannedQuantity > 0.0 }
    val live = notes.filter { it.originBranchId == plantId && it.status != DispatchStatus.CANCELLED }
    return PlantRemainder(
        bakerCount = if (counted) lines.sumOf { it.physicalGoodCount() } else null,
        sentToBranches = live.filterNot { it.isSelfDispatch }
            .sumOf { n -> n.lines.filter { it.productId == productId }.sumOf { it.packedQuantity } },
        pulledToCounter = live.filter { it.isSelfDispatch }
            .sumOf { n -> n.lines.filter { it.productId == productId }.sumOf { it.counterPulledQuantity } }
    )
}

/** Lo que se escribe como razón de la línea de la planta al contar el resto. */
fun plantRemainderReason(difference: Double?): String? = when {
    difference == null || kotlin.math.abs(difference) < 0.5 -> null
    difference < 0 -> "Faltan ${(-difference).toInt()} contra el conteo del horno"
    else -> "Sobran ${difference.toInt()} contra el conteo del horno"
}

/**
 * Cuánto pan de [productId] le puede dar la planta, de más, a la nota [targetNoteId] sin
 * quitárselo a otra sucursal (26 nov 2026: lo que la encargada deja de más para llenar bandejas
 * se iba al pedido de la tienda de la planta y repartirlo después pedía traslados).
 *
 * Sale de la nota propia de la planta mientras su estante no se haya contado: dárselo a una
 * sucursal no escribe nada en la planta, el cuadre ya lo resta (`sentToBranches`). Con el conteo
 * del panadero = lo horneado − lo que les toca a las demás sucursales − lo que ya va de más a
 * otras − lo que le toca a ésta − lo sacado a tienda. Sin conteo, se toma el pedido de la tienda
 * de la planta (ahí cae el redondeo a bandejas) menos lo sacado y lo ya dado de más.
 *
 * Null si la planta no tiene ese pan en su nota o su estante ya se contó (entonces la nota de la
 * planta ya es un donante normal, con su empacado).
 */
fun plantRackSpareFor(
    productId: String,
    targetNoteId: String,
    notes: List<DispatchNote>,
    bakerCount: Double?
): Double? {
    val plantLine = notes.firstOrNull { it.isSelfDispatch }?.lines?.find { it.productId == productId }
        ?: return null
    if (plantLine.packedQuantity > 0.0) return null
    val branchLines = notes.filter { !it.isSelfDispatch }
        .mapNotNull { n -> n.lines.find { it.productId == productId }?.let { n.id to it } }
    val target = branchLines.find { it.first == targetNoteId }?.second
    val others = branchLines.filter { it.first != targetNoteId }.map { it.second }
    val spare = if (bakerCount != null) {
        bakerCount - others.sumOf { maxOf(it.packedQuantity, it.requestedQuantity) } -
            (target?.requestedQuantity ?: 0.0) - plantLine.counterPulledQuantity
    } else {
        plantLine.requestedQuantity - plantLine.counterPulledQuantity -
            others.sumOf { (it.packedQuantity - it.requestedQuantity).coerceAtLeast(0.0) }
    }
    return spare.coerceAtLeast(0.0)
}

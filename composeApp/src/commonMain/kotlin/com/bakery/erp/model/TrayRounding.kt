package com.bakery.erp.model

import kotlin.math.roundToInt

/**
 * Cuánto le falta o le sobra al total consolidado de un pan para llegar a bandejas completas
 * (nov 2026). El panadero hornea por bandeja: "28 bandejas + 5 sueltos" de francés es una
 * bandeja a medias que nadie quiere hornear. Antes de mandar el pedido a producción la
 * encargada de la planta completa la bandeja (o quita los sueltos) y la diferencia la absorbe
 * el pedido de la tienda de la misma planta (Bombero → tienda Bombero, Calvario → Calvario),
 * que es la que tiene el pan en la mano y no depende del camión.
 *
 * Solo aplica a los productos con [Product.unitsPerTray] configurado; los demás no tienen
 * "bandeja" y se mandan tal cual.
 */
data class TrayRounding(
    val unitsPerTray: Int,
    val total: Int,
    /** Bandejas completas que ya salen. */
    val fullTrays: Int,
    /** Lo que queda suelto (1..unitsPerTray-1). */
    val loose: Int
) {
    /** Unidades a sumar para cerrar la bandeja a medias. */
    val toAdd: Int get() = unitsPerTray - loose
    /** Unidades a quitar para quedarse en las bandejas completas. */
    val toRemove: Int get() = loose
    /** Lo más cerca: quitar si los sueltos son menos de media bandeja. */
    val removeIsCloser: Boolean get() = toRemove <= toAdd
}

/** null si el producto no lleva bandeja, si no hay nada pedido o si ya cuadra en bandejas. */
fun trayRoundingOf(total: Double, unitsPerTray: Int): TrayRounding? {
    if (unitsPerTray <= 0) return null
    val units = total.roundToInt()
    if (units <= 0) return null
    val loose = units % unitsPerTray
    if (loose == 0) return null
    return TrayRounding(unitsPerTray, units, units / unitsPerTray, loose)
}

/** "+55 por la planta para completar bandeja" / "−5 por la planta para completar bandeja". */
fun trayRoundingLabel(units: Int): String =
    "${if (units > 0) "+" else "−"}${kotlin.math.abs(units)} por la planta para completar bandeja"

/**
 * Texto del aviso a la tienda: "Francés +55, Pirujo −5". Solo las líneas que la planta ajustó.
 * Vacío si no hay ninguna.
 */
fun trayAdjustmentSummary(lines: List<ProductionOrderLine>): String =
    lines.filter { it.trayRoundingUnits != 0 }.joinToString(", ") { l ->
        "${l.productName} ${if (l.trayRoundingUnits > 0) "+" else "−"}${kotlin.math.abs(l.trayRoundingUnits)}"
    }

/** Id fijo del aviso por pedido: volver a mandar a producción no duplica el aviso. */
fun trayAdjustmentNotificationId(orderId: String): String = "bandejas_$orderId"

/**
 * Cómo se lee una cantidad en bandejas y tiras (nov 2026): "5 band. + 2 tiras + 3 sueltos".
 * Lo que no llena bandeja se cuenta en tiras si el pan tiene [Product.unitsPerStrip]; los
 * sueltos son lo que no completa ni una tira. Sin bandeja ni tira devuelve null (el número
 * en unidades ya lo dice todo).
 */
fun packBreakdownLabel(qty: Int, unitsPerTray: Int, unitsPerStrip: Int = 0): String? {
    if (qty <= 0 || (unitsPerTray <= 0 && unitsPerStrip <= 0)) return null
    val trays = if (unitsPerTray > 0) qty / unitsPerTray else 0
    var rest = if (unitsPerTray > 0) qty % unitsPerTray else qty
    val strips = if (unitsPerStrip > 0) rest / unitsPerStrip else 0
    if (unitsPerStrip > 0) rest %= unitsPerStrip
    val parts = buildList {
        if (trays > 0) add("$trays band.")
        if (strips > 0) add(if (strips == 1) "1 tira" else "$strips tiras")
        if (rest > 0) add(if (rest == 1) "1 suelto" else "$rest sueltos")
    }
    return parts.joinToString(" + ")
}

/** "52 tiras + 3" — el total en tiras, como lo pide la sucursal. null si no aplica. */
fun stripCountLabel(qty: Int, unitsPerStrip: Int): String? {
    if (qty <= 0 || unitsPerStrip <= 0) return null
    val strips = qty / unitsPerStrip
    val rest = qty % unitsPerStrip
    return buildString {
        append(if (strips == 1) "1 tira" else "$strips tiras")
        if (rest > 0) append(" + $rest")
    }
}

/**
 * Un pan que la planta ya ajustó para cuadrar bandejas, visto en el consolidado para poder
 * corregirlo si se equivocaron: deshacerlo o irse a una bandeja más o una menos.
 */
data class TrayAdjustment(
    /** Lo que lleva sumado (+) o quitado (−) la planta. Deshacer = aplicar lo contrario. */
    val units: Int,
    /** Total del día entre todas las sucursales, ya ajustado. */
    val total: Int,
    val unitsPerTray: Int,
    /** Lo que la tienda de la planta tiene pedido para sí, ya ajustado. */
    val storeOwnUnits: Int
) {
    /** Dejar el pan en cero no es corregir una bandeja: para eso está "No hacer". */
    val canRemoveTray: Boolean get() = unitsPerTray in 1 until total && storeOwnUnits >= unitsPerTray
    val canAddTray: Boolean get() = unitsPerTray > 0
}

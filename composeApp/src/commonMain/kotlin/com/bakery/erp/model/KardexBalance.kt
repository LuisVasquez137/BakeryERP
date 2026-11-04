package com.bakery.erp.model

/**
 * Un renglón del Kardex en tabla: lo que había antes del movimiento y lo que quedó después.
 *
 * Los movimientos no guardan el saldo (el cobro del POS descuenta con sumas en el servidor y
 * sin internet, así que no conoce el saldo al escribir), por eso se reconstruye sumando el
 * historial completo desde el primer movimiento.
 */
data class KardexRow(
    val movement: FinishedStockMovement,
    val before: Double,
    val after: Double
)

data class KardexTable(
    /** Del más nuevo al más viejo, como se muestra. */
    val rows: List<KardexRow>,
    /** Suma de todo el historial. */
    val kardexBalance: Double,
    /**
     * Existencia guardada − suma del Kardex. Distinto de 0 = el saldo se movió sin dejar
     * renglón (no debería pasar); la pantalla lo avisa en vez de esconderlo.
     */
    val unexplained: Double
)

/**
 * [movements] puede venir en cualquier orden y debe ser el historial COMPLETO del producto en la
 * sucursal: con uno parcial, "había" arranca en 0 y no sirve. Empates de hora (el conteo escribe
 * venta y merma con el mismo `createdAt`) conservan el orden de llegada.
 */
fun buildKardexTable(movements: List<FinishedStockMovement>, storedStock: Double?): KardexTable {
    var balance = 0.0
    val ascending = movements.withIndex()
        .sortedWith(compareBy({ it.value.createdAt }, { it.index }))
        .map { (_, m) ->
            val before = balance
            balance += m.quantity
            KardexRow(m, before, balance)
        }
    val gap = if (storedStock == null) 0.0 else storedStock - balance
    return KardexTable(
        rows = ascending.asReversed(),
        kardexBalance = balance,
        unexplained = if (kotlin.math.abs(gap) < 0.0001) 0.0 else gap
    )
}

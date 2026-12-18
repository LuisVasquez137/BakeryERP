package com.bakery.erp.model

import kotlin.math.roundToInt

/**
 * Deja cada turno en bandejas completas (18 dic 2026). El consolidado ya obliga a que el día
 * cuadre en bandejas, pero el reparto da mitad y mitad por sucursal y las volvía a partir:
 * 600 conchitas (15 bandejas de 40) salían 332 + 268.
 *
 * Solo se mueve pan de la **tienda de la planta** ([plantOrderIds]), que no depende del camión:
 * a las demás sucursales les llega lo mismo en cada viaje. Se va a la bandeja más cercana y, si
 * la tienda no tiene de dónde mover, a la otra. Si tampoco alcanza se devuelve el reparto tal
 * cual y la pantalla lo muestra a medias para decidirlo a mano.
 *
 * Con una sola bandeja en el día no hay nada que partir: va entera al turno A (primer viaje),
 * salvo que alguna sucursal solo pueda recibirla en el segundo. La exclusión de turno manda: lo
 * que un turno no hornea ya viene entero del otro lado y aquí no se toca.
 *
 * @param allocationA reparto de partida, `orderId → unidades en el turno A`.
 * @param pinnedA encargos declarados para el primer viaje: ese pedido no se mueve.
 * @param restrictedTrip sucursales que solo reciben en un viaje (`orderId → viaje`).
 * @return el reparto del turno A; el B sigue siendo lo pedido menos esto.
 */
fun trayAlignedAllocationA(
    allocationA: Map<String, Double>,
    orderRequested: Map<String, Double>,
    unitsPerTray: Int,
    plantOrderIds: Set<String>,
    pinnedA: Map<String, Double> = emptyMap(),
    restrictedTrip: Map<String, Int> = emptyMap(),
    allowedInA: Boolean = true,
    allowedInB: Boolean = true
): Map<String, Double> {
    if (unitsPerTray <= 0 || !allowedInA || !allowedInB) return allocationA
    val requested = orderRequested.filterValues { it > 0.0 }
    val total = requested.values.sum().roundToInt()
    val inA = allocationA.values.sum().roundToInt()
    // Si el día no cuadra, ningún reparto puede dejar los dos turnos completos.
    if (total <= 0 || total % unitsPerTray != 0 || inA % unitsPerTray == 0) return allocationA

    if (total == unitsPerTray) {
        val needsA = requested.keys.any {
            restrictedTrip[it] == DISPATCH_TRIP_FIRST || (it !in restrictedTrip && (pinnedA[it] ?: 0.0) > 0.0)
        }
        val needsB = requested.keys.any {
            restrictedTrip[it] == DISPATCH_TRIP_SECOND || (it !in restrictedTrip && pinnedA[it] == 0.0)
        }
        return when {
            // Una la necesita temprano y otra no puede recibirla temprano: lo decide la encargada.
            needsA && needsB -> allocationA
            needsB -> orderRequested.mapValues { 0.0 }
            else -> orderRequested
        }
    }

    val movable = plantOrderIds.filter { it in requested && it !in pinnedA && it !in restrictedTrip }
    val loose = inA % unitsPerTray
    // Positivo = pasa de B a A. En empate, al turno A: sale más temprano.
    val options = listOf(unitsPerTray - loose, -loose).sortedBy { kotlin.math.abs(it) }
    for (delta in options) {
        val room = movable.associateWith { id ->
            val a = allocationA[id] ?: 0.0
            if (delta > 0) (requested.getValue(id) - a) else a
        }
        if (room.values.sum() < kotlin.math.abs(delta)) continue
        val result = allocationA.toMutableMap()
        var left = kotlin.math.abs(delta).toDouble()
        for ((id, available) in room) {
            val take = minOf(left, available.coerceAtLeast(0.0))
            result[id] = (result[id] ?: 0.0) + (if (delta > 0) take else -take)
            left -= take
            if (left <= 0.0) break
        }
        return result
    }
    return allocationA
}

/** Lo que "Completar todas las bandejas" propone para un pan. */
data class TrayProposal(
    val rounding: TrayRounding,
    /** Unidades que la tienda de la planta pidió para sí: lo más que se le puede quitar. */
    val storeOwnUnits: Int
) {
    val canRemove: Boolean get() = rounding.fullTrays > 0 && storeOwnUnits >= rounding.toRemove

    /**
     * Ajuste sugerido: el más cercano que se pueda hacer. `0` = que decida la encargada, cuando
     * lo único posible es sumar más de media bandeja (8 pedidos de una de 40): ahí la opción
     * sensata puede ser "No hacer", y hornear 32 de más no se decide solo.
     */
    val suggestedDelta: Int get() = when {
        rounding.removeIsCloser && canRemove -> -rounding.toRemove
        rounding.toAdd * 2 <= rounding.unitsPerTray -> rounding.toAdd
        else -> 0
    }
}

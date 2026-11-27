package com.bakery.erp.model

import kotlinx.datetime.TimeZone
import kotlinx.datetime.toLocalDateTime
import kotlin.time.Instant

/**
 * Un solo envío para la sucursal que recibe en un solo viaje.
 *
 * Pacajá solo recibe en el 2º viaje ([Branch.receivesOnlyInTrip]), pero Bombero le hornea
 * en los dos turnos: 2 o 3 panes salen de noche (el turno de día no los hace) y el resto de
 * día. Cada lote arma su propia nota — y así tiene que ser por dentro: la nota está amarrada
 * a su lote (empaque por turno, cuadre de la planta, ajustar pedido, anular). Lo que no tiene
 * sentido es que la sucursal reciba, firme y cuente DOS despachos que llegaron en el mismo
 * camión. Este archivo decide qué notas son un mismo envío y cómo se ven juntas; los
 * documentos se siguen confirmando cada uno por su camino.
 *
 * **Se configura con el mismo ajuste de la sucursal** ("¿En qué viaje recibe el pan?"): si
 * recibe en uno solo, todo lo de esa planta y ese día le llega en un despacho. No hay un
 * interruptor aparte porque no existe el caso de recibir en un viaje y querer dos despachos.
 *
 * No se juntan: notas a clientes, paches (tienen su propio flujo y su chip), la nota de la
 * propia planta, ni notas canceladas. Plantas distintas = camiones distintos = envíos aparte.
 *
 * Lógica pura, con tests en `MergedShipmentTest`.
 */

/** Las notas de un envío y cómo se muestran juntas. [display] lleva el id de [anchor]. */
data class Shipment(
    val display: DispatchNote,
    val members: List<DispatchNote>
) {
    val isMerged: Boolean get() = members.size > 1
    val memberIds: List<String> get() = members.map { it.id }
}

/**
 * Llave del envío al que pertenece la nota, o null si la nota va sola.
 *
 * @param onlyTrip [Branch.receivesOnlyInTrip] de la sucursal destino.
 */
fun DispatchNote.shipmentKey(onlyTrip: Int, tz: TimeZone = TimeZone.currentSystemDefault()): String? {
    if (onlyTrip != DISPATCH_TRIP_FIRST && onlyTrip != DISPATCH_TRIP_SECOND) return null
    if (isForCustomer || isPacheria) return null
    if (originBranchId.isEmpty() || originBranchId == destinationBranchId) return null
    if (status == DispatchStatus.CANCELLED) return null
    val day = Instant.fromEpochMilliseconds(productionDate).toLocalDateTime(tz).date
    return "$originBranchId|$destinationBranchId|$day"
}

/** Avance de una nota en el camino, para elegir la "más atrasada" de un envío. */
private fun DispatchNote.progressRank(): Int = when (status) {
    DispatchStatus.DRAFT -> 0
    DispatchStatus.READY -> 1
    DispatchStatus.IN_TRANSIT -> 2
    DispatchStatus.ARRIVED -> 3
    else -> 4
}

/**
 * Agrupa [notes] en envíos, conservando el orden de la primera nota de cada uno.
 *
 * @param onlyTripOf `destinationBranchId → receivesOnlyInTrip`.
 */
fun groupShipments(
    notes: List<DispatchNote>,
    onlyTripOf: (destinationBranchId: String) -> Int,
    tz: TimeZone = TimeZone.currentSystemDefault()
): List<Shipment> {
    val keyed = notes.map { it to it.shipmentKey(onlyTripOf(it.destinationBranchId), tz) }
    val byKey = keyed.filter { it.second != null }.groupBy({ it.second!! }, { it.first })
    val emitted = mutableSetOf<String>()
    return keyed.mapNotNull { (note, key) ->
        when {
            key == null -> Shipment(note, listOf(note))
            key in emitted -> null
            else -> {
                emitted += key
                combineShipment(byKey.getValue(key))
            }
        }
    }
}

/**
 * Une las notas de un envío en una sola para mostrar. Manda la nota más atrasada: si lo de
 * noche ya está listo y lo de día sigue en empaque, el envío está "en empaque" — no puede
 * salir hasta que esté todo. Esa misma nota es el [Shipment.display]`.id`, así tocar la
 * tarjeta lleva a donde está el trabajo pendiente (la matriz de empaque de ESE turno).
 */
fun combineShipment(members: List<DispatchNote>): Shipment {
    require(members.isNotEmpty())
    if (members.size == 1) return Shipment(members.single(), members)
    // Por turno: primero lo que se horneó antes (noche), así las líneas salen en ese orden.
    val ordered = members.sortedBy { it.createdAt }
    val anchor = ordered.minWith(compareBy<DispatchNote> { it.progressRank() }.thenBy { it.createdAt })
    val allTerminal = ordered.all { it.progressRank() == 4 }
    val status = when {
        !allTerminal -> anchor.status
        ordered.any { it.status == DispatchStatus.DELIVERED_WITH_DISCREPANCY } -> DispatchStatus.DELIVERED_WITH_DISCREPANCY
        else -> DispatchStatus.DELIVERED
    }
    val lines = ordered.flatMap { it.lines }
    val display = anchor.copy(
        status = status,
        shiftName = ordered.map { it.shiftName }.filter { it.isNotBlank() }.distinct().joinToString(" + "),
        lines = lines,
        lineCount = ordered.sumOf { it.lineCount },
        plannedUnits = ordered.sumOf { it.plannedUnits },
        packedUnits = ordered.sumOf { it.packedUnits },
        basketsSent = ordered.sumOf { it.basketsSent },
        basketsReceived = if (ordered.all { it.basketsReceived == null }) null
            else ordered.sumOf { it.basketsReceived ?: 0 },
        totalValueWholesale = ordered.sumOf { it.totalValueWholesale },
        hasDiscrepancy = ordered.any { it.hasDiscrepancy },
        hasPriceMissing = ordered.any { it.hasPriceMissing },
        stockPending = ordered.any { it.stockPending },
        dispatchedAt = ordered.mapNotNull { it.dispatchedAt }.minOrNull(),
        arrivedAt = ordered.mapNotNull { it.arrivedAt }.maxOrNull(),
        receivedAt = if (allTerminal) ordered.mapNotNull { it.receivedAt }.maxOrNull() else null
    )
    return Shipment(display, ordered)
}

/**
 * Paradas de una hoja de reparto: en un mismo camión, todas las notas de la planta para una
 * sucursal son una sola parada, tenga o no la sucursal restringido el viaje (si alguien
 * arrastró a mano lo de noche al 2º viaje, igual se baja todo en la misma puerta).
 */
fun groupRunStops(notes: List<DispatchNote>, tz: TimeZone = TimeZone.currentSystemDefault()): List<Shipment> =
    groupShipments(notes, { DISPATCH_TRIP_FIRST }, tz)

/**
 * Reparte las canastas que llegaron entre las notas de un envío, para firmar cada una.
 * Cada nota recibe las suyas en orden; si faltaron, el faltante cae en las últimas (no se
 * sabe de cuál turno era la canasta perdida, y el total del envío es lo que cuenta). Si
 * llegaron de más, el sobrante va a la última.
 */
fun splitBasketsArrived(sentPerNote: List<Int>, arrived: Int): List<Int> {
    if (sentPerNote.isEmpty()) return emptyList()
    var left = arrived.coerceAtLeast(0)
    val out = sentPerNote.map { sent ->
        val take = minOf(sent.coerceAtLeast(0), left)
        left -= take
        take
    }.toMutableList()
    if (left > 0) out[out.lastIndex] += left
    return out
}

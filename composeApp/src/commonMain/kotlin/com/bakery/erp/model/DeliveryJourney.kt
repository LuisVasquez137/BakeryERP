package com.bakery.erp.model

import com.bakery.erp.util.fmtTrim
import kotlin.math.abs

/**
 * "Recorrido del pan": lo que una sucursal le pidió a una planta, paso por paso, hasta que
 * entró a su inventario. Es el encabezado del reporte "Pedido vs. recibido" (nov 2026).
 *
 * El dueño tenía cada dato por separado (pedido, empaque, reparto, conteo, Kardex) y no
 * veía en qué paso se perdía el pan de una sucursal. Aquí los seis pasos siguen al MISMO
 * pan, así que la diferencia entre uno y el siguiente es una pérdida (o un ajuste) real:
 *
 *   ① Pedido → ② En el lote → ③ Empacado → ④ Canastas → ⑤ Contado → ⑥ Entró al inventario
 *
 * El conteo de la noche NO es un paso de esta cadena: mezcla lo que ya había en la tienda,
 * las ventas y las mermas, y como paso ⑦ diría "faltaron 30" cuando se vendieron. Va
 * aparte, como cuadre de la tienda (ver `BreadAudit.kt`).
 *
 * Cada paso compara solo contra lo que ya pasó por él: lo que sigue sin empacar o sin
 * contar es "pendiente", no faltante. Lógica pura, tests en `DeliveryJourneyTest`.
 */
enum class JourneyStepKind { ORDERED, IN_LOT, PACKED, BASKETS, COUNTED, IN_STOCK }

/**
 * Cómo quedó un paso.
 * - [SHORT] faltó pan (lo que hay que ir a buscar).
 * - [EXTRA] sobró.
 * - [ADJUSTED] cambió por una decisión, no por una pérdida (la planta redondeó a bandejas,
 *   "No hacer", un traspaso entre sucursales, una nota cancelada).
 * - [PENDING] todavía no pasó todo por aquí.
 * - [NO_DATA] no hay con qué afirmar nada (notas sin canastas anotadas).
 */
enum class JourneyTone { OK, SHORT, EXTRA, ADJUSTED, PENDING, NO_DATA }

/** Un producto que cambió en un paso, con los motivos que anotó la gente. */
data class JourneyProduct(
    val productId: String,
    val productName: String,
    /** Con signo: negativo = faltó en este paso. */
    val diff: Double,
    val reasons: List<String> = emptyList(),
    /** Turnos donde cambió ("Noche", "Día"); vacío en una planta de un turno. */
    val shifts: List<String> = emptyList()
)

/** A qué documento lleva un paso desde la hoja de detalle. */
enum class JourneyLinkKind { ORDER, LOT, NOTE, RUN }

/** "Ver pedido", "Ver lote · Noche": el documento de donde sale el número del paso. */
data class JourneyLink(val kind: JourneyLinkKind, val id: String, val label: String)

/** Quién hizo qué en un paso: "Empacó · María Angélica · Noche". */
data class JourneyPerson(val role: String, val name: String, val shiftName: String = "")

/**
 * Un paso visto en UN turno de la planta. Bombero hornea de noche y de día: sin esto un
 * "Empacado −8" no decía de cuál, ni quién empacó cada uno.
 */
data class ShiftSlice(
    val shiftId: String,
    val shiftName: String,
    val units: Double?,
    val diff: Double,
    val tone: JourneyTone,
    val people: List<JourneyPerson> = emptyList(),
    val basketsSent: Int = 0,
    val basketsReceived: Int = 0,
    val note: String = ""
)

/** Una parte de la diferencia de un paso: "No alcanzó la producción −8". */
data class JourneyCause(val label: String, val units: Double, val isLoss: Boolean)

data class JourneyStep(
    val kind: JourneyStepKind,
    val title: String,
    /** Unidades que pasaron por este paso; null en [JourneyStepKind.BASKETS], que cuenta canastas. */
    val units: Double?,
    /** Contra el paso anterior, solo sobre lo que ya pasó por este. Negativo = faltó. */
    val diff: Double = 0.0,
    /** Lo que todavía no pasa por aquí (sin empacar, en camino, sin contar). */
    val pending: Double = 0.0,
    val tone: JourneyTone = JourneyTone.OK,
    val causes: List<JourneyCause> = emptyList(),
    val products: List<JourneyProduct> = emptyList(),
    /** Quién hizo qué en este paso. Lo llena solo quien puede verlo. */
    val people: List<JourneyPerson> = emptyList(),
    /** El mismo paso por turno, solo cuando la planta mandó en más de uno. */
    val byShift: List<ShiftSlice> = emptyList(),
    /** Documentos de este paso, para abrirlos desde la hoja. */
    val links: List<JourneyLink> = emptyList(),
    /** Solo canastas. */
    val basketsSent: Int = 0,
    val basketsReceived: Int = 0,
    /** Una línea de contexto: "2 notas sin contar", "falta cargar 1 nota". */
    val note: String = ""
)

data class DeliveryJourney(val steps: List<JourneyStep>) {
    /** El primer paso donde faltó pan: ahí se empieza a buscar. */
    val firstBreak: JourneyStep? get() = steps.firstOrNull { it.tone == JourneyTone.SHORT }
    /** Lo que faltó en toda la cadena (sin ajustes ni traspasos). */
    val totalLost: Double
        get() = steps.sumOf { s -> s.causes.filter { it.isLoss && it.units < 0 }.sumOf { it.units } }
}

private const val EPS = 0.001
private fun Double.isZero() = abs(this) <= EPS

private fun isCountedStatus(status: String) =
    status == DispatchStatus.DELIVERED || status == DispatchStatus.DELIVERED_WITH_DISCREPANCY

private fun isShippedStatus(status: String) =
    status != DispatchStatus.DRAFT && status != DispatchStatus.CANCELLED

/** Suma con signo por producto, con los motivos que trajo cada línea. */
private class ProductDiffs {
    private val diffs = linkedMapOf<String, Double>()
    private val names = mutableMapOf<String, String>()
    private val reasons = mutableMapOf<String, LinkedHashSet<String>>()
    private val shifts = mutableMapOf<String, LinkedHashSet<String>>()

    fun add(productId: String, name: String, diff: Double, reason: String? = null, shift: String = "") {
        if (diff.isZero() && reason.isNullOrBlank()) return
        diffs[productId] = (diffs[productId] ?: 0.0) + diff
        names.getOrPut(productId) { name }
        reason?.trim()?.takeIf { it.isNotEmpty() }?.let { reasons.getOrPut(productId) { linkedSetOf() } += it }
        if (shift.isNotBlank() && !diff.isZero()) shifts.getOrPut(productId) { linkedSetOf() } += shift
    }

    /** Lo que más faltó primero: es lo que se vino a ver. */
    fun toList(): List<JourneyProduct> = diffs
        .filterValues { !it.isZero() }
        .map { (id, d) -> JourneyProduct(id, names[id].orEmpty(), d, reasons[id]?.toList().orEmpty(), shifts[id]?.toList().orEmpty()) }
        .sortedWith(compareBy<JourneyProduct> { it.diff }.thenBy { it.productName.lowercase() })
}

private fun tonesFor(loss: Double, adjusted: Double, pending: Double): JourneyTone = when {
    loss < -EPS -> JourneyTone.SHORT
    loss > EPS -> JourneyTone.EXTRA
    !adjusted.isZero() -> JourneyTone.ADJUSTED
    pending > EPS -> JourneyTone.PENDING
    else -> JourneyTone.OK
}

/** (nombre, turno) → personas con su rol, sin repetir. */
private fun people(role: String, pairs: List<Pair<String, String>>): List<JourneyPerson> = pairs
    .map { (name, shift) -> name.trim() to shift.trim() }
    .filter { it.first.isNotEmpty() }
    .distinct()
    .map { (name, shift) -> JourneyPerson(role, name, shift) }

/**
 * Arma el recorrido de lo que UNA planta le mandó a UNA sucursal en el período.
 *
 * @param report el "Pedido vs. recibido" de esa planta (de ahí salen pedido y lo sin planificar).
 * @param notes notas de despacho de esos pedidos, con sus líneas.
 * @param lotLines líneas de los lotes por `lotId` → `productId`: dicen si el turno horneó
 *   menos de lo planeado, para culpar a producción y no al empaque. Vacío = solo el motivo.
 * @param stockByNote unidades RECEPCION del Kardex por nota contada → producto. Una nota
 *   contada que no está aquí = no se pudo leer, y el paso ⑥ no afirma nada de ella.
 * @param showPeople quién pidió, armó el lote, empacó, llevó, firmó y contó. Solo para quien
 *   puede verlo: saber quién perdió el pan genera roces entre encargadas que no ayudan.
 * @param orders / [lots] / [runs] de dónde salen esas personas (pedido, lote, hoja de reparto).
 * @param splitByShift desglosa cada paso por turno cuando las notas vienen de más de uno.
 */
fun buildDeliveryJourney(
    report: BranchSupplyReport,
    notes: List<DispatchNote>,
    lotLines: Map<String, Map<String, ProductionLotLine>> = emptyMap(),
    stockByNote: Map<String, Map<String, Double>> = emptyMap(),
    showPeople: Boolean = false,
    orders: List<ProductionOrder> = emptyList(),
    lots: Map<String, ProductionLot> = emptyMap(),
    runs: Map<String, DeliveryRun> = emptyMap(),
    splitByShift: Boolean = true
): DeliveryJourney {
    val steps = mutableListOf<JourneyStep>()
    fun who(role: String, pairs: List<Pair<String, String>>) = if (showPeople) people(role, pairs) else emptyList()

    // ① Pedido
    val ordered = report.orderedTotal
    steps += JourneyStep(
        JourneyStepKind.ORDERED, "Pedido", units = ordered,
        people = who("Pidió", orders.map { it.createdByUserName to it.shiftName })
    )

    // ② En el lote: lo que la planta le asignó (canceladas incluidas, es lo que se planeó).
    val notYetPlanned = report.rows.sumOf { it.notYetPlanned }
    val inLot = notes.sumOf { n -> n.lines.sumOf { it.requestedQuantity } }
    val lotProducts = ProductDiffs()
    report.rows.forEach { r ->
        lotProducts.add(r.productId, r.productName, r.assignedTotal - (r.ordered - r.notYetPlanned))
    }
    val lotDiff = inLot - (ordered - notYetPlanned)
    steps += JourneyStep(
        kind = JourneyStepKind.IN_LOT,
        title = "En el lote",
        units = inLot,
        diff = lotDiff,
        pending = notYetPlanned,
        // La planta ajusta a propósito (bandejas completas, "No hacer", mínimo de amasada):
        // no es pan perdido, pero el dueño tiene que ver que cambió.
        tone = tonesFor(0.0, lotDiff, notYetPlanned),
        causes = if (lotDiff.isZero()) emptyList() else listOf(JourneyCause("Ajuste de la planta", lotDiff, isLoss = false)),
        products = lotProducts.toList(),
        people = notes.map { it.lotId }.distinct().mapNotNull { lots[it] }.let { ls ->
            who("Armó el lote", ls.map { it.createdByUserName to it.shiftName }) +
                who("Inició", ls.map { it.startedByUserName to it.shiftName }) +
                who("Cerró", ls.map { it.completedByUserName to it.shiftName })
        },
        note = if (notYetPlanned > EPS) "${notYetPlanned.fmtTrim(1)} todavía sin entrar a un lote" else ""
    )

    // ③ Empacado: sobre lo que ya cerró empaque (o se canceló).
    val shipped = notes.filter { isShippedStatus(it.status) }
    val cancelled = notes.filter { it.status == DispatchStatus.CANCELLED }
    val drafts = notes.filter { it.status == DispatchStatus.DRAFT }
    var production = 0.0; var packing = 0.0; var transfer = 0.0
    val packProducts = ProductDiffs()
    shipped.forEach { note ->
        val byProduct = lotLines[note.lotId].orEmpty()
        note.lines.forEach { line ->
            val c = chainLineOf(line, byProduct[line.productId]?.takeIf { !line.isSpecial }, counted = false)
            val d = c.packingDiff
            if (d.isZero()) return@forEach
            when {
                c.isTransfer() -> transfer += d
                c.firstBreak() == ChainStage.PRODUCTION -> production += d
                else -> packing += d
            }
            packProducts.add(line.productId, line.productName, d, line.packedReason, note.shiftName)
        }
    }
    val cancelledUnits = -cancelled.sumOf { n -> n.lines.sumOf { it.requestedQuantity } }
    cancelled.forEach { n ->
        n.lines.forEach { packProducts.add(it.productId, it.productName, -it.requestedQuantity, "Nota cancelada", n.shiftName) }
    }
    val packed = shipped.sumOf { n -> n.lines.sumOf { it.packedQuantity } }
    val packPending = drafts.sumOf { n -> n.lines.sumOf { it.requestedQuantity } }
    steps += JourneyStep(
        kind = JourneyStepKind.PACKED,
        title = "Empacado",
        units = packed,
        diff = production + packing + transfer + cancelledUnits,
        pending = packPending,
        tone = tonesFor(production + packing, transfer + cancelledUnits, packPending),
        causes = listOfNotNull(
            JourneyCause(ChainStage.PRODUCTION.label(), production, isLoss = true).takeIf { !production.isZero() },
            JourneyCause(ChainStage.PACKING.label(), packing, isLoss = true).takeIf { !packing.isZero() },
            JourneyCause("Traspaso entre sucursales", transfer, isLoss = false).takeIf { !transfer.isZero() },
            JourneyCause("Cancelada, se quedó en la planta", cancelledUnits, isLoss = false).takeIf { !cancelledUnits.isZero() }
        ),
        products = packProducts.toList(),
        people = who("Empacó", shipped.map { it.packedByUserName to it.shiftName }),
        note = if (packPending > EPS) "${packPending.fmtTrim(1)} todavía en empaque" else ""
    )

    // ④ Canastas: solo las notas que las anotaron (las viejas no tienen el dato).
    val withBaskets = shipped.filter { it.basketsSent > 0 }
    val signed = withBaskets.filter { it.basketsReceived != null }
    val sent = withBaskets.sumOf { it.basketsSent }
    val sentSigned = signed.sumOf { it.basketsSent }
    val arrived = signed.sumOf { it.basketsReceived ?: 0 }
    val unsigned = withBaskets.size - signed.size
    steps += JourneyStep(
        kind = JourneyStepKind.BASKETS,
        title = "Canastas",
        units = null,
        diff = (arrived - sentSigned).toDouble(),
        tone = when {
            withBaskets.isEmpty() -> JourneyTone.NO_DATA
            arrived < sentSigned -> JourneyTone.SHORT
            arrived > sentSigned -> JourneyTone.EXTRA
            unsigned > 0 -> JourneyTone.PENDING
            else -> JourneyTone.OK
        },
        causes = if (arrived < sentSigned) listOf(JourneyCause("Camión", (arrived - sentSigned).toDouble(), isLoss = true)) else emptyList(),
        people = who("Llevó", shipped.mapNotNull { n -> runs[n.deliveryRunId]?.driverName?.let { it to n.shiftName } }) +
            who("Firmó la llegada", shipped.map { it.arrivedByUserName to it.shiftName }),
        basketsSent = sent,
        basketsReceived = arrived,
        note = when {
            withBaskets.isEmpty() && shipped.isNotEmpty() -> "Sin canastas anotadas"
            unsigned > 0 -> "$unsigned sin firmar la llegada"
            else -> ""
        }
    )

    // ⑤ Contado: lo que la encargada contó contra lo que se le empacó, solo notas contadas.
    val counted = shipped.filter { isCountedStatus(it.status) }
    var inTruck = 0.0; var inBasket = 0.0; var unknownTransit = 0.0
    val countProducts = ProductDiffs()
    counted.forEach { note ->
        val check = basketCheck(note.basketsSent, note.basketsReceived)
        note.lines.forEach { line ->
            val d = line.receivedQuantity - line.packedQuantity
            if (d.isZero()) return@forEach
            when (check) {
                BasketCheck.MISSING_BASKETS -> inTruck += d
                BasketCheck.ALL_ARRIVED -> inBasket += d
                BasketCheck.UNKNOWN -> unknownTransit += d
            }
            countProducts.add(line.productId, line.productName, d, line.receivedReason, note.shiftName)
        }
    }
    val receivedUnits = counted.sumOf { n -> n.lines.sumOf { it.receivedQuantity } }
    val countDiff = inTruck + inBasket + unknownTransit
    val awaitingCount = shipped.filter { !isCountedStatus(it.status) }.sumOf { n -> n.lines.sumOf { it.packedQuantity } }
    steps += JourneyStep(
        kind = JourneyStepKind.COUNTED,
        title = "Contado",
        units = receivedUnits,
        diff = countDiff,
        pending = awaitingCount,
        tone = tonesFor(countDiff, 0.0, awaitingCount),
        causes = listOfNotNull(
            JourneyCause(transitStageLabel(BasketCheck.MISSING_BASKETS), inTruck, isLoss = true).takeIf { !inTruck.isZero() },
            JourneyCause(transitStageLabel(BasketCheck.ALL_ARRIVED), inBasket, isLoss = true).takeIf { !inBasket.isZero() },
            JourneyCause(transitStageLabel(BasketCheck.UNKNOWN), unknownTransit, isLoss = true).takeIf { !unknownTransit.isZero() }
        ),
        products = countProducts.toList(),
        people = who("Contó", counted.map { it.receivedByUserName to it.shiftName }),
        note = if (awaitingCount > EPS) "${awaitingCount.fmtTrim(1)} en camino o sin contar" else ""
    )

    // ⑥ Entró al inventario: el Kardex contra lo contado. Atrapa la recepción que quedó
    // "entregada" sin ingresos (caso Calvario → Bombero, 17 nov 2026).
    val readable = counted.filter { it.id in stockByNote }
    val unreadable = counted.size - readable.size
    val stockProducts = ProductDiffs()
    var inStock = 0.0; var stockDiff = 0.0
    readable.forEach { note ->
        val entered = stockByNote[note.id].orEmpty()
        val receivedByProduct = note.lines.groupBy { it.productId }
        (receivedByProduct.keys + entered.keys).forEach { productId ->
            val rec = receivedByProduct[productId].orEmpty().sumOf { it.receivedQuantity }
            val inK = entered[productId] ?: 0.0
            inStock += inK
            val d = inK - rec
            if (!d.isZero()) {
                stockDiff += d
                val name = receivedByProduct[productId]?.firstOrNull()?.productName ?: productId
                stockProducts.add(productId, name, d, if (d < 0) "Contado pero no entró al inventario" else "Entró de más", note.shiftName)
            }
        }
    }
    val stockPendingNotes = counted.count { it.stockPending }
    steps += JourneyStep(
        kind = JourneyStepKind.IN_STOCK,
        title = "Inventario",
        units = if (readable.isEmpty() && counted.isNotEmpty()) null else inStock,
        diff = stockDiff,
        tone = when {
            counted.isNotEmpty() && readable.isEmpty() -> JourneyTone.NO_DATA
            stockDiff < -EPS || stockPendingNotes > 0 -> JourneyTone.SHORT
            stockDiff > EPS -> JourneyTone.EXTRA
            awaitingCount > EPS -> JourneyTone.PENDING
            else -> JourneyTone.OK
        },
        causes = if (stockDiff.isZero()) emptyList()
        else listOf(JourneyCause(if (stockDiff < 0) "No se cargó al inventario" else "Entró de más", stockDiff, isLoss = true)),
        products = stockProducts.toList(),
        note = listOfNotNull(
            "Falta cargar $stockPendingNotes nota${if (stockPendingNotes == 1) "" else "s"}".takeIf { stockPendingNotes > 0 },
            "$unreadable nota${if (unreadable == 1) "" else "s"} sin leer".takeIf { unreadable > 0 }
        ).joinToString(" · ")
    )

    val linked = steps.map { it.copy(links = linksFor(it.kind, notes, orders, lots, runs)) }
    if (!splitByShift) return DeliveryJourney(linked)
    val groups = notes.groupBy { it.shiftId }
    if (groups.size < 2) return DeliveryJourney(linked)

    // El turno que arrancó primero va primero (la noche antes que el día).
    val subs = groups.entries
        .sortedBy { (_, ns) -> ns.minOf { it.createdAt } }
        .map { (shiftId, ns) ->
            Triple(
                shiftId,
                ns.first().shiftName.ifBlank { "Sin turno" },
                buildDeliveryJourney(
                    BranchSupplyReport(), ns, lotLines, stockByNote, showPeople,
                    lots = lots, runs = runs, splitByShift = false
                )
            )
        }
    return DeliveryJourney(linked.map { step ->
        // El pedido no es de un turno: lo reparte la planta al armar los lotes.
        if (step.kind == JourneyStepKind.ORDERED) return@map step
        step.copy(byShift = subs.map { (shiftId, name, j) ->
            val s = j.steps.first { it.kind == step.kind }
            if (step.kind == JourneyStepKind.IN_LOT) {
                // Sin pedido por turno no hay contra qué ajustar: solo cuánto le tocó a cada uno.
                ShiftSlice(shiftId, name, s.units, 0.0, JourneyTone.OK, s.people)
            } else {
                ShiftSlice(shiftId, name, s.units, s.diff, s.tone, s.people, s.basketsSent, s.basketsReceived, s.note)
            }
        })
    })
}

private fun withShift(label: String, shift: String) = if (shift.isBlank()) label else "$label · $shift"

/**
 * Los documentos de cada paso: el pedido, el lote, la nota (empaque y recepción viven en la
 * misma nota) y la hoja de reparto. El turno va en el nombre cuando hay más de uno.
 */
private fun linksFor(
    kind: JourneyStepKind,
    notes: List<DispatchNote>,
    orders: List<ProductionOrder>,
    lots: Map<String, ProductionLot>,
    runs: Map<String, DeliveryRun>
): List<JourneyLink> {
    val severalShifts = notes.map { it.shiftId }.distinct().size > 1
    fun shiftOf(n: DispatchNote) = if (severalShifts) n.shiftName else ""
    val counted = notes.filter { isCountedStatus(it.status) }
    return when (kind) {
        JourneyStepKind.ORDERED -> orders.map { JourneyLink(JourneyLinkKind.ORDER, it.id, withShift("Ver pedido", it.shiftName)) }
        JourneyStepKind.IN_LOT -> notes.map { it.lotId }.filter { it.isNotEmpty() }.distinct().map { id ->
            JourneyLink(JourneyLinkKind.LOT, id, withShift("Ver lote", lots[id]?.shiftName?.takeIf { severalShifts }.orEmpty()))
        }
        JourneyStepKind.PACKED -> notes.map { JourneyLink(JourneyLinkKind.NOTE, it.id, withShift("Ver nota de despacho", shiftOf(it))) }
        JourneyStepKind.BASKETS -> notes.map { it.deliveryRunId }.filter { it.isNotEmpty() }.distinct().map { id ->
            JourneyLink(JourneyLinkKind.RUN, id, withShift("Ver hoja de reparto", runs[id]?.driverName.orEmpty()))
        }
        JourneyStepKind.COUNTED, JourneyStepKind.IN_STOCK ->
            counted.map { JourneyLink(JourneyLinkKind.NOTE, it.id, withShift("Ver recepción", shiftOf(it))) }
    }
}

package com.bakery.erp.model

import kotlin.math.abs

/**
 * Auditoría del pan (nov 2026): el dueño revisa un día, sucursal por sucursal, en
 * cualquier momento — a mediodía con el pan en camino, o en la noche con todo contado.
 *
 * Cada sucursal se resume en un renglón ([BranchAuditRow]) con su estado, el paso donde
 * empezó a faltar (sale de [buildDeliveryJourney]) y el conteo de la noche. Al revisarla
 * se guarda [BreadAuditReview] con una **firma** de cómo estaba ([auditSignature]): si
 * después llega pan, se cuenta o aparece un faltante, la firma cambia y el renglón dice
 * "Hay novedades desde tu revisión". Así revisar a mediodía no esconde lo que pase en la tarde.
 *
 * Lógica pura, tests en `BreadAuditTest`.
 */

/** Hasta dónde llegó el pan de la sucursal hoy. Va en orden: el menos avanzado manda. */
enum class AuditProgress(val label: String) {
    NO_ORDERS("Sin pedido"),
    NOT_PLANNED("Pedido, sin lote todavía"),
    PACKING("En empaque"),
    READY("Listo para salir"),
    IN_TRANSIT("En camino"),
    ARRIVED("Llegó, falta contar"),
    RECEIVED("Recibido"),
    NIGHT_COUNTED("Contado en la noche")
}

enum class AuditStatus { PROBLEM, IN_PROGRESS, OK, NO_ORDERS }

/** Lo que una planta le mandó a la sucursal ese día. */
data class PlantAudit(
    val plantId: String,
    val plantName: String,
    val journey: DeliveryJourney,
    val products: List<ProductTrail>
)

/** La revisión que dejó el dueño (la última; el historial va en subcolección). */
data class BreadAuditReview(
    val id: String = "",
    /** yyyy-MM-dd */
    val date: String = "",
    val branchId: String = "",
    val branchName: String = "",
    val reviewedAt: Long = 0L,
    val reviewedByUserId: String = "",
    val reviewedByName: String = "",
    val note: String = "",
    /** Unidades perdidas cuando se revisó (negativo). */
    val lostAtReview: Double = 0.0,
    val progressAtReview: String = "",
    val signature: String = "",
    val reviewCount: Int = 0
)

fun breadAuditId(date: String, branchId: String) = "${date}_$branchId"

data class BranchAuditRow(
    val branchId: String,
    val branchName: String,
    val plants: List<PlantAudit>,
    val progress: AuditProgress,
    /** Conteo de la noche cerrado (no anulado) de ese día, si ya hay. */
    val nightCount: BreadCount?,
    val review: BreadAuditReview?
) {
    /** Unidades perdidas en la cadena (sin ajustes ni traspasos). Negativo. */
    val lost: Double get() = plants.sumOf { it.journey.totalLost }
    val nightShortage: Double get() = nightCount?.totalShortageValue ?: 0.0

    /** El primer quiebre de la cadena, con la planta si hay más de una. */
    val firstBreak: Pair<PlantAudit, JourneyStep>?
        get() = plants.firstNotNullOfOrNull { p -> p.journey.firstBreak?.let { p to it } }

    val status: AuditStatus
        get() = when {
            progress == AuditProgress.NO_ORDERS && nightCount == null -> AuditStatus.NO_ORDERS
            firstBreak != null || nightShortage > 0.005 -> AuditStatus.PROBLEM
            progress < AuditProgress.RECEIVED -> AuditStatus.IN_PROGRESS
            else -> AuditStatus.OK
        }

    val signature: String get() = auditSignature(lost, progress, nightShortage)
    val isReviewed: Boolean get() = review != null
    /** Revisada, pero algo cambió después: hay que volver a verla. */
    val changedSinceReview: Boolean get() = review != null && review.signature != signature

    /** Una línea: dónde falló, o en qué va. */
    val headline: String
        get() {
            val brk = firstBreak
            return when {
                brk != null -> {
                    val (plant, step) = brk
                    val cause = step.causes.firstOrNull { it.isLoss && it.units < 0 }?.label
                    // El turno donde faltó: en Bombero "Empacado" sin decir noche o día no sirve.
                    val shifts = step.byShift.filter { it.tone == JourneyTone.SHORT }.map { it.shiftName }
                    buildString {
                        append(step.title)
                        if (cause != null && cause != step.title) append(" · ").append(cause)
                        if (shifts.isNotEmpty()) append(" · ").append(shifts.joinToString(" y "))
                        if (plants.size > 1) append(" (").append(plant.plantName).append(")")
                    }
                }
                nightShortage > 0.005 -> "Conteo de la noche"
                else -> progress.label
            }
        }
}

/** Cambia cuando cambia algo que el dueño querría volver a ver. */
fun auditSignature(lost: Double, progress: AuditProgress, nightShortage: Double): String =
    "${round1(lost)}|${progress.name}|${round1(nightShortage)}"

private fun round1(v: Double): String = (kotlin.math.round(v * 10) / 10).toString()

/**
 * Hasta dónde llegó el pan: la nota MENOS avanzada manda (si una ya se contó y otra va en
 * camino, la sucursal todavía está "en camino"). Las canceladas no cuentan.
 */
fun auditProgressOf(
    hasOrders: Boolean,
    notes: List<DispatchNote>,
    hasNotYetPlanned: Boolean,
    nightCounted: Boolean
): AuditProgress {
    if (!hasOrders) return if (nightCounted) AuditProgress.NIGHT_COUNTED else AuditProgress.NO_ORDERS
    val live = notes.filter { it.status != DispatchStatus.CANCELLED }
    if (live.isEmpty()) {
        // Todo cancelado = no viene pan; sin notas = todavía no hay lote.
        return if (notes.isNotEmpty()) (if (nightCounted) AuditProgress.NIGHT_COUNTED else AuditProgress.RECEIVED)
        else AuditProgress.NOT_PLANNED
    }
    val stages = live.map { n ->
        when (n.status) {
            DispatchStatus.DRAFT -> AuditProgress.PACKING
            DispatchStatus.READY -> AuditProgress.READY
            DispatchStatus.IN_TRANSIT -> AuditProgress.IN_TRANSIT
            DispatchStatus.ARRIVED -> AuditProgress.ARRIVED
            else -> AuditProgress.RECEIVED
        }
    }.toMutableList()
    if (hasNotYetPlanned) stages += AuditProgress.NOT_PLANNED
    val least = stages.min()
    return if (least == AuditProgress.RECEIVED && nightCounted) AuditProgress.NIGHT_COUNTED else least
}

/**
 * Orden de la lista del día: lo que hay que ver primero arriba.
 * Faltante sin revisar → revisada con novedades → en curso → cuadra → revisada → sin pedido.
 */
fun sortForAudit(rows: List<BranchAuditRow>): List<BranchAuditRow> = rows.sortedWith(
    compareBy<BranchAuditRow>(
        { r ->
            when {
                r.status == AuditStatus.NO_ORDERS -> 6
                r.isReviewed && !r.changedSinceReview -> 5
                r.changedSinceReview -> 1
                r.status == AuditStatus.PROBLEM -> 0
                r.status == AuditStatus.IN_PROGRESS -> 2
                else -> 3
            }
        },
        { it.lost },
        { it.branchName.lowercase() }
    )
)

/**
 * Un pan en todo el recorrido: pedido → lote → empacado → contado → inventario.
 * null = todavía no llega a ese paso (nada de ese pan se ha empacado, contado o cargado).
 */
data class ProductTrail(
    val productId: String,
    val productName: String,
    val ordered: Double,
    val inLot: Double,
    val packed: Double?,
    val received: Double?,
    val inStock: Double?,
    /** Primer paso donde faltó (sin traspasos). null = cuadra hasta donde va. */
    val breakAt: JourneyStepKind?,
    /** Diferencia en ese paso (negativa). */
    val breakDiff: Double = 0.0,
    /** Turnos donde faltó en ese paso ("Noche"); vacío si la planta mandó en uno solo. */
    val breakShifts: List<String> = emptyList(),
    /** Hay notas de este pan que siguen sin empacar o sin contar: los números son parciales. */
    val isPartial: Boolean = false
)

/**
 * Recorrido por producto de una planta. Cada paso suma solo las notas que ya pasaron por
 * él, igual que [buildDeliveryJourney], para que el producto y el paso digan lo mismo.
 */
fun buildProductTrails(
    report: BranchSupplyReport,
    notes: List<DispatchNote>,
    stockByNote: Map<String, Map<String, Double>>
): List<ProductTrail> {
    val shipped = notes.filter { it.status != DispatchStatus.DRAFT && it.status != DispatchStatus.CANCELLED }
    val counted = shipped.filter {
        it.status == DispatchStatus.DELIVERED || it.status == DispatchStatus.DELIVERED_WITH_DISCREPANCY
    }
    val readable = counted.filter { it.id in stockByNote }
    val unfinished = notes.filter { it.status != DispatchStatus.CANCELLED && it !in counted }

    fun linesOf(ns: List<DispatchNote>, productId: String) = ns.flatMap { n -> n.lines.filter { it.productId == productId } }

    return report.rows.map { r ->
        val pShipped = linesOf(shipped, r.productId)
        val pCounted = linesOf(counted, r.productId)
        val pReadable = linesOf(readable, r.productId)
        val packed = if (pShipped.isEmpty()) null else pShipped.sumOf { it.packedQuantity }
        val received = if (pCounted.isEmpty()) null else pCounted.sumOf { it.receivedQuantity }
        val inStock = if (pReadable.isEmpty()) null
        else readable.sumOf { n -> stockByNote[n.id]?.get(r.productId) ?: 0.0 }

        val packLoss = pShipped.filter { l ->
            !chainLineOf(l, null, counted = false).isTransfer()
        }.sumOf { it.packedQuantity - it.requestedQuantity }
        val countLoss = pCounted.sumOf { it.receivedQuantity - it.packedQuantity }
        val stockLoss = if (inStock == null) 0.0 else inStock - pReadable.sumOf { it.receivedQuantity }
        val (breakAt, diff) = when {
            packLoss < -EPS_TRAIL -> JourneyStepKind.PACKED to packLoss
            countLoss < -EPS_TRAIL -> JourneyStepKind.COUNTED to countLoss
            stockLoss < -EPS_TRAIL -> JourneyStepKind.IN_STOCK to stockLoss
            else -> null to 0.0
        }
        val shiftNames = notes.map { it.shiftName }.distinct()
        val breakShifts = if (breakAt == null || shiftNames.size < 2) emptyList() else {
            val pool = when (breakAt) { JourneyStepKind.PACKED -> shipped; JourneyStepKind.COUNTED -> counted; else -> readable }
            pool.groupBy { it.shiftName }.filter { (_, ns) ->
                val ls = linesOf(ns, r.productId)
                val loss = when (breakAt) {
                    JourneyStepKind.PACKED -> ls.filter { !chainLineOf(it, null, counted = false).isTransfer() }
                        .sumOf { it.packedQuantity - it.requestedQuantity }
                    JourneyStepKind.COUNTED -> ls.sumOf { it.receivedQuantity - it.packedQuantity }
                    else -> ns.sumOf { n -> stockByNote[n.id]?.get(r.productId) ?: 0.0 } - ls.sumOf { it.receivedQuantity }
                }
                loss < -EPS_TRAIL
            }.keys.map { it.ifBlank { "Sin turno" } }
        }
        ProductTrail(
            productId = r.productId,
            productName = r.productName,
            ordered = r.ordered,
            inLot = r.assignedTotal,
            packed = packed,
            received = received,
            inStock = inStock,
            breakAt = breakAt,
            breakDiff = diff,
            breakShifts = breakShifts,
            isPartial = r.notYetPlanned > EPS_TRAIL || linesOf(unfinished, r.productId).isNotEmpty()
        )
    }.sortedWith(
        compareBy<ProductTrail>({ if (it.breakAt != null) 0 else 1 }, { it.breakDiff }, { it.productName.lowercase() })
    )
}

private const val EPS_TRAIL = 0.001

/** ¿El renglón tiene algo que decir (no es "0 pedido, 0 de todo")? */
val ProductTrail.hasAny: Boolean get() = abs(ordered) > EPS_TRAIL || abs(inLot) > EPS_TRAIL || (packed ?: 0.0) > EPS_TRAIL

/**
 * El conteo de la noche visto por el dueño, en solo lectura (la pantalla del conteo es la de
 * la encargada, con sus casillas). Separa lo que de verdad faltó de lo que se fue por la caja.
 *
 * El pan de grupo ("Pan Q0.50") se vende sin tipo: el cobro no sabe si fue concha o pirujo,
 * así que su inventario solo baja en el conteo, y su diferencia contra lo esperado es casi
 * todo VENTA. Al cerrar, el conteo reparte la venta del grupo entre esos panes
 * ([BreadCountLine.soldAsGroup], más pan de colaborador y de platillos) y solo lo que la caja
 * no cubre queda como faltante ([BreadCountLine.wasteQuantity]). Por eso esos panes tienen
 * que contarse siempre, pero aquí solo aparecen como faltante por lo que no se cobró.
 */
data class NightCountItem(
    val productId: String,
    val productName: String,
    val expected: Double,
    val counted: Double,
    /** Se fue por la caja: vendido como grupo + pan de colaborador + pan de platillos. */
    val soldAsGroup: Double,
    val staffBread: Double,
    val restaurantBread: Double,
    /** Faltó de verdad (lo que la caja no cubre). */
    val waste: Double,
    val surplus: Double,
    val wasteValue: Double,
    val surplusValue: Double,
    val reason: String,
    val note: String,
    val isGroup: Boolean
) {
    val coveredByRegister: Double get() = soldAsGroup + staffBread + restaurantBread
}

data class NightCountView(
    val count: BreadCount,
    val missing: List<NightCountItem>,
    val surplus: List<NightCountItem>,
    /** Pan de grupo cuya diferencia la cubrió toda la caja: no faltó nada. */
    val coveredByRegister: List<NightCountItem>,
    val matchedCount: Int
) {
    val missingValue: Double get() = missing.sumOf { it.wasteValue }
    val surplusValue: Double get() = surplus.sumOf { it.surplusValue }
    val registerUnits: Double get() = (missing + coveredByRegister).sumOf { it.coveredByRegister }
}

fun buildNightCountView(count: BreadCount, lines: List<BreadCountLine>): NightCountView {
    val items = lines.filter { it.counted }.map { l ->
        val diff = l.countedStock - l.expectedStock
        val waste = if (diff < 0) l.effectiveWaste.coerceAtLeast(0.0) else 0.0
        val surplus = if (diff > 0) diff else 0.0
        NightCountItem(
            productId = l.productId,
            productName = l.productName,
            expected = l.expectedStock,
            counted = l.countedStock,
            soldAsGroup = l.soldAsGroup,
            staffBread = l.staffBread,
            restaurantBread = l.restaurantBread,
            waste = waste,
            surplus = surplus,
            wasteValue = waste * l.unitCostSnapshot,
            surplusValue = surplus * l.unitCostSnapshot,
            reason = l.reason,
            note = l.reasonNote,
            isGroup = l.soldAsGroup > 0.0 || l.staffBread > 0.0 || l.restaurantBread > 0.0 ||
                l.reason == BreadCountReason.FALTANTE_GRUPO
        )
    }
    val missing = items.filter { it.waste > EPS_TRAIL }
        .sortedWith(compareByDescending<NightCountItem> { it.wasteValue }.thenBy { it.productName.lowercase() })
    val surplus = items.filter { it.surplus > EPS_TRAIL }.sortedByDescending { it.surplusValue }
    val covered = items.filter { it.waste <= EPS_TRAIL && it.coveredByRegister > EPS_TRAIL }
        .sortedByDescending { it.coveredByRegister }
    val matched = items.size - missing.size - surplus.size - covered.size
    return NightCountView(count, missing, surplus, covered, matched)
}

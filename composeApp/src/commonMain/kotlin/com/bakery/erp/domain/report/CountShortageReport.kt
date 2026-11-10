package com.bakery.erp.domain.report

import com.bakery.erp.model.BreadCount
import com.bakery.erp.model.BreadCountLine
import com.bakery.erp.model.BreadCountReason
import com.bakery.erp.model.effectiveWaste

/**
 * Faltantes del conteo de pan (nov 2026): lo que el dueño revisa para que un faltante no pase
 * desapercibido. Solo cuenta la merma real ([effectiveWaste]): lo vendido como grupo y el pan
 * de colaborador también faltaron del estante, pero no se perdieron.
 *
 * Lógica pura para poder probarla sin Firestore.
 */
data class CountShortageLine(
    val productId: String,
    val productName: String,
    val units: Double,
    /** A costo (unitCostSnapshot): es lo que perdió la empresa. */
    val value: Double,
    val reason: String,
    val note: String,
    /** false = el producto no tenía costo al contar: su faltante no suma al valor. */
    val hasCost: Boolean = true
)

/** Una noche (un conteo cerrado) con lo que faltó. */
data class CountShortageNight(
    val countId: String,
    val countDate: String,
    val branchId: String,
    val branchName: String,
    val countedByUserId: String,
    val countedByUserName: String,
    val lines: List<CountShortageLine>
) {
    val totalValue: Double get() = lines.sumOf { it.value }
    val totalUnits: Double get() = lines.sumOf { it.units }
}

/** Totales de una persona o de una sucursal. */
data class CountShortageTotals(
    val key: String,
    val name: String,
    val nights: Int,
    val nightsWithShortage: Int,
    val totalValue: Double,
    /** Valor con razón "Desconocido" u "Otro": lo que nadie explicó. */
    val unexplainedValue: Double
) {
    val unexplainedShare: Double get() = if (totalValue > 0) unexplainedValue / totalValue else 0.0
}

/** Algo que el dueño debería mirar. */
data class CountShortageSignal(val title: String, val detail: String)

data class CountShortageReport(
    /** Solo las noches que tuvieron faltante, la más reciente primero. */
    val nights: List<CountShortageNight> = emptyList(),
    /** Conteos cerrados del periodo, con o sin faltante. */
    val countedNights: Int = 0,
    val byPerson: List<CountShortageTotals> = emptyList(),
    val byBranch: List<CountShortageTotals> = emptyList(),
    val signals: List<CountShortageSignal> = emptyList(),
    /**
     * Productos que faltaron sin costo cargado (nombre, unidades): su faltante no suma al valor
     * ni al aviso de Q50, así que se listan aparte para no esconderlos como Q0.
     */
    val uncostedProducts: List<Pair<String, Double>> = emptyList()
) {
    val totalValue: Double get() = nights.sumOf { it.totalValue }
    val totalUnits: Double get() = nights.sumOf { it.totalUnits }
}

/** Arriba de esto, una noche le avisa al dueño (a costo). */
const val COUNT_SHORTAGE_ALERT_THRESHOLD = 50.0

/** Desde cuántas noches con faltante del mismo producto se marca como "falta seguido". */
internal const val REPEAT_NIGHTS = 3

/** Desde qué parte del faltante sin explicar se marca a la persona. */
internal const val UNEXPLAINED_SHARE_FLAG = 0.4

/** Por debajo de esto no se marca a nadie por "sin explicar": unos centavos no dicen nada. */
internal const val UNEXPLAINED_MIN_VALUE = 20.0

fun isUnexplainedReason(reason: String): Boolean =
    reason.isBlank() || reason == BreadCountReason.DESCONOCIDO || reason == BreadCountReason.OTRO

fun buildCountShortageReport(counts: List<Pair<BreadCount, List<BreadCountLine>>>): CountShortageReport {
    if (counts.isEmpty()) return CountShortageReport()

    val allNights = counts.map { (c, lines) ->
        CountShortageNight(
            countId = c.id,
            countDate = c.countDate,
            branchId = c.branchId,
            branchName = c.branchName,
            countedByUserId = c.countedByUserId,
            countedByUserName = c.countedByUserName.ifBlank { "Sin nombre" },
            lines = lines.filter { it.effectiveWaste > 0.0 }.map { l ->
                CountShortageLine(
                    productId = l.productId,
                    productName = l.productName,
                    units = l.effectiveWaste,
                    value = l.effectiveWaste * l.unitCostSnapshot,
                    reason = l.reason.ifBlank { BreadCountReason.DESCONOCIDO },
                    note = l.reasonNote,
                    hasCost = l.unitCostSnapshot > 0.0
                )
            }.sortedByDescending { it.value }
        )
    }
    val nights = allNights.filter { it.lines.isNotEmpty() }
        .sortedWith(compareByDescending<CountShortageNight> { it.countDate }.thenBy { it.branchName })

    fun totals(groups: Map<String, List<CountShortageNight>>, nameOf: (CountShortageNight) -> String) =
        groups.map { (key, list) ->
            val lines = list.flatMap { it.lines }
            CountShortageTotals(
                key = key,
                name = nameOf(list.first()),
                nights = list.size,
                nightsWithShortage = list.count { it.lines.isNotEmpty() },
                totalValue = lines.sumOf { it.value },
                unexplainedValue = lines.filter { isUnexplainedReason(it.reason) }.sumOf { it.value }
            )
        }.sortedByDescending { it.totalValue }

    val byPerson = totals(allNights.groupBy { it.countedByUserId.ifBlank { it.countedByUserName } }) { it.countedByUserName }
    val byBranch = totals(allNights.groupBy { it.branchId }) { it.branchName }

    val signals = buildList {
        byPerson.filter { it.unexplainedValue >= UNEXPLAINED_MIN_VALUE && it.unexplainedShare >= UNEXPLAINED_SHARE_FLAG }
            .forEach { p ->
                add(CountShortageSignal(
                    title = "${p.name}: ${(p.unexplainedShare * 100).toInt()}% sin explicar",
                    detail = "De lo que faltó en sus conteos, esa parte quedó como «Desconocido» u «Otro»."
                ))
            }
        nights.flatMap { n -> n.lines.map { Triple(n.branchId, it.productId, n) } }
            .groupBy { it.first to it.second }
            .filter { (_, hits) -> hits.map { it.third.countId }.distinct().size >= REPEAT_NIGHTS }
            .map { (_, hits) ->
                val night = hits.first().third
                val name = night.lines.first { it.productId == hits.first().second }.productName
                val value = hits.sumOf { (_, pid, n) -> n.lines.filter { it.productId == pid }.sumOf { it.value } }
                Triple(name, night.branchName, hits.map { it.third.countId }.distinct().size) to value
            }
            .sortedByDescending { it.second }
            .forEach { (info, _) ->
                val (name, branch, times) = info
                add(CountShortageSignal(
                    title = "$name falta seguido en $branch",
                    detail = "Faltó en $times noches del periodo."
                ))
            }
    }

    return CountShortageReport(
        nights = nights,
        countedNights = allNights.size,
        byPerson = byPerson,
        byBranch = byBranch,
        signals = signals,
        uncostedProducts = nights.flatMap { it.lines }.filter { !it.hasCost }
            .groupBy { it.productId }
            .map { (_, ls) -> ls.first().productName to ls.sumOf { it.units } }
            .sortedByDescending { it.second }
    )
}

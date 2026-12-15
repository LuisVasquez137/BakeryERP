package com.bakery.erp.model

import com.bakery.erp.util.fmtTrim
import kotlin.math.ceil

/**
 * Una masa que se prepara por partes: de 3 quintales de pan molde el panadero hace tres
 * amasadas de 1, no una de 3. Se configura en la receta ([Recipe.kneadInParts] por tanda,
 * [Recipe.maxKneadFlourGrams] por peso). Es solo cómo se LEE la receta: pedido, conteo,
 * despacho y descuento de insumos siguen sobre el total. Tests en `KneadPartsTest`.
 */
data class KneadPart(
    /** 0-based. */
    val index: Int,
    val count: Int,
    /** Tandas (receta por tanda) o gramos de harina base (receta por peso). */
    val size: Double,
    /** Fracción del total de la masa: todas suman 1. */
    val share: Double
)

/** Exceso sobre el máximo que se absorbe repartiendo parejo, en vez de una amasada ridícula. */
private const val PART_TOLERANCE = 0.02

/**
 * Parte [total] en amasadas de [max] y el sobrante al final (250 de 100 → 100, 100, 50). Si el
 * sobrante no llega a [min] (la amasadora no lo agarra), se reparte con la anterior: 203 →
 * 100, 51.5, 51.5. Vacío = cabe en una sola, no hay nada que partir.
 */
fun splitIntoKneadParts(total: Double, max: Double, min: Double = 0.0): List<KneadPart> {
    if (total <= 0.0 || max <= 0.0) return emptyList()
    val n = ceil(total / max - PART_TOLERANCE).toInt()
    if (n < 2) return emptyList()
    val rest = total - (n - 1) * max
    val sizes = when {
        // Pasa por poquito de n amasadas llenas: todas iguales, apenas arriba del máximo.
        rest > max -> List(n) { total / n }
        rest < min -> List(n - 2) { max } + List(2) { (max + rest) / 2 }
        else -> List(n - 1) { max } + rest
    }
    return sizes.mapIndexed { i, s -> KneadPart(i, n, s, s / total) }
}

/** "3 amasadas: 100 + 100 + 50 lb de harina". Solo recetas por peso. */
fun flourPartsLabel(parts: List<KneadPart>): String =
    "${parts.size} amasadas: " +
        parts.joinToString(" + ") { (it.size / GRAMS_PER_POUND).fmtTrim(1) } + " lb de harina"

/**
 * Esponja que se echó en una masa. [part] = amasada (0-based) o [WHOLE_DOUGH] si la masa no se
 * parte. Cada quintal de pan molde lleva su propio lote de esponja.
 */
data class SpongeUse(
    val part: Int = WHOLE_DOUGH,
    val batchId: String = "",
    val batchName: String = "",
    val grams: Double = 0.0
) {
    /**
     * ¿Se declaró en [p]? Lo de toda la masa cuenta en todas. Si el pedido bajó de 3 a 2
     * quintales, la esponja del tercero (ya gastada) pasa a la última en vez de perderse.
     */
    fun isDeclaredIn(p: KneadPart): Boolean =
        part < 0 || part.coerceAtMost(p.count - 1) == p.index

    companion object { const val WHOLE_DOUGH = -1 }
}

/** Esponja que le toca a [part] (null = toda la masa): lo declarado para todo va en proporción. */
fun List<SpongeUse>.forKneadPart(part: KneadPart?): List<SpongeUse> =
    if (part == null) this
    else filter { it.isDeclaredIn(part) }
        .map { if (it.part < 0) it.copy(grams = it.grams * part.share) else it }

/** Junta la porción de cada línea: una entrada por amasada y lote de esponja. */
fun spongeUsesOf(lines: List<ProductionLotLine>): List<SpongeUse> =
    lines.flatMap { it.allSpongeUses }
        .groupBy { it.part to it.batchId }
        .map { (_, same) -> same.first().copy(grams = same.sumOf { it.grams }) }
        .sortedBy { it.part }

/**
 * Usos de esponja de la línea. Los lotes guardados antes de las partes (o por una app vieja)
 * solo traen los campos sueltos: se leen como un uso para toda la masa.
 */
val ProductionLotLine.allSpongeUses: List<SpongeUse>
    get() = when {
        spongeGramsUsed <= 0.0 -> emptyList()
        spongeUses.isNotEmpty() -> spongeUses
        spongeBatchId.isEmpty() -> emptyList()
        else -> listOf(SpongeUse(SpongeUse.WHOLE_DOUGH, spongeBatchId, spongeBatchName, spongeGramsUsed))
    }

/** Reescribe la esponja de la línea manteniendo los campos sueltos como total. */
fun ProductionLotLine.withSpongeUses(uses: List<SpongeUse>): ProductionLotLine = copy(
    spongeUses = uses,
    spongeBatchId = uses.firstOrNull()?.batchId.orEmpty(),
    spongeBatchName = uses.firstOrNull()?.batchName.orEmpty(),
    spongeGramsUsed = uses.sumOf { it.grams },
    spongeConsumed = uses.isNotEmpty()
)

/** Insumos que ya trae la esponja, sumando lotes distintos. [preparationOf] por id de lote. */
fun List<SpongeUse>.contributionGrams(preparationOf: (batchId: String) -> Preparation?): Map<String, Double> {
    val out = HashMap<String, Double>()
    for (use in this) {
        preparationOf(use.batchId)?.contributionGrams(use.grams)?.forEach { (id, g) ->
            out[id] = (out[id] ?: 0.0) + g
        }
    }
    return out
}

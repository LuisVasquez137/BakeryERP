package com.bakery.erp.model

import kotlin.math.abs
import kotlin.random.Random

/**
 * Qué se cuenta en el conteo de la noche (nov 2026). Contar los ~150 productos diario no se
 * sostiene, y no hace falta: lo que se vende suelto ya se descuenta al cobrarlo. Lo único que
 * el sistema NO sabe es cuánto de cada pan de grupo ("Pan Q0.50") se vendió, y eso lo reparte
 * el conteo. Lo demás se revisa por muestra, a ciegas, y lo que no se cuenta no se toca.
 */
object CountPickReason {
    /** Pan de grupo de precio: sin conteo no hay reparto de la venta. */
    const val GROUP = "GROUP"
    /** Saldo negativo: se vendió antes de registrar la entrada; contar lo deja en lo real. */
    const val NEGATIVE = "NEGATIVE"
    /** Caro: perderlo duele (pasteles enteros, quesos, bebidas grandes). */
    const val HIGH_VALUE = "HIGH_VALUE"
    /** Descuadró en el conteo anterior: se revisa si vuelve a pasar. */
    const val LAST_DIFFERENCE = "LAST_DIFFERENCE"
    /** Al azar: como no saben cuáles tocan, no se pueden "arreglar" solo esos. */
    const val RANDOM = "RANDOM"
}

data class NightCountRules(
    val randomCount: Int = 10,
    /** Precio de venta desde el que un producto entra siempre. */
    val highValueFrom: Double = 25.0,
    /** Cuántos de los que descuadraron la última vez (los de mayor valor). */
    val lastDifferenceMax: Int = 5
)

data class CountPick(val stock: FinishedProductStock, val reason: String)

/**
 * [lastDifferenceValue]: productId → |diferencia × costo| del último conteo cerrado de la
 * sucursal. [random] se inyecta para las pruebas. Productos en 0 no entran (no hay qué contar);
 * un pan de grupo en negativo entra como GROUP. Cada producto entra una sola vez, con el primer
 * motivo que aplique en el orden de [CountPickReason].
 *
 * [excludedProductIds]: productos sin pan propio (el huevo vende del insumo, la bolsa x5 del pan
 * base). Si les quedó un saldo de terminado viejo, contarlo anotaba como merma cada venta.
 */
fun selectNightCountProducts(
    stocks: List<FinishedProductStock>,
    groupProductIds: Set<String>,
    salePriceById: Map<String, Double>,
    lastDifferenceValue: Map<String, Double>,
    rules: NightCountRules = NightCountRules(),
    random: Random = Random.Default,
    excludedProductIds: Set<String> = emptySet()
): List<CountPick> {
    val candidates = stocks
        .filter { it.currentStock != 0.0 && it.productId !in excludedProductIds }
        .distinctBy { it.productId }
    val picked = mutableListOf<CountPick>()
    val taken = mutableSetOf<String>()
    fun take(list: List<FinishedProductStock>, reason: String) =
        list.forEach { if (taken.add(it.productId)) picked += CountPick(it, reason) }

    take(candidates.filter { it.productId in groupProductIds }, CountPickReason.GROUP)
    take(candidates.filter { it.currentStock < 0 }, CountPickReason.NEGATIVE)
    val positive = candidates.filter { it.currentStock > 0 }
    take(positive.filter { (salePriceById[it.productId] ?: 0.0) >= rules.highValueFrom }, CountPickReason.HIGH_VALUE)
    take(
        positive.filter { it.productId !in taken && (lastDifferenceValue[it.productId] ?: 0.0) > 0.0 }
            .sortedByDescending { abs(lastDifferenceValue[it.productId] ?: 0.0) }
            .take(rules.lastDifferenceMax),
        CountPickReason.LAST_DIFFERENCE
    )
    take(positive.filter { it.productId !in taken }.shuffled(random).take(rules.randomCount), CountPickReason.RANDOM)
    return picked
}

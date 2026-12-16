package com.bakery.erp.model

import kotlin.math.floor
import kotlin.math.round

/**
 * Combo de venta (dic 2026): "6 tamales tradicionales + 1 pan de molde por Q80". No es un
 * producto: la cajera marca los sabores que quiera el cliente y el pan de molde, y la caja baja
 * sola al precio del combo. Así el inventario baja por sabor y el pedido a la planta no mezcla
 * los tamales con el pan. Ver `arquitectura/pos-ventas.md`, "Combos".
 */
data class SaleCombo(
    val id: String = "",
    val name: String = "",
    val price: Double = 0.0,
    /** Cuántas piezas de [itemProductIds] lleva, surtidas como quiera el cliente. */
    val itemCount: Int = 0,
    val itemProductIds: List<String> = emptyList(),
    /** Con qué se completa: UNA pieza de cualquiera de estos (el pan de molde). */
    val companionProductIds: List<String> = emptyList(),
    /** yyyy-MM-dd, ambos incluidos. Vacío = sin límite. */
    val startDate: String = "",
    val endDate: String = "",
    val active: Boolean = true
)

fun SaleCombo.appliesOn(date: String): Boolean =
    active && price > 0.0 && itemCount > 0 && itemProductIds.isNotEmpty() && companionProductIds.isNotEmpty() &&
        (startDate.isEmpty() || date >= startDate) && (endDate.isEmpty() || date <= endDate)

/** Lo que hay de un producto a su precio normal (una entrada por producto). */
data class ComboLine(val productId: String, val quantity: Double, val unitPrice: Double)

/** [quantity] piezas de [productId] que salen dentro de [comboName], a [unitPrice] cada una. */
data class ComboShare(
    val comboId: String,
    val comboName: String,
    val productId: String,
    val quantity: Double,
    val unitPrice: Double
)

/** No se arman más de estos de un mismo combo en una cuenta: acota la búsqueda. */
private const val MAX_PER_COMBO = 30

/** Un combo con los precios de hoy ya resueltos. */
private class PricedCombo(
    val combo: SaleCombo,
    val items: List<ComboLine>,
    val companions: List<ComboLine>,
    val saving: Double
) {
    val itemPool = items.map { it.productId }.toSet()
    val companionPool = companions.map { it.productId }.toSet()
}

/**
 * Qué piezas entran en combo y a qué precio. Escoge la combinación que más le ahorra al cliente
 * (12 especiales con 2 panes de molde son dos combos de Q100, no uno de Q190 y un pan suelto).
 *
 * La rebaja se reparte en proporción entre los tamales y el pan, al centavo: el pan absorbe el
 * redondeo, así cada combo suma exacto su precio. Lo que no completa un combo no aparece aquí y
 * se cobra normal.
 */
fun comboShares(lines: List<ComboLine>, combos: List<SaleCombo>, date: String): List<ComboShare> {
    val stock = lines.filter { it.quantity >= 1.0 && it.unitPrice > 0.0 }.distinctBy { it.productId }
    val priced = combos.filter { it.appliesOn(date) }.mapNotNull { c ->
        // Todas las piezas al mismo precio: si alguien cambia el de un sabor, ese no entra.
        val items = stock.filter { it.productId in c.itemProductIds }.samePriced()
        val companions = stock.filter { it.productId in c.companionProductIds }.samePriced()
        if (items.isEmpty() || companions.isEmpty()) return@mapNotNull null
        val saving = c.itemCount * items.first().unitPrice + companions.first().unitPrice - c.price
        if (saving > 0.004) PricedCombo(c, items, companions, saving) else null
    }
    if (priced.isEmpty()) return emptyList()

    val left = stock.associate { it.productId to floor(it.quantity).toInt() }.toMutableMap()
    // Los combos que comparten piezas gastan del mismo montón.
    val pools = priced.flatMap { listOf(it.itemPool, it.companionPool) }.distinct()
    val poolLeft = IntArray(pools.size) { i -> pools[i].sumOf { left[it] ?: 0 } }
    val itemIdx = priced.map { pools.indexOf(it.itemPool) }
    val companionIdx = priced.map { pools.indexOf(it.companionPool) }
    val counts = IntArray(priced.size)
    var best = IntArray(priced.size)
    var bestSaving = 0.0

    fun search(k: Int, saved: Double) {
        if (k == priced.size) {
            if (saved > bestSaving + 0.004) { bestSaving = saved; best = counts.copyOf() }
            return
        }
        val need = priced[k].combo.itemCount
        val max = minOf(poolLeft[itemIdx[k]] / need, poolLeft[companionIdx[k]], MAX_PER_COMBO)
        for (n in max downTo 0) {
            counts[k] = n
            poolLeft[itemIdx[k]] -= n * need
            poolLeft[companionIdx[k]] -= n
            search(k + 1, saved + n * priced[k].saving)
            poolLeft[itemIdx[k]] += n * need
            poolLeft[companionIdx[k]] += n
        }
        counts[k] = 0
    }
    search(0, 0.0)

    val shares = mutableListOf<ComboShare>()
    priced.forEachIndexed { k, p ->
        val c = p.combo
        // Con montones que se traslapan a medias puede alcanzar para menos de lo calculado.
        val n = minOf(
            best[k],
            p.itemPool.sumOf { left[it] ?: 0 } / c.itemCount,
            p.companionPool.sumOf { left[it] ?: 0 }
        )
        if (n <= 0) return@forEachIndexed
        val itemPrice = p.items.first().unitPrice
        val ratio = c.price / (c.itemCount * itemPrice + p.companions.first().unitPrice)
        val itemUnit = floor(itemPrice * ratio * 100 + 0.0001) / 100
        val companionUnit = round((c.price - c.itemCount * itemUnit) * 100) / 100
        fun take(from: List<ComboLine>, pieces: Int, unit: Double) {
            var pending = pieces
            for (l in from) {
                val q = minOf(pending, left[l.productId] ?: 0)
                if (q <= 0) continue
                left[l.productId] = (left[l.productId] ?: 0) - q
                pending -= q
                shares += ComboShare(c.id, c.name, l.productId, q.toDouble(), unit)
            }
        }
        take(p.items, n * c.itemCount, itemUnit)
        take(p.companions, n, companionUnit)
    }
    return shares
}

private fun List<ComboLine>.samePriced(): List<ComboLine> {
    val price = firstOrNull()?.unitPrice ?: return emptyList()
    return filter { kotlin.math.abs(it.unitPrice - price) < 0.005 }
}

/**
 * El encargo con los combos aplicados: el precio que se le dice al cliente al dejarlo es el que se
 * le cobra al recogerlo. Un producto puede salir en dos renglones (en combo y suelto).
 */
fun applyCombosToDeposit(items: List<CustomerDepositItem>, combos: List<SaleCombo>, date: String): List<CustomerDepositItem> {
    val shares = comboShares(items.map { ComboLine(it.productId, it.quantity, it.unitPrice) }, combos, date)
    if (shares.isEmpty()) return items
    val done = mutableSetOf<String>()
    return items.flatMap { item ->
        val own = if (done.add(item.productId)) shares.filter { it.productId == item.productId } else emptyList()
        val rest = item.quantity - own.sumOf { it.quantity }
        own.map { item.copy(quantity = it.quantity, unitPrice = it.unitPrice) } +
            listOfNotNull(item.takeIf { rest > 0.0 }?.copy(quantity = rest))
    }
}

package com.bakery.erp.presentation.pos

import com.bakery.erp.model.ComboLine
import com.bakery.erp.model.SaleCombo
import com.bakery.erp.model.SaleLinePriceSource
import com.bakery.erp.model.comboShares

/**
 * Aplica los combos ([SaleCombo]) sobre un carrito que ya pasó por [priceCartWithPromotions], que
 * además deshace los combos anteriores. Cada producto se parte en lo que va en combo y lo que
 * queda a precio normal. Lo que ya tiene oferta o precio de encargo no entra: no se suman.
 */
internal fun applyCombosToCart(cart: List<CartLine>, combos: List<SaleCombo>, date: String): List<CartLine> {
    if (combos.isEmpty()) return cart
    fun CartLine.eligible() = productId.isNotEmpty() && hasProductStock && !cardSurcharge &&
        priceSource != SaleLinePriceSource.DEPOSIT_AGREED && priceSource != SaleLinePriceSource.PROMOTION
    val shares = comboShares(
        cart.filter { it.eligible() }.map { ComboLine(it.productId, it.quantity, it.unitPrice) }, combos, date
    ).groupBy { it.productId }
    if (shares.isEmpty()) return cart
    val done = mutableSetOf<String>()
    return cart.flatMap { line ->
        val own = if (line.eligible() && done.add(line.productId)) shares[line.productId].orEmpty() else emptyList()
        val rest = line.quantity - own.sumOf { it.quantity }
        own.map {
            line.copy(
                key = "combo_${it.comboId}_${it.productId}",
                quantity = it.quantity,
                unitPrice = it.unitPrice,
                priceSource = SaleLinePriceSource.COMBO,
                // Sin promotionId: ese campo suma `soldUnits` en una oferta, y esto no es una.
                comboName = it.comboName,
                listUnitPrice = line.unitPrice
            )
        } + listOfNotNull(line.takeIf { rest > 0.0 }?.copy(quantity = rest))
    }
}

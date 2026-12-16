package com.bakery.erp.presentation.pos

import com.bakery.erp.model.Product
import com.bakery.erp.model.Promotion
import com.bakery.erp.model.SaleLinePriceSource
import com.bakery.erp.model.bestPromotion
import com.bakery.erp.model.priceFor
import com.bakery.erp.model.remainingUnits
import com.bakery.erp.model.splitPromotionUnits

/** Momento contra el que se evalúa una oferta, en hora local de la sucursal. */
data class PromotionClock(val date: String, val isoWeekday: Int, val minuteOfDay: Int)

/** ¿Esta línea es de un producto al que se le puede aplicar oferta? */
private fun CartLine.isPromotable(): Boolean =
    productId.isNotEmpty() && !isGroup && !isRestaurant && !isPackaging && !cardSurcharge &&
        priceSource != SaleLinePriceSource.DEPOSIT_AGREED

/**
 * Rearma el carrito según las ofertas vigentes. Todas las líneas de un mismo producto se juntan
 * y se vuelven a partir: las que caben en la oferta (hasta lo que le queda) en una línea con el
 * precio de oferta, y el resto en otra a precio normal. La cajera no elige: la caja lo aplica.
 *
 * [enabled] = false (venta a revendedor, que ya tiene su lista): las líneas de oferta se
 * devuelven a una sola línea normal; el precio del revendedor lo pone `repriceCart`.
 * El orden del carrito se respeta: el producto queda donde apareció primero.
 */
internal fun priceCartWithPromotions(
    cart: List<CartLine>,
    productsById: Map<String, Product>,
    promotions: List<Promotion>,
    clock: PromotionClock,
    enabled: Boolean
): List<CartLine> {
    val result = mutableListOf<CartLine>()
    val done = mutableSetOf<String>()
    for (line in cart) {
        if (!line.isPromotable()) { result += line; continue }
        if (!done.add(line.productId)) continue
        val same = cart.filter { it.isPromotable() && it.productId == line.productId }
        val total = same.sumOf { it.quantity }
        // Por el origen del precio y no por el id: una cuenta en espera que se retoma trae el
        // precio de oferta pero no el id, y no puede quedarse con ese precio como si fuera el normal.
        // Lo mismo con el precio de combo, que se vuelve a calcular después ([applyCombosToCart]).
        val normalTemplate = same.firstOrNull {
            it.priceSource != SaleLinePriceSource.PROMOTION && it.priceSource != SaleLinePriceSource.COMBO
        }
        val product = productsById[line.productId]
        val regular = product?.salePrice ?: normalTemplate?.unitPrice ?: line.listUnitPrice
        val promo = if (enabled && product != null) bestPromotion(
            promotions, line.productId, regular, clock.date, clock.isoWeekday, clock.minuteOfDay
        ) else null

        // Línea a precio normal: la que ya estaba (conserva su precio y su origen), o una nueva.
        fun normal(qty: Double) = (normalTemplate ?: line.copy(
            key = "prod_${line.productId}_n",
            unitPrice = regular,
            priceSource = SaleLinePriceSource.PRODUCT_SALE_PRICE
        )).copy(quantity = qty, promotionId = "", listUnitPrice = 0.0, comboName = "")

        if (promo == null) {
            result += normal(total)
            continue
        }
        val (promoQty, normalQty) = splitPromotionUnits(total, promo.remainingUnits)
        if (promoQty > 0.0) {
            result += line.copy(
                key = "promo_${line.productId}",
                quantity = promoQty,
                unitPrice = promo.priceFor(regular),
                priceSource = SaleLinePriceSource.PROMOTION,
                promotionId = promo.id,
                listUnitPrice = regular,
                comboName = ""
            )
        }
        if (normalQty > 0.0) result += normal(normalQty)
    }
    return result
}

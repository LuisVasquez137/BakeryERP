package com.bakery.erp.presentation.pos

import com.bakery.erp.model.Product
import com.bakery.erp.model.Promotion
import com.bakery.erp.model.PromotionKind
import com.bakery.erp.model.SaleLinePriceSource
import kotlin.test.Test
import kotlin.test.assertEquals

class PromotionCartTest {
    private val muerto = Product(id = "muerto", name = "Pan de muerto", salePrice = 5.0)
    private val concha = Product(id = "concha", name = "Concha", salePrice = 2.0)
    private val products = mapOf(muerto.id to muerto, concha.id to concha)
    private val clock = PromotionClock("2026-11-03", 2, 600)
    private val tenAt3 = Promotion(
        id = "p1", productId = "muerto", kind = PromotionKind.PRICE, promoPrice = 3.0, regularPrice = 5.0,
        quantityLimit = 10.0, soldUnits = 7.0, startDate = "2026-11-03", endDate = "2026-11-03"
    )

    private fun line(p: Product, qty: Double, key: String = "k_${p.id}") =
        CartLine(key = key, productId = p.id, productName = p.name, quantity = qty, unitPrice = p.salePrice)

    @Test
    fun splitsWhenOfferHasFewerUnitsLeft() {
        val out = priceCartWithPromotions(listOf(line(muerto, 5.0)), products, listOf(tenAt3), clock, enabled = true)
        assertEquals(2, out.size)
        assertEquals(3.0, out[0].quantity); assertEquals(3.0, out[0].unitPrice)
        assertEquals("p1", out[0].promotionId); assertEquals(5.0, out[0].listUnitPrice)
        assertEquals(2.0, out[1].quantity); assertEquals(5.0, out[1].unitPrice); assertEquals("", out[1].promotionId)
    }

    @Test
    fun reSplitsAfterQuantityChange() {
        val first = priceCartWithPromotions(listOf(line(muerto, 5.0)), products, listOf(tenAt3), clock, enabled = true)
        // La cajera baja la línea de precio normal a 0 → solo quedan 3 y todos van con oferta.
        val edited = first.filter { it.promotionId.isNotEmpty() }
        val out = priceCartWithPromotions(edited, products, listOf(tenAt3), clock, enabled = true)
        assertEquals(1, out.size); assertEquals(3.0, out[0].quantity); assertEquals(3.0, out[0].unitPrice)
    }

    @Test
    fun keepsOtherProductsAndOrder() {
        val cart = listOf(line(concha, 2.0), line(muerto, 1.0))
        val out = priceCartWithPromotions(cart, products, listOf(tenAt3), clock, enabled = true)
        assertEquals(listOf("concha", "muerto"), out.map { it.productId })
        assertEquals(2.0, out[0].unitPrice)
        assertEquals(SaleLinePriceSource.PROMOTION, out[1].priceSource)
    }

    @Test
    fun resellerModeTurnsOfferBackIntoOneNormalLine() {
        val withOffer = priceCartWithPromotions(listOf(line(muerto, 5.0)), products, listOf(tenAt3), clock, enabled = true)
        val out = priceCartWithPromotions(withOffer, products, listOf(tenAt3), clock, enabled = false)
        assertEquals(1, out.size); assertEquals(5.0, out[0].quantity); assertEquals(5.0, out[0].unitPrice)
        assertEquals("", out[0].promotionId)
    }

    @Test
    fun heldCartWithOfferPriceButNoIdIsNotLeftAtOfferPrice() {
        val restored = line(muerto, 2.0).copy(unitPrice = 3.0, priceSource = SaleLinePriceSource.PROMOTION)
        val out = priceCartWithPromotions(listOf(restored), products, emptyList(), clock, enabled = true)
        assertEquals(5.0, out.single().unitPrice)
        assertEquals(SaleLinePriceSource.PRODUCT_SALE_PRICE, out.single().priceSource)
    }

    @Test
    fun groupAndDepositLinesAreNeverTouched() {
        val group = CartLine(key = "g", productId = "", productName = "Pan Q0.50", quantity = 10.0, unitPrice = 0.5, quickGroupId = "g1")
        val deposit = line(muerto, 1.0).copy(priceSource = SaleLinePriceSource.DEPOSIT_AGREED, unitPrice = 4.0)
        val out = priceCartWithPromotions(listOf(group, deposit), products, listOf(tenAt3), clock, enabled = true)
        assertEquals(listOf(group, deposit), out)
    }
}

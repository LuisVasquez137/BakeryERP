package com.bakery.erp.presentation.pos

import com.bakery.erp.model.CustomerDeposit
import com.bakery.erp.model.CustomerDepositItem
import com.bakery.erp.model.Product
import com.bakery.erp.model.SaleCombo
import com.bakery.erp.model.SaleLinePriceSource
import com.bakery.erp.model.applyCombosToDeposit
import com.bakery.erp.model.deliverableItems
import com.bakery.erp.model.depositItemsTotal
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

class ComboCartTest {
    private val products = listOf(
        Product(id = "papa", name = "Papa", salePrice = 12.0), Product(id = "arroz", name = "Arroz", salePrice = 12.0),
        Product(id = "esp", name = "Especial", salePrice = 16.0), Product(id = "gr", name = "Grande", salePrice = 22.0),
        Product(id = "molde", name = "Pan de molde", salePrice = 12.0)
    ).associateBy { it.id }
    private val day = "2026-12-24"
    private fun combo(id: String, price: Double, count: Int, vararg items: String) = SaleCombo(
        id, id, price, count, items.toList(), listOf("molde"), "2026-12-16", "2026-12-31"
    )
    private val combos = listOf(
        combo("c1", 80.0, 6, "papa", "arroz"), combo("c2", 100.0, 6, "esp"),
        combo("c3", 135.0, 6, "gr"), combo("mega", 190.0, 12, "esp")
    )
    private val clock = PromotionClock(day, 4, 600)

    private fun line(id: String, q: Double) =
        CartLine(key = "k_$id", productId = id, productName = id, quantity = q, unitPrice = products.getValue(id).salePrice)
    private fun price(cart: List<CartLine>, date: String = day) =
        applyCombosToCart(priceCartWithPromotions(cart, products, emptyList(), clock, true), combos, date)
    private fun total(cart: List<CartLine>) = kotlin.math.round(cart.sumOf { it.subtotal } * 100) / 100

    @Test
    fun eachComboAddsUpToItsPrice() {
        assertEquals(80.0, total(price(listOf(line("papa", 4.0), line("arroz", 2.0), line("molde", 1.0)))))
        assertEquals(100.0, total(price(listOf(line("esp", 6.0), line("molde", 1.0)))))
        assertEquals(135.0, total(price(listOf(line("gr", 6.0), line("molde", 1.0)))))
        assertEquals(190.0, total(price(listOf(line("esp", 12.0), line("molde", 1.0)))))
    }

    @Test
    fun picksTheBestForTheCustomer() {
        // Dos combos de Q100 ganan a la mega cena + un pan suelto (Q202).
        assertEquals(200.0, total(price(listOf(line("esp", 12.0), line("molde", 2.0)))))
        assertEquals(290.0, total(price(listOf(line("esp", 18.0), line("molde", 2.0)))))
        assertEquals(180.0, total(price(listOf(line("papa", 6.0), line("esp", 6.0), line("molde", 2.0)))))
    }

    @Test
    fun extraPiecesStayAtNormalPrice() {
        val out = price(listOf(line("papa", 7.0), line("molde", 1.0)))
        assertEquals(92.0, total(out))
        val loose = out.single { it.productId == "papa" && it.comboName.isEmpty() }
        assertEquals(1.0, loose.quantity); assertEquals(12.0, loose.unitPrice)
        assertEquals(out.size, out.map { it.key }.toSet().size)
    }

    @Test
    fun removingTheBreadUndoesTheCombo() {
        val withCombo = price(listOf(line("papa", 6.0), line("molde", 1.0)))
        assertTrue(withCombo.all { it.priceSource == SaleLinePriceSource.COMBO && it.promotionId.isEmpty() })
        val out = price(withCombo.filter { it.productId != "molde" })
        assertEquals(72.0, total(out)); assertEquals("", out.single().comboName)
        assertEquals(SaleLinePriceSource.PRODUCT_SALE_PRICE, out.single().priceSource)
    }

    @Test
    fun reapplyingIsStable() {
        val once = price(listOf(line("papa", 8.0), line("molde", 1.0)))
        assertEquals(total(once), total(price(price(once))))
    }

    @Test
    fun noComboWhenMissingPiecesMixedTiersOrOutOfSeason() {
        assertEquals(72.0, total(price(listOf(line("papa", 5.0), line("molde", 1.0)))))
        assertEquals(96.0, total(price(listOf(line("papa", 3.0), line("esp", 3.0), line("molde", 1.0)))))
        assertEquals(84.0, total(price(listOf(line("papa", 6.0), line("molde", 1.0)), "2027-01-02")))
    }

    @Test
    fun depositKeepsComboPriceUntilPickup() {
        val items = listOf(
            CustomerDepositItem("papa", "Papa", 7.0, 12.0), CustomerDepositItem("molde", "Pan de molde", 1.0, 12.0)
        )
        val priced = applyCombosToDeposit(items, combos, day)
        assertEquals(92.0, depositItemsTotal(priced))
        assertEquals(92.0, depositItemsTotal(CustomerDeposit(items = priced).deliverableItems()))
        // Al entregarlo ya trae precio de encargo: el combo no se aplica dos veces.
        val cart = priced.mapIndexed { i, it ->
            CartLine("d$i", it.productId, it.productName, it.quantity, it.unitPrice, priceSource = SaleLinePriceSource.DEPOSIT_AGREED)
        }
        assertEquals(92.0, total(price(cart)))
    }
}

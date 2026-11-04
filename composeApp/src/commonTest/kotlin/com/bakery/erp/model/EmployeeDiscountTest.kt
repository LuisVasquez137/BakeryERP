package com.bakery.erp.model

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNull
import kotlin.test.assertTrue

class EmployeeDiscountTest {

    @Test
    fun forty_percent_margin_with_fifty_percent_discount_loses() {
        // Q10 de venta, Q6 de costo (40% de ganancia): al 50% paga Q5 y se pierde Q1.
        val p = employeeDiscountPreview(10.0, 6.0, 50.0)!!
        assertEquals(5.0, p.employeePrice)
        assertEquals(-1.0, p.profit)
        assertTrue(p.belowCost)
        assertEquals(40.0, p.maxDiscountPercent)
    }

    @Test
    fun at_max_discount_does_not_lose() {
        val p = employeeDiscountPreview(10.0, 6.0, 40.0)!!
        assertEquals(6.0, p.employeePrice)
        assertEquals(0.0, p.profit)
        assertFalse(p.belowCost)
    }

    @Test
    fun max_discount_never_rounds_below_cost() {
        // Q1.50 y costo Q1.10: 26.6% deja Q1.10 tras redondear el descuento (Q0.40).
        val max = maxDiscountWithoutLoss(1.50, 1.10)
        val price = 1.50 - cashDiscountFor(1.50, max)
        assertTrue(price >= 1.10 - 1e-9, "paga $price con $max%")
    }

    @Test
    fun price_to_percent_round_trips_through_cash_rounding() {
        val pct = employeeDiscountPercentFor(1.50, 1.10)!!
        assertEquals(1.10, employeeDiscountPreview(1.50, null, pct)!!.employeePrice)
        val pct2 = employeeDiscountPercentFor(23.0, 17.35)!!
        assertEquals(17.35, employeeDiscountPreview(23.0, null, pct2)!!.employeePrice)
    }

    @Test
    fun without_cost_only_price_is_known() {
        val p = employeeDiscountPreview(10.0, null, 10.0)!!
        assertEquals(9.0, p.employeePrice)
        assertNull(p.profit)
        assertNull(p.maxDiscountPercent)
        assertFalse(p.belowCost)
    }

    @Test
    fun cost_above_price_allows_no_discount() {
        assertEquals(0.0, maxDiscountWithoutLoss(10.0, 12.0))
        assertNull(employeeDiscountPercentFor(10.0, 11.0))
    }
}

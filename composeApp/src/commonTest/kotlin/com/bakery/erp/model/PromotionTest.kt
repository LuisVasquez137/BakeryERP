package com.bakery.erp.model

import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertNotNull
import kotlin.test.assertNull
import kotlin.test.assertTrue

class PromotionTest {
    private val base = Promotion(
        id = "p", productId = "muerto", kind = PromotionKind.PRICE, promoPrice = 3.0, regularPrice = 5.0,
        startDate = "2026-11-03", endDate = "2026-11-05"
    )
    private val tue = 2

    @Test
    fun appliesOnlyInsideDates() {
        assertTrue(base.appliesAt("2026-11-03", tue, 600))
        assertTrue(base.appliesAt("2026-11-05", 4, 600))
        assertFalse(base.appliesAt("2026-11-06", 5, 600))
        assertFalse(base.appliesAt("2026-11-02", 1, 600))
    }

    @Test
    fun stopsWhenUnitsRunOutOrEndedEarly() {
        assertFalse(base.copy(quantityLimit = 10.0, soldUnits = 10.0).appliesAt("2026-11-03", tue, 600))
        assertTrue(base.copy(quantityLimit = 10.0, soldUnits = 9.0).appliesAt("2026-11-03", tue, 600))
        assertFalse(base.copy(active = false).appliesAt("2026-11-03", tue, 600))
    }

    @Test
    fun weekdaysAndHours() {
        val tuesdays = base.copy(weekdays = listOf(2), startDate = "2026-11-01", endDate = "2026-12-31")
        assertTrue(tuesdays.appliesAt("2026-11-03", 2, 600))
        assertFalse(tuesdays.appliesAt("2026-11-04", 3, 600))
        val evening = base.copy(fromTime = "18:00")
        assertFalse(evening.appliesAt("2026-11-03", tue, 17 * 60 + 59))
        assertTrue(evening.appliesAt("2026-11-03", tue, 18 * 60))
        val night = base.copy(fromTime = "20:00", untilTime = "02:00")
        assertTrue(night.appliesAt("2026-11-03", tue, 60))
        assertFalse(night.appliesAt("2026-11-03", tue, 12 * 60))
    }

    @Test
    fun percentUsesTodaysPrice() {
        val p = base.copy(kind = PromotionKind.PERCENT, percentOff = 0.3)
        assertEquals(12.6, p.priceFor(18.0))
    }

    @Test
    fun bestPicksLowestPriceAndIgnoresUselessOnes() {
        val a = base.copy(id = "a", promoPrice = 4.0)
        val b = base.copy(id = "b", promoPrice = 3.0)
        val useless = base.copy(id = "c", promoPrice = 6.0)
        assertEquals("b", bestPromotion(listOf(a, b, useless), "muerto", 5.0, "2026-11-03", tue, 600)?.id)
        assertNull(bestPromotion(listOf(useless), "muerto", 5.0, "2026-11-03", tue, 600))
        assertNull(bestPromotion(listOf(a), "otro", 5.0, "2026-11-03", tue, 600))
    }

    @Test
    fun splitsCartBetweenOfferAndNormal() {
        assertEquals(3.0 to 2.0, splitPromotionUnits(5.0, 3.0))
        assertEquals(5.0 to 0.0, splitPromotionUnits(5.0, null))
        assertEquals(5.0 to 0.0, splitPromotionUnits(5.0, 10.0))
    }

    @Test
    fun capAtHalfUnlessOwner() {
        assertNotNull(promotionProblem(18.0, PromotionKind.PRICE, 8.0, 0.0, null, "2026-11-03", "2026-11-03", canExceedCap = false))
        assertNull(promotionProblem(18.0, PromotionKind.PRICE, 9.0, 0.0, null, "2026-11-03", "2026-11-03", canExceedCap = false))
        assertNull(promotionProblem(18.0, PromotionKind.PRICE, 2.0, 0.0, null, "2026-11-03", "2026-11-03", canExceedCap = true))
        assertNotNull(promotionProblem(18.0, PromotionKind.PERCENT, 0.0, 0.6, null, "2026-11-03", "2026-11-03", canExceedCap = false))
        assertNotNull(promotionProblem(18.0, PromotionKind.PRICE, 18.0, 0.0, null, "2026-11-03", "2026-11-03", canExceedCap = true))
        assertNotNull(promotionProblem(18.0, PromotionKind.PRICE, 12.0, 0.0, null, "2026-11-05", "2026-11-03", canExceedCap = true))
    }

    @Test
    fun statusForTheList() {
        assertEquals(PromotionStatus.ACTIVE, base.statusAt("2026-11-03", tue, 600))
        assertEquals(PromotionStatus.SCHEDULED, base.statusAt("2026-11-01", 7, 600))
        assertEquals(PromotionStatus.ENDED, base.statusAt("2026-11-06", 5, 600))
        assertEquals(PromotionStatus.SOLD_OUT, base.copy(quantityLimit = 2.0, soldUnits = 2.0).statusAt("2026-11-03", tue, 600))
        assertEquals(2.0 * 2, base.copy(soldUnits = 2.0).discountGiven)
    }
}

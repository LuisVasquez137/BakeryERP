package com.bakery.erp.presentation.home

import kotlinx.datetime.LocalDate
import kotlin.test.Test
import kotlin.test.assertEquals

class DashboardPeriodRangeTest {

    @Test
    fun monthStartsOnTheFirstAndComparesSameDaysOfLastMonth() {
        val r = DashboardPeriod.MONTH.range(LocalDate(2026, 11, 15))
        assertEquals(LocalDate(2026, 11, 1), r.from)
        assertEquals(15, r.days)
        assertEquals(LocalDate(2026, 11, 16), r.until)
        assertEquals(LocalDate(2026, 10, 1), r.prevFrom)
        assertEquals(LocalDate(2026, 10, 15), r.prevLastDay)
        assertEquals(LocalDate(2026, 10, 16), r.prevUntil)
    }

    @Test
    fun firstDayOfMonthIsOnlyToday() {
        val r = DashboardPeriod.MONTH.range(LocalDate(2026, 11, 1))
        assertEquals(1, r.days)
        assertEquals(LocalDate(2026, 10, 1), r.prevLastDay)
    }

    @Test
    fun longerMonthComparesAgainstWholeShorterMonth() {
        val r = DashboardPeriod.MONTH.range(LocalDate(2027, 3, 31))
        assertEquals(31, r.days)
        assertEquals(LocalDate(2027, 2, 1), r.prevFrom)
        assertEquals(28, r.prevDays)
        assertEquals(LocalDate(2027, 2, 28), r.prevLastDay)
        assertEquals(LocalDate(2027, 3, 1), r.prevUntil)
    }

    @Test
    fun januaryComparesAgainstDecember() {
        val r = DashboardPeriod.MONTH.range(LocalDate(2027, 1, 10))
        assertEquals(LocalDate(2026, 12, 1), r.prevFrom)
        assertEquals(10, r.prevDays)
    }

    @Test
    fun todayAndWeekKeepTheirComparison() {
        val today = LocalDate(2026, 11, 15)
        val day = DashboardPeriod.TODAY.range(today)
        assertEquals(LocalDate(2026, 11, 8), day.prevFrom)
        assertEquals(LocalDate(2026, 11, 8), day.prevLastDay)
        val week = DashboardPeriod.WEEK.range(today)
        assertEquals(LocalDate(2026, 11, 9), week.from)
        assertEquals(LocalDate(2026, 11, 2), week.prevFrom)
        assertEquals(LocalDate(2026, 11, 8), week.prevLastDay)
    }
}

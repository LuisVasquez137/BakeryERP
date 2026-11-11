package com.bakery.erp.util

import kotlinx.datetime.LocalDate
import kotlinx.datetime.TimeZone
import kotlin.test.Test
import kotlin.test.assertEquals

class PickerDatesTest {
    private val gt = TimeZone.of("America/Guatemala")
    private val nov3Utc = 1793664000000L          // 2026-11-03T00:00Z: lo que da el picker al tocar el 3
    private val nov10Night = 1794366000000L        // 2026-11-10 21:00 en Guatemala (11 nov 03:00Z)

    @Test
    fun pickedDayStaysTheSameDayInGuatemala() {
        val saved = pickerDayToLocalMillis(nov3Utc, gt, nowMillis = nov10Night)
        assertEquals(LocalDate(2026, 11, 3), calendarDayOf(saved, gt))
        // Mediodía local, no medianoche UTC.
        assertEquals(nov3Utc + 18 * 3_600_000L, saved)
    }

    @Test
    fun pickingTodayKeepsTheCurrentTime() {
        val todayUtc = 1794268800000L              // 2026-11-10T00:00Z
        assertEquals(nov10Night, pickerDayToLocalMillis(todayUtc, gt, nowMillis = nov10Night))
    }

    @Test
    fun eveningPurchaseOpensThePickerOnItsOwnDay() {
        // A las 9 p. m. ya es el 11 en UTC: el picker marcaba mañana.
        assertEquals(1794268800000L, localMillisToPickerDay(nov10Night, gt))
        assertEquals(LocalDate(2026, 11, 10), calendarDayOf(nov10Night, gt))
    }

    @Test
    fun oldPickerDatesReadAsTheirOwnDay() {
        assertEquals(LocalDate(2026, 11, 3), calendarDayOf(nov3Utc, gt))
        assertEquals(nov3Utc + 18 * 3_600_000L, pickerDayAsLocalInstant(nov3Utc, gt))
        assertEquals(nov10Night, pickerDayAsLocalInstant(nov10Night, gt))
        assertEquals(0L, pickerDayAsLocalInstant(0L, gt))
    }
}

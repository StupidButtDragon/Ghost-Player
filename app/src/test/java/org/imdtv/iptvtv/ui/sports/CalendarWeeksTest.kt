package org.imdtv.iptvtv.ui.sports

import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.DayOfWeek
import java.time.LocalDate
import java.time.YearMonth

class CalendarWeeksTest {
    @Test fun weeksStartOnTheLocalesDay() {
        val dec = YearMonth.of(2026, 12) // starts on a Tuesday
        val mon = weeks(dec, DayOfWeek.MONDAY); val sun = weeks(dec, DayOfWeek.SUNDAY)
        assertNull(mon[0][0]); assertEquals(LocalDate.of(2026, 12, 1), mon[0][1]); assertEquals(LocalDate.of(2026, 12, 1), sun[0][2])
        assertEquals(31, mon.flatten().count { it != null }); assertEquals(setOf(7), (mon + sun).map { it.size }.toSet())
        assertEquals(4, weeks(YearMonth.of(2027, 2), DayOfWeek.MONDAY).size)
    }
}

package com.mdmoney.ui

import com.mdmoney.domain.Month
import com.mdmoney.ui.i18n.EnStrings
import com.mdmoney.ui.i18n.PtStrings
import com.mdmoney.ui.screens.visibleGroups
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertFalse
import kotlin.test.assertTrue

class OneOffDatesTest {

    @Test
    fun weekday_is_monday_based() {
        assertEquals(2, OneOffDates.weekday(2026, 11, 25)) // Wednesday
        assertEquals(6, OneOffDates.weekday(2026, 11, 1)) // Sunday
        assertEquals(0, OneOffDates.weekday(2024, 1, 1)) // Monday
        assertEquals(3, OneOffDates.weekday(2024, 2, 29)) // Thursday, leap day
    }

    @Test
    fun day_before_crosses_month_and_year() {
        assertEquals("20261124", OneOffDates.dayBefore("20261125"))
        assertEquals("20260228", OneOffDates.dayBefore("20260301"))
        assertEquals("20240229", OneOffDates.dayBefore("20240301"))
        assertEquals("20251231", OneOffDates.dayBefore("20260101"))
    }

    @Test
    fun days_in_month_handles_leap_years() {
        assertEquals(29, OneOffDates.daysInMonth(2024, 2))
        assertEquals(28, OneOffDates.daysInMonth(1900, 2))
        assertEquals(29, OneOffDates.daysInMonth(2000, 2))
        assertEquals(30, OneOffDates.daysInMonth(2026, 11))
    }

    @Test
    fun in_month_only_matches_the_ledgers_month() {
        val nov = Month.ALL.first { it.number == 11 }
        assertTrue(OneOffDates.inMonth("20261101", 2026, nov))
        assertFalse(OneOffDates.inMonth("20261031", 2026, nov))
        assertFalse(OneOffDates.inMonth("20251125", 2026, nov))
    }

    @Test
    fun label_reads_like_the_design() {
        assertEquals("qua, 25 nov 2026", OneOffDates.label("20261125", PtStrings))
        assertEquals("Wed, 25 nov 2026", OneOffDates.label("20261125", EnStrings))
    }

    @Test
    fun hidden_selected_group_is_pulled_to_the_front() {
        val known = listOf("A", "B", "C", "D", "E", "F")
        assertEquals(listOf("A", "B", "C", "D"), visibleGroups(known, ""))
        assertEquals(listOf("A", "B", "C", "D"), visibleGroups(known, "C"))
        assertEquals(listOf("F", "A", "B", "C"), visibleGroups(known, "F"))
        assertEquals(listOf("A", "B", "C", "D"), visibleGroups(known, "New one"))
    }
}

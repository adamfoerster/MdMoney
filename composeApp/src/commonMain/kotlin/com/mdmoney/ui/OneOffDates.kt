package com.mdmoney.ui

import com.mdmoney.domain.LedgerEntry
import com.mdmoney.domain.Month
import com.mdmoney.ui.i18n.Strings

/** The calendar maths behind the one-off sheet's date chips; dates are ledger-style `YYYYMMDD`. */
object OneOffDates {

    fun daysInMonth(year: Int, month: Int): Int = when (month) {
        2 -> if ((year % 4 == 0 && year % 100 != 0) || year % 400 == 0) 29 else 28
        4, 6, 9, 11 -> 30
        else -> 31
    }

    /** 0 = Monday … 6 = Sunday (Sakamoto's method). */
    fun weekday(year: Int, month: Int, day: Int): Int {
        val t = intArrayOf(0, 3, 2, 5, 0, 3, 5, 1, 4, 6, 2, 4)
        val y = if (month < 3) year - 1 else year
        val sundayFirst = (y + y / 4 - y / 100 + y / 400 + t[month - 1] + day) % 7
        return (sundayFirst + 6) % 7
    }

    /** The day before [date], crossing month and year boundaries. */
    fun dayBefore(date: String): String {
        val (y, m, d) = parts(date)
        return when {
            d > 1 -> LedgerEntry.dateOf(y, m, d - 1)
            m > 1 -> LedgerEntry.dateOf(y, m - 1, daysInMonth(y, m - 1))
            else -> LedgerEntry.dateOf(y - 1, 12, 31)
        }
    }

    /** Whether [date] falls in [month] of [year] — the ledger the sheet writes to. */
    fun inMonth(date: String, year: Int, month: Month): Boolean =
        date.length == 8 && date.startsWith(LedgerEntry.dateOf(year, month.number, 1).take(6))

    /** `qua, 25 nov 2026`. */
    fun label(date: String, s: Strings): String {
        val (y, m, d) = parts(date)
        val month = Month.ALL.first { it.number == m }
        return "${s.weekdayShort(weekday(y, m, d))}, $d ${s.monthShort(month).lowercase()} $y"
    }

    private fun parts(date: String) =
        Triple(date.substring(0, 4).toInt(), date.substring(4, 6).toInt(), date.substring(6, 8).toInt())
}

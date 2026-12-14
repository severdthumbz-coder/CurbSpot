package com.curbspot.app.domain.logic

import java.time.LocalDate

/**
 * The days New York suspends alternate side parking, copied from NYC DOT's published calendars
 * for 2026 and 2027. Snow and emergency suspensions are announced day by day and are not here.
 */
object SuspensionCalendar {

    private val NYC = mapOf(
        2026 to "1/1 1/6 1/19 2/12 2/16 2/17 2/18 3/3 3/20 3/21 4/2 4/3 4/8 4/9 4/10 5/14 5/22 5/23 " +
            "5/25 5/27 5/28 6/19 7/3 7/4 7/23 8/15 9/7 9/12 9/13 9/21 9/26 9/27 10/3 10/4 10/12 " +
            "11/1 11/3 11/8 11/11 11/26 12/8 12/25",
        2027 to "1/1 1/6 1/18 2/5 2/6 2/7 2/10 2/12 2/15 3/9 3/10 3/23 3/25 3/26 3/28 4/22 4/23 4/28 " +
            "4/29 4/30 5/6 5/16 5/17 5/31 6/11 6/12 6/18 6/19 7/4 7/5 8/12 8/15 9/6 10/2 10/3 10/11 " +
            "10/16 10/17 10/23 10/24 10/28 11/1 11/2 11/11 11/25 12/8 12/24 12/25 12/31",
    )

    val years: Set<Int> = NYC.keys

    fun nyc(year: Int): Set<LocalDate> = NYC[year].orEmpty().split(' ').filter { it.isNotBlank() }
        .map { day ->
            val (month, date) = day.split('/')
            LocalDate.of(year, month.toInt(), date.toInt())
        }
        .toSet()
}

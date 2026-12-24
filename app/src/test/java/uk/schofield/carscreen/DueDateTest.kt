package uk.schofield.carscreen

import org.junit.Assert.*
import org.junit.Test
import java.time.LocalDate

class DueDateTest {
    private val due = LocalDate.of(2027, 6, 30)
    private fun shows(day: LocalDate, snoozed: String? = null) = DueDate.showNow(due, snoozed, day)

    @Test fun remindsFromFourWeeksBefore() {
        assertFalse(shows(due.minusDays(29)))
        assertTrue(shows(due.minusDays(28)))
        assertTrue(shows(due))
        assertTrue(shows(due.plusDays(10)))
        assertFalse(DueDate.showNow(null, null, due))
    }

    @Test fun puttingItOffLastsADay() {
        val day = due.minusDays(5)
        assertFalse(shows(day, day.toString()))
        assertTrue(shows(day.plusDays(1), day.toString()))
    }

    @Test fun doneMovesItOnAYear() = assertFalse(DueDate.showNow(due.plusYears(1), null, due))

    @Test fun wording() {
        assertEquals("Due 30 June 2027, in 28 days.", DueDate.message(due, due.minusDays(28)))
        assertEquals("Due tomorrow, 30 June 2027.", DueDate.message(due, due.minusDays(1)))
        assertEquals("Due today, 30 June 2027.", DueDate.message(due, due))
        assertEquals("It was due on 30 June 2027.", DueDate.message(due, due.plusDays(1)))
    }

    @Test fun badSavedDateIsIgnored() { assertNull(DueDate.parse("rubbish")); assertNull(DueDate.parse(null)) }
}

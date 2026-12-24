package uk.schofield.carscreen

import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit
import java.util.Locale

/** The rules for a yearly date such as road tax or the MOT. */
object DueDate {
    private const val WARN_DAYS = 28L
    private val shown = DateTimeFormatter.ofPattern("d MMMM yyyy", Locale.UK)

    private val brief = DateTimeFormatter.ofPattern("d MMM yyyy", Locale.UK)

    fun parse(saved: String?): LocalDate? = try { saved?.let { LocalDate.parse(it) } } catch (_: Exception) { null }
    fun text(date: LocalDate): String = date.format(shown)

    fun short(date: LocalDate): String = date.format(brief)

    /** From four weeks before the due date onwards. */
    fun soon(due: LocalDate, today: LocalDate): Boolean = !today.isBefore(due.minusDays(WARN_DAYS))

    /** Once a day until it's marked as done; [snoozed] is the day it was last put off. */
    fun showNow(due: LocalDate?, snoozed: String?, today: LocalDate): Boolean =
        due != null && soon(due, today) && snoozed != today.toString()

    fun message(due: LocalDate, today: LocalDate): String {
        val days = ChronoUnit.DAYS.between(today, due)
        return when {
            days > 1 -> "Due ${text(due)}, in $days days."
            days == 1L -> "Due tomorrow, ${text(due)}."
            days == 0L -> "Due today, ${text(due)}."
            else -> "It was due on ${text(due)}."
        }
    }
}

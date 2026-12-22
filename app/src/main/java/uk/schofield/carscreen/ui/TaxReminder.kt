package uk.schofield.carscreen.ui

import android.app.DatePickerDialog
import android.content.Context
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import uk.schofield.carscreen.Prefs
import java.time.LocalDate
import java.time.format.DateTimeFormatter
import java.time.temporal.ChronoUnit
import java.util.Locale

/** The road tax due date, kept on the tablet only. */
object RoadTax {
    private const val WARN_DAYS = 28L
    private val shown = DateTimeFormatter.ofPattern("d MMMM yyyy", Locale.UK)

    fun date(prefs: Prefs): LocalDate? = try { prefs.taxDue?.let { LocalDate.parse(it) } } catch (_: Exception) { null }
    fun text(date: LocalDate): String = date.format(shown)

    /** From four weeks before, once a day until it's marked as renewed. */
    fun showNow(prefs: Prefs, today: LocalDate): Boolean {
        val due = date(prefs) ?: return false
        return !today.isBefore(due.minusDays(WARN_DAYS)) && prefs.taxSnoozed != today.toString()
    }

    fun message(due: LocalDate, today: LocalDate): String {
        val days = ChronoUnit.DAYS.between(today, due)
        return when {
            days > 1 -> "Due ${text(due)}, in $days days."
            days == 1L -> "Due tomorrow, ${text(due)}."
            days == 0L -> "Due today, ${text(due)}."
            else -> "It was due on ${text(due)}."
        }
    }

    fun pick(context: Context, prefs: Prefs) {
        val start = date(prefs) ?: LocalDate.now()
        DatePickerDialog(context, { _, y, m, d -> prefs.changeTaxDue(LocalDate.of(y, m + 1, d).toString()) },
            start.year, start.monthValue - 1, start.dayOfMonth).show()
    }
}

@Composable
fun TaxReminderCard(prefs: Prefs, today: LocalDate, modifier: Modifier = Modifier) {
    val due = RoadTax.date(prefs) ?: return
    Column(
        modifier.width(520.dp)
            .background(Color(0xFA150D0A), RoundedCornerShape(24.dp))
            .border(2.dp, Color(0xFFFFB020), RoundedCornerShape(24.dp))
            .pointerInput(Unit) {}
            .padding(24.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Text("Road tax", color = Color.White, fontSize = 28.sp, fontWeight = FontWeight.Bold)
        Text(RoadTax.message(due, today) + " Tap Renewed once it's done and I'll remind you again next year.", color = Color(0xFFF1E4DA), fontSize = 18.sp)
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            WideKey("Remind me tomorrow", Modifier.weight(1f), lit = true) { prefs.snoozeTax(today.toString()) }
            WideKey("Renewed", Modifier.weight(1f)) { prefs.changeTaxDue(due.plusYears(1).toString()) }
        }
    }
}

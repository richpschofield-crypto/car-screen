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
import uk.schofield.carscreen.DueDate
import uk.schofield.carscreen.Prefs
import java.time.LocalDate

/** Road tax and the MOT: where each date is kept (on the tablet only) and what its reminder says. */
enum class Reminder(val title: String, val doneLabel: String, private val note: String) {
    TAX("Road tax", "Renewed", " Tap Renewed once it's done and I'll remind you again next year."),
    MOT("MOT", "Passed", " Tap Passed once it's done and I'll remind you again next year. If the new certificate has a different date, change it in Settings.");

    fun date(prefs: Prefs): LocalDate? = DueDate.parse(if (this == TAX) prefs.taxDue else prefs.motDue)
    fun change(prefs: Prefs, day: LocalDate) = if (this == TAX) prefs.changeTaxDue(day.toString()) else prefs.changeMotDue(day.toString())
    fun snooze(prefs: Prefs, today: LocalDate) = if (this == TAX) prefs.snoozeTax(today.toString()) else prefs.snoozeMot(today.toString())
    fun showNow(prefs: Prefs, today: LocalDate): Boolean = DueDate.showNow(date(prefs), if (this == TAX) prefs.taxSnoozed else prefs.motSnoozed, today)
    fun message(due: LocalDate, today: LocalDate) = DueDate.message(due, today) + note

    fun pick(context: Context, prefs: Prefs) {
        val start = date(prefs) ?: LocalDate.now()
        DatePickerDialog(context, { _, y, m, d -> change(prefs, LocalDate.of(y, m + 1, d)) },
            start.year, start.monthValue - 1, start.dayOfMonth).show()
    }
}

@Composable
fun ReminderCard(which: Reminder, prefs: Prefs, today: LocalDate, modifier: Modifier = Modifier) {
    val due = which.date(prefs) ?: return
    Column(
        modifier.width(520.dp)
            .background(Color(0xFA150D0A), RoundedCornerShape(24.dp))
            .border(2.dp, Color(0xFFFFB020), RoundedCornerShape(24.dp))
            .pointerInput(Unit) {}
            .padding(24.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Text(which.title, color = Color.White, fontSize = 28.sp, fontWeight = FontWeight.Bold)
        Text(which.message(due, today), color = Color(0xFFF1E4DA), fontSize = 18.sp)
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            WideKey("Remind me tomorrow", Modifier.weight(1f), lit = true) { which.snooze(prefs, today) }
            WideKey(which.doneLabel, Modifier.weight(1f)) { which.change(prefs, due.plusYears(1)) }
        }
    }
}

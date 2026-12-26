package uk.schofield.carscreen.ui

import android.app.DatePickerDialog
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import uk.schofield.carscreen.trip.Economy
import uk.schofield.carscreen.trip.Fill
import uk.schofield.carscreen.trip.PastTrip
import uk.schofield.carscreen.trip.PendingFill
import uk.schofield.carscreen.trip.TripMaths
import uk.schofield.carscreen.trip.TripView
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.Locale
import kotlin.math.roundToInt

private fun f1(v: Double) = "%.1f".format(Locale.UK, v)
private fun pounds(v: Double) = "£%.2f".format(Locale.UK, v)
/** 1.459 shows as 145.9p, and 1.46 as 146p. */
private fun pence(v: Double) = f1(v * 100).removeSuffix(".0") + "p"
private fun local(at: Long) = Instant.ofEpochMilli(at).atZone(ZoneId.systemDefault())
private val clockTime = DateTimeFormatter.ofPattern("HH:mm", Locale.UK)
private val day = DateTimeFormatter.ofPattern("d MMM", Locale.UK)

/** This trip, this tank and the fuel log. */
@Composable
fun TripFuelScreen(
    v: TripView,
    miles: Boolean,
    parked: Boolean,
    onBack: () -> Unit,
    onResetTrip: () -> Unit,
    onAdd: () -> Unit,
    onOpenFill: (Fill) -> Unit,
    onPastTrips: () -> Unit = {},
) {
    val p = LocalPalette.current
    val unit = if (miles) "mi" else "km"
    fun dist(km: Double) = if (miles) km / TripMaths.KM_PER_MILE else km
    Column(Modifier.fillMaxSize().background(p.bg)) {
        Row(
            Modifier.fillMaxWidth().height(64.dp).padding(horizontal = 16.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text("Trip and fuel", color = p.text, fontSize = 26.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
            ActionButton("Past trips", onClick = onPastTrips)
            ActionButton("Back", primary = true, onClick = onBack)
        }
        Box(Modifier.fillMaxWidth().height(1.dp).background(p.border))
        Row(Modifier.weight(1f).fillMaxWidth().padding(16.dp), horizontalArrangement = Arrangement.spacedBy(16.dp)) {
            // This trip
            Column(Modifier.weight(1f).fillMaxHeight(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Row(Modifier.heightIn(min = 52.dp), verticalAlignment = Alignment.CenterVertically) {
                    Text(if (v.tripRunning || v.trip == null) "This trip" else "Last trip", color = p.text, fontSize = 22.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
                    if (v.tripRunning) ActionButton("Reset trip", onClick = onResetTrip)
                }
                val t = v.trip
                val l = v.tripLitres
                // The engine estimate means nothing until there's real fuel to check it against.
                val waiting = if (v.fills.isEmpty()) "Add a fill-up to see this" else "Shows once you've used about 5 litres"
                Row(Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Figure("Distance", t?.let { f1(dist(it.km)) }, unit,
                        t?.let { "Started " + clockTime.format(local(it.startAt)) + if (v.tripRunning) "" else ", " + day.format(local(it.startAt)) } ?: "Starts when you drive off", Modifier.weight(1f))
                    // Too short a run gives silly figures, so wait for a mile or so.
                    Figure("Average, about", if (t != null && l != null && t.km > 2 && l > 0.05) f1(TripMaths.mpg(t.km, l)) else null, "mpg",
                        v.lastFiveMpg?.let { "Last trips: ${f1(it)} mpg" } ?: if (t != null && l == null) waiting else "Shows after a mile or so", Modifier.weight(1f))
                }
                Row(Modifier.weight(1f), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Figure("Fuel used, about", l?.let(::f1), "litres", if (t != null && l == null) waiting else "From the engine and fuel gauge", Modifier.weight(1f))
                    Figure("Trip cost, about", v.tripCost?.let(::pounds), "", if (t != null && l == null) waiting else (t?.price ?: v.price)?.let { "At ${pence(it)} a litre" } ?: "Add a fill-up to see this", Modifier.weight(1f))
                }
            }
            // This tank and the log
            Column(Modifier.weight(1.15f).fillMaxHeight(), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Panel(Modifier.fillMaxWidth()) {
                    Column(Modifier.padding(horizontal = 18.dp, vertical = 14.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
                        Text("Since your last fill-up", color = p.text, fontSize = 20.sp, fontWeight = FontWeight.Bold)
                        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                            Small("Driven", v.tankKm?.let { "${dist(it).roundToInt()} $unit" }, Modifier.weight(1f))
                            Small("Average", v.tankEconomy?.let { "${f1(it.mpg)} mpg" }, Modifier.weight(1.2f))
                            Small("Cost", v.tankCost?.let(::pounds), Modifier.weight(1f))
                            Small("Left, about", v.rangeKm?.let { "${(dist(it) / 5).roundToInt() * 5} $unit" }, Modifier.weight(1f))
                        }
                        Text(
                            v.tankEconomy?.let { e -> "About ${f1(e.litres)} litres used, ${pence((v.price ?: 0.0) * e.litres / dist(e.km))} a ${if (miles) "mile" else "km"}. From the fuel gauge, so not exact." }
                                ?: if (v.fills.isEmpty()) "Add your last fill-up to start this off." else "The average and cost show once you've used about 5 litres.",
                            color = p.muted, fontSize = 14.sp,
                        )
                    }
                }
                Panel(Modifier.weight(1f).fillMaxWidth()) {
                    Column(Modifier.padding(horizontal = 18.dp, vertical = 12.dp)) {
                        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                            Column(Modifier.weight(1f)) {
                                Text("Fuel log", color = p.text, fontSize = 20.sp, fontWeight = FontWeight.Bold)
                                if (!parked) Text("Changes can be made once you've stopped.", color = p.muted, fontSize = 14.sp)
                            }
                            ActionButton(if (v.pending != null) "Finish fill-up" else "Fuelled up", primary = true, enabled = parked, onClick = onAdd)
                        }
                        Spacer(Modifier.height(6.dp))
                        LogRow("Date", "Litres", "Per litre", "Total", "mpg after", head = true)
                        Box(Modifier.fillMaxWidth().height(1.dp).background(p.border))
                        if (v.fills.isEmpty()) Text("No fill-ups yet.", color = p.muted, fontSize = 17.sp, modifier = Modifier.padding(vertical = 14.dp))
                        else LazyColumn(Modifier.weight(1f)) {
                            items(v.fills) { (f, e) ->
                                LogRow(
                                    day.format(local(f.at)) + if (f.brim) " · full" else "", f1(f.litres), pence(f.price), pounds(f.total), economy(e),
                                    modifier = Modifier.clickable(enabled = parked) { onOpenFill(f) },
                                )
                                Box(Modifier.fillMaxWidth().height(1.dp).background(p.border))
                            }
                        }
                    }
                }
            }
        }
    }
}

private val tripDay = DateTimeFormatter.ofPattern("EEE d MMM", Locale.UK)

/** Every trip the tablet has kept, newest first. */
@Composable
fun PastTripsScreen(trips: List<PastTrip>, miles: Boolean, onBack: () -> Unit) {
    val p = LocalPalette.current
    val widths = listOf(1.4f, 1.7f, 1f, 1f, 1f)
    Column(Modifier.fillMaxSize().background(p.bg)) {
        Row(
            Modifier.fillMaxWidth().height(64.dp).padding(horizontal = 16.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp),
        ) {
            Text("Past trips", color = p.text, fontSize = 26.sp, fontWeight = FontWeight.Bold, modifier = Modifier.weight(1f))
            ActionButton("Back", primary = true, onClick = onBack)
        }
        Box(Modifier.fillMaxWidth().height(1.dp).background(p.border))
        Column(Modifier.weight(1f).fillMaxWidth().padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp)) {
            Text("Breaks of up to an hour count as one trip. The mpg and cost are estimates.", color = p.muted, fontSize = 14.sp)
            Panel(Modifier.weight(1f).fillMaxWidth()) {
                Column(Modifier.padding(horizontal = 18.dp, vertical = 12.dp)) {
                    TripRow(listOf("Date", "Time", if (miles) "Miles" else "km", "mpg", "Cost"), widths, head = true)
                    Box(Modifier.fillMaxWidth().height(1.dp).background(p.border))
                    if (trips.isEmpty()) Text("No trips yet. They're added by themselves when you drive.", color = p.muted, fontSize = 17.sp, modifier = Modifier.padding(vertical = 14.dp))
                    else LazyColumn(Modifier.weight(1f)) {
                        items(trips) { (t, l, cost, running) ->
                            val from = clockTime.format(local(t.startAt))
                            TripRow(
                                listOf(
                                    tripDay.format(local(t.startAt)),
                                    if (running) "$from, this trip" else "$from to ${clockTime.format(local(t.lastActive))}",
                                    f1(if (miles) t.km / TripMaths.KM_PER_MILE else t.km),
                                    if (l != null && t.km > 2 && l > 0.05) f1(TripMaths.mpg(t.km, l)) else "–",
                                    cost?.let(::pounds) ?: "–",
                                ), widths,
                            )
                            Box(Modifier.fillMaxWidth().height(1.dp).background(p.border))
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun TripRow(cells: List<String>, widths: List<Float>, head: Boolean = false) {
    val p = LocalPalette.current
    Row(Modifier.fillMaxWidth().heightIn(min = if (head) 32.dp else 52.dp), verticalAlignment = Alignment.CenterVertically) {
        cells.forEachIndexed { i, s ->
            Text(s, color = if (head) p.muted else p.text, fontSize = if (head) 15.sp else 19.sp, maxLines = 1,
                fontWeight = if (head) FontWeight.SemiBold else FontWeight.Medium,
                textAlign = if (i < 2) TextAlign.Start else TextAlign.End, modifier = Modifier.weight(widths[i]))
        }
    }
}

private fun economy(e: Economy?) = e?.let { (if (it.exact) "" else "~") + f1(it.mpg) } ?: "–"

@Composable
private fun LogRow(date: String, litres: String, price: String, total: String, mpg: String, modifier: Modifier = Modifier, head: Boolean = false) {
    val p = LocalPalette.current
    Row(modifier.fillMaxWidth().heightIn(min = if (head) 30.dp else 48.dp), verticalAlignment = Alignment.CenterVertically) {
        listOf(date to 1.5f, litres to 0.8f, price to 1f, total to 1f, mpg to 1f).forEachIndexed { i, (s, w) ->
            Text(s, color = if (head) p.muted else p.text, fontSize = if (head) 14.sp else 17.sp, maxLines = 1,
                fontWeight = if (head) FontWeight.SemiBold else FontWeight.Medium,
                textAlign = if (i == 0) TextAlign.Start else TextAlign.End, modifier = Modifier.weight(w))
        }
    }
}

@Composable
private fun Figure(title: String, value: String?, unit: String, note: String, modifier: Modifier) {
    val p = LocalPalette.current
    Panel(modifier.fillMaxHeight()) {
        Column(Modifier.fillMaxSize().padding(horizontal = 18.dp, vertical = 12.dp), verticalArrangement = Arrangement.SpaceEvenly) {
            Text(title, color = p.muted, fontSize = 16.sp, fontWeight = FontWeight.Medium, maxLines = 1)
            Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(value ?: "–", color = p.text, fontSize = 42.sp, fontWeight = FontWeight.Bold, maxLines = 1, modifier = Modifier.alignByBaseline())
                if (value != null && unit.isNotEmpty()) Text(unit, color = p.muted, fontSize = 19.sp, maxLines = 1, modifier = Modifier.alignByBaseline())
            }
            Text(note, color = p.muted, fontSize = 14.sp, maxLines = 2, overflow = TextOverflow.Ellipsis)
        }
    }
}

@Composable
private fun Small(title: String, value: String?, modifier: Modifier) {
    val p = LocalPalette.current
    Column(modifier) {
        Text(title, color = p.muted, fontSize = 14.sp, maxLines = 1)
        Text(value ?: "–", color = p.text, fontSize = 21.sp, fontWeight = FontWeight.Bold, maxLines = 1)
    }
}

/**
 * Fill-up details: for one the gauge spotted ([pending]), one already in the log ([editing]), or a new one.
 * [onSave] gets litres, pounds per litre, whether it was to the brim, and for an earlier day when it was
 * and the car's distance reading then.
 */
@Composable
fun FillUpDialog(
    pending: PendingFill?,
    editing: Fill? = null,
    tankLitres: Double,
    onSave: (Double, Double, Boolean, Long?, Double?) -> Unit,
    onLater: () -> Unit,
    onNoFill: () -> Unit = {},
    onRemove: () -> Unit = {},
) {
    val p = LocalPalette.current
    val context = LocalContext.current
    val guess = pending?.let { ((it.afterPct - it.beforePct) / 100 * tankLitres) }
    var litresText by rememberSaveable { mutableStateOf(editing?.let { trim(it.litres) } ?: guess?.let(::f1) ?: "") }
    var moneyText by rememberSaveable { mutableStateOf(editing?.let { trim(it.price) } ?: "") }
    var perLitre by rememberSaveable { mutableStateOf(editing != null) }
    var brim by rememberSaveable { mutableStateOf(editing?.brim ?: false) }
    var earlier by rememberSaveable { mutableStateOf<String?>(null) }
    var counterText by rememberSaveable { mutableStateOf("") }

    val litres = number(litresText)?.takeIf { it > 0 && it <= tankLitres * 1.1 }
    val money = number(moneyText)
    val price = when {
        litres == null || money == null -> null
        perLitre -> TripMaths.pricePerLitre(money)
        else -> money / litres
    }?.takeIf { it in 0.5..5.0 }

    AlertDialog(
        onDismissRequest = {},
        containerColor = p.panel,
        title = { Text(if (editing != null) "Fill-up on ${day.format(local(editing.at))}" else if (pending != null) "Fill-up spotted" else "Fuelled up", color = p.text, fontWeight = FontWeight.Bold) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                if (pending != null && guess != null)
                    Text("The gauge went from ${pending.beforePct.roundToInt()}% to ${pending.afterPct.roundToInt()}%, about ${guess.roundToInt()} litres. Check the litres against your receipt.", color = p.muted, fontSize = 15.sp)
                if (pending == null && editing == null) Segmented(listOf("Today" to (earlier == null), (earlier?.let { day.format(LocalDate.parse(it)) } ?: "Earlier") to (earlier != null))) { i ->
                    if (i == 0) earlier = null else {
                        val d = earlier?.let(LocalDate::parse) ?: LocalDate.now().minusDays(1)
                        DatePickerDialog(context, { _, y, m, dd -> earlier = LocalDate.of(y, m + 1, dd).takeIf { it.isBefore(LocalDate.now()) }?.toString() }, d.year, d.monthValue - 1, d.dayOfMonth)
                            .apply { datePicker.maxDate = System.currentTimeMillis() }.show()
                    }
                }
                Row(horizontalArrangement = Arrangement.spacedBy(12.dp), verticalAlignment = Alignment.Bottom) {
                    NumberBox("Litres", litresText, Modifier.weight(1f)) { litresText = it }
                    NumberBox(if (perLitre) "Price per litre" else "Total paid (£)", moneyText, Modifier.weight(1f)) { moneyText = it }
                }
                Segmented(listOf("Total paid" to !perLitre, "Price per litre" to perLitre)) { perLitre = it == 1; moneyText = "" }
                Segmented(listOf("Part fill" to !brim, "To the brim" to brim)) { brim = it == 1 }
                if (earlier != null) NumberBox("Distance reading that day, in km (optional, from a car scan)", counterText, Modifier.fillMaxWidth()) { counterText = it }
                Text(
                    when {
                        litres != null && price != null -> "${f1(litres)} litres at ${pence(price)} is ${pounds(litres * price)}."
                        litresText.isNotEmpty() && litres == null -> "That's more than the tank holds. Check the litres."
                        litres != null && money != null -> "That price doesn't look right. Check it against your receipt."
                        else -> "Your trips will use this price until the next fill-up."
                    },
                    color = p.text, fontSize = 15.sp, fontWeight = FontWeight.SemiBold,
                )
            }
        },
        confirmButton = {
            ActionButton("Save", primary = true, enabled = litres != null && price != null) {
                val at = earlier?.let { LocalDate.parse(it).atTime(12, 0).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli() }
                onSave(litres!!, price!!, brim, at, if (at != null) number(counterText) else null)
            }
        },
        dismissButton = {
            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                if (editing != null) {
                    var sure by remember { mutableStateOf(false) }
                    ActionButton(if (sure) "Tap again to remove" else "Remove") { if (sure) onRemove() else sure = true }
                }
                if (pending != null) ActionButton("Didn't fill up", onClick = onNoFill)
                ActionButton(if (pending != null) "Later" else "Cancel", onClick = onLater)
            }
        },
    )
}

private fun number(s: String) = s.replace(',', '.').toDoubleOrNull()
private fun trim(v: Double) = "%.3f".format(Locale.UK, v).trimEnd('0').trimEnd('.')

@Composable
private fun NumberBox(label: String, value: String, modifier: Modifier, onChange: (String) -> Unit) {
    val p = LocalPalette.current
    Column(modifier, verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(label, color = p.muted, fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
        Box(
            Modifier.fillMaxWidth().heightIn(min = 52.dp)
                .background(p.panel2, RoundedCornerShape(10.dp))
                .border(1.dp, p.border, RoundedCornerShape(10.dp))
                .padding(horizontal = 12.dp),
            contentAlignment = Alignment.CenterStart,
        ) {
            BasicTextField(
                value = value,
                onValueChange = { v -> onChange(v.filter { it.isDigit() || it == '.' || it == ',' }.take(7)) },
                singleLine = true,
                textStyle = TextStyle(color = p.text, fontSize = 22.sp),
                cursorBrush = SolidColor(p.text),
                keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal, imeAction = ImeAction.Done),
                modifier = Modifier.fillMaxWidth(),
            )
        }
    }
}

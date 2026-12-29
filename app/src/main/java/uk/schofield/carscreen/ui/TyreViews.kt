package uk.schofield.carscreen.ui

import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.clickable
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import uk.schofield.carscreen.R
import uk.schofield.carscreen.obd.BodyTest

private val Red = Color(0xFFFF6A5A)
private val Soft = Color(0xFFD9CFC8)

fun psiText(kpa: Double?): String = kpa?.let { "%.0f psi".format(BodyTest.psi(it)) } ?: "–"

/** The four pressures round the car. The picture faces right, so the car's left side is along the top. */
@Composable
fun TyrePanel(tyres: List<Double?>, low: List<Int>, usualSet: Boolean, onSetUsual: () -> Unit, modifier: Modifier = Modifier) {
    Column(
        modifier.fillMaxWidth().background(Color(0x14FFFFFF), RoundedCornerShape(16.dp)).padding(14.dp),
        verticalArrangement = Arrangement.spacedBy(6.dp),
    ) {
        Text("Tyres", color = Color.White, fontSize = 18.sp, fontWeight = FontWeight.Bold)
        Row(Modifier.fillMaxWidth()) { Wheel(3, tyres, low, Modifier.weight(1f)); Wheel(0, tyres, low, Modifier.weight(1f)) }
        Image(painterResource(R.drawable.car_top), contentDescription = "The car from above, facing right", contentScale = ContentScale.Crop,
            modifier = Modifier.fillMaxWidth().height(120.dp).clip(RoundedCornerShape(12.dp)))
        Row(Modifier.fillMaxWidth()) { Wheel(2, tyres, low, Modifier.weight(1f)); Wheel(1, tyres, low, Modifier.weight(1f)) }
        if (low.isEmpty() && tyres.size == 4 && tyres.none { it == null }) Row(
            Modifier.fillMaxWidth().background(Color(0x1FFFFFFF), RoundedCornerShape(12.dp)).clickable { onSetUsual() }.padding(vertical = 13.dp),
            horizontalArrangement = Arrangement.Center,
        ) { Text(if (usualSet) "Set these as right again" else "These are right: warn me if they drop", color = Color.White, fontSize = 15.sp, fontWeight = FontWeight.SemiBold) }
    }
}

@Composable
private fun Wheel(i: Int, tyres: List<Double?>, low: List<Int>, modifier: Modifier) {
    val bad = i in low
    Column(modifier, horizontalAlignment = Alignment.CenterHorizontally) {
        Text(psiText(tyres.getOrNull(i)), color = if (bad) Red else Color.White, fontSize = 24.sp, fontWeight = FontWeight.Bold)
        Text(BodyTest.WHEELS[i] + if (bad) " · low" else "", color = if (bad) Red else Soft, fontSize = 14.sp, textAlign = TextAlign.Center)
    }
}

@Composable
fun TyreCard(tyres: List<Double?>, low: List<Int>, onClose: () -> Unit) {
    Column(
        Modifier.width(520.dp)
            .background(Color(0xFA150D0A), RoundedCornerShape(24.dp))
            .border(2.dp, Red, RoundedCornerShape(24.dp))
            .pointerInput(Unit) {}
            .padding(24.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        Text(if (low.size == 1) "Low tyre" else "Low tyres", color = Color.White, fontSize = 28.sp, fontWeight = FontWeight.Bold)
        low.forEach { i -> Text("${BodyTest.WHEELS[i]}: ${psiText(tyres.getOrNull(i))}", color = Red, fontSize = 24.sp, fontWeight = FontWeight.Bold) }
        Text("Check it before you drive on. If it's flat or damaged, don't drive on it.", color = Color(0xFFF1E4DA), fontSize = 18.sp)
        WideKey("OK", Modifier.fillMaxWidth(), lit = true, onClick = onClose)
    }
}

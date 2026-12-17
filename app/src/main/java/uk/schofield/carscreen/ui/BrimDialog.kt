package uk.schofield.carscreen.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp

/** Asks how many litres went in when the tank was filled to the brim. */
@Composable
fun BrimDialog(onSave: (Float) -> Unit, onCancel: () -> Unit) {
    val p = LocalPalette.current
    var text by remember { mutableStateOf("") }
    val litres = text.replace(',', '.').toFloatOrNull()
    val save = { if (litres != null && litres > 0f) onSave(litres) }
    AlertDialog(
        onDismissRequest = onCancel,
        containerColor = p.panel,
        title = { Text("Filled to the brim", color = p.text, fontWeight = FontWeight.Bold) },
        text = {
            Column(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                Text("How many litres went in? Do this with the engine running, so the car's full reading is known.", color = p.muted, fontSize = 15.sp)
                Box(
                    Modifier
                        .fillMaxWidth()
                        .heightIn(min = 52.dp)
                        .background(p.panel2, RoundedCornerShape(10.dp))
                        .border(1.dp, p.border, RoundedCornerShape(10.dp))
                        .padding(horizontal = 12.dp),
                    contentAlignment = Alignment.CenterStart,
                ) {
                    BasicTextField(
                        value = text,
                        onValueChange = { v -> text = v.filter { it.isDigit() || it == '.' || it == ',' }.take(5) },
                        singleLine = true,
                        textStyle = TextStyle(color = p.text, fontSize = 22.sp),
                        cursorBrush = SolidColor(p.text),
                        keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal, imeAction = ImeAction.Done),
                        keyboardActions = KeyboardActions(onDone = { save() }),
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            }
        },
        confirmButton = { ActionButton("Save", primary = true, enabled = litres != null && litres > 0f) { save() } },
        dismissButton = { ActionButton("Cancel") { onCancel() } },
    )
}

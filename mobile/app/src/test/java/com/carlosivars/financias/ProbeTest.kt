package com.carlosivars.financias
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.*
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.unit.dp
import androidx.compose.ui.test.junit4.createComposeRule
import com.carlosivars.financias.model.*
import com.carlosivars.financias.ui.components.*
import org.junit.*
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "es-rES-w390dp-h844dp-440dpi")
class ProbeTest {
  @get:Rule val c = createComposeRule()
  private fun dlg(x: @Composable ColumnScope.() -> Unit) { c.setContent { AlertDialog({}, {}, text = { Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()), content = x) }) }; c.waitForIdle() }
  @Test @Config(qualifiers = "w320dp-h470dp-mdpi") fun p1_formularioPantallaMinima() { c.setContent { TransactionFormDialog(Category.ALL, TransactionType.EXPENSE, {}, {}) }; c.waitForIdle() }
  @Test fun p2_cuatroCampos() = dlg { repeat(4) { OutlinedTextField("x", {}, Modifier.fillMaxWidth(), label = { Text("a") }) } }
  @Test fun p3_selector() = dlg { PickerField("Fecha", "Hoy", Icons.Default.CalendarMonth) {} }
  @Test fun p4_sufijo() = dlg { OutlinedTextField("", {}, Modifier.fillMaxWidth(), label = { Text("a") }, placeholder = { Text("0,00") }, suffix = { Text("e") }, singleLine = true) }
  @Test fun p5_chips() = dlg { Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) { TypeChip("Gasto", true, Color.Red) {}; TypeChip("Ingreso", false, Color.Red) {}; TypeChip("Traspaso", false, Color.Red) {} } }
  @Test fun p6_campoVacioUnaLinea() = dlg { OutlinedTextField("", {}, Modifier.fillMaxWidth(), label = { Text("a") }, placeholder = { Text("0,00") }, singleLine = true) }
}

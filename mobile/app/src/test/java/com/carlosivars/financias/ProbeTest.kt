package com.carlosivars.financias
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.*
import androidx.compose.material3.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.test.junit4.createComposeRule
import org.junit.*
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class ProbeTest {
  @get:Rule val c = createComposeRule()
  @Test fun a_campoEnDialogo() { c.setContent { AlertDialog({}, {}, text = { OutlinedTextField("", {}) }) }; c.waitForIdle() }
  @Test fun b_conScroll() { c.setContent { AlertDialog({}, {}, text = { Column(Modifier.verticalScroll(rememberScrollState())) { OutlinedTextField("", {}) } }) }; c.waitForIdle() }
  @Test fun c_variosSinScroll() { c.setContent { AlertDialog({}, {}, text = { Column { repeat(4) { OutlinedTextField("x", {}, Modifier.fillMaxWidth(), label={Text("a")}) } } }) }; c.waitForIdle() }
  @Test fun d_sinDialogo() { c.setContent { Column(Modifier.verticalScroll(rememberScrollState())) { repeat(4) { OutlinedTextField("x", {}, Modifier.fillMaxWidth(), label={Text("a")}) } } }; c.waitForIdle() }
}

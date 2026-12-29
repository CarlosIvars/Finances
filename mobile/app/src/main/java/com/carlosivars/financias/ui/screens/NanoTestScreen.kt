package com.carlosivars.financias.ui.screens

import android.os.SystemClock
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ArrowBack
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import com.carlosivars.financias.model.Category
import com.carlosivars.financias.notification.NanoCategorizer
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

private val SAMPLE_MERCHANTS = """
    MERCADONA AVD FRANCIA
    EL SUPER DE LOS PASTOR
    ARTURO SORIA
    REPSOL E.S. LA PLANA
    BARCELONA SANTS RENFE
    CONSUM COOPERATIVA
    FARMACIA LDO GARCIA
    NETFLIX.COM
    PAYPAL *STEAMGAMES
    LA TAGLIATELLA
    100 MONTADITOS
    DECATHLON CAMPANAR
    ZARA ONLINE
    PRIMARK VALENCIA
    IBERDROLA CLIENTES
    CLINICA DENTAL SONRIE
    AUTOESCUELA TURIA
    PARKING SABA
    KINEPOLIS PATERNA
    AMZN MKTP ES
""".trimIndent()

/** Banco de pruebas: no guarda nada, solo enseña qué responde Nano a cada comercio. */
@Composable
fun NanoTestScreen(
    categories: List<Category>,
    onBackClick: () -> Unit,
    modifier: Modifier = Modifier
) {
    val nano = remember { NanoCategorizer() }
    DisposableEffect(Unit) { onDispose { nano.close() } }

    val scope = rememberCoroutineScope()
    var status by remember { mutableStateOf<NanoCategorizer.Status?>(null) }
    var message by remember { mutableStateOf("Comprobando Gemini Nano…") }
    var busy by remember { mutableStateOf(false) }
    var merchants by rememberSaveable { mutableStateOf(SAMPLE_MERCHANTS) }
    val results = remember { mutableStateListOf<String>() }
    val names = categories.filter { !it.isIncome }.map { it.name }.distinct()

    fun launchStep(step: suspend () -> Unit) {
        scope.launch {
            busy = true
            try {
                step()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                message = "Error: ${e.message}"
            } finally {
                busy = false
            }
        }
    }

    suspend fun refreshStatus() {
        status = nano.status()
        message = "Estado de Nano: $status"
    }

    LaunchedEffect(Unit) { launchStep { refreshStatus() } }

    LazyColumn(
        modifier = modifier.fillMaxSize().statusBarsPadding().padding(horizontal = 16.dp),
        verticalArrangement = Arrangement.spacedBy(12.dp),
        contentPadding = PaddingValues(vertical = 16.dp)
    ) {
        item {
            Row(verticalAlignment = Alignment.CenterVertically) {
                IconButton(onClick = onBackClick) {
                    Icon(Icons.Default.ArrowBack, contentDescription = "Volver")
                }
                Text("Prueba de Gemini Nano", style = MaterialTheme.typography.titleLarge)
            }
        }
        item { Text(message) }
        if (status == NanoCategorizer.Status.DOWNLOADABLE) {
            item {
                Button(enabled = !busy, onClick = {
                    launchStep {
                        nano.download { message = "Descargando: ${it / 1_000_000} MB" }
                        refreshStatus()
                    }
                }) { Text("Descargar modelo") }
            }
        }
        item {
            OutlinedTextField(
                value = merchants,
                onValueChange = { merchants = it },
                label = { Text("Un comercio por línea") },
                modifier = Modifier.fillMaxWidth().heightIn(max = 240.dp)
            )
        }
        item {
            Button(enabled = !busy && status == NanoCategorizer.Status.AVAILABLE, onClick = {
                launchStep {
                    results.clear()
                    val lines = merchants.lines().map { it.trim() }.filter { it.isNotEmpty() }
                    lines.forEachIndexed { index, merchant ->
                        message = "Clasificando ${index + 1} de ${lines.size}…"
                        val start = SystemClock.elapsedRealtime()
                        val answer = try {
                            nano.ask(merchant, names)
                        } catch (e: CancellationException) {
                            throw e
                        } catch (e: Exception) {
                            "Error: ${e.message}"
                        }
                        results.add("$merchant → $answer (${SystemClock.elapsedRealtime() - start} ms)")
                    }
                    message = "Terminado: ${results.size} comercios"
                }
            }) { Text("Clasificar") }
        }
        items(results) { Text(it) }
    }
}

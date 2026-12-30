package com.carlosivars.financias.ui.screens

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ExpandLess
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.Visibility
import androidx.compose.material.icons.filled.VisibilityOff
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.FilterChip
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.LiveRegionMode
import androidx.compose.ui.semantics.heading
import androidx.compose.ui.semantics.liveRegion
import androidx.compose.ui.semantics.semantics
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.input.PasswordVisualTransformation
import androidx.compose.ui.text.input.VisualTransformation
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.carlosivars.financias.ui.components.BackTopBar
import com.carlosivars.financias.ui.theme.ExpenseRed
import com.carlosivars.financias.ui.theme.IncomeGreen
import com.carlosivars.financias.utils.AppDates
import kotlinx.coroutines.launch

data class SettingsState(
    val serverUrl: String = "",
    val username: String = "",
    val isConnected: Boolean = false,
    val syncStatus: String = "",
    val isAutoSyncOn: Boolean = false,
    val manualToken: String = "",
    val cloudflareId: String = "",
    val cloudflareSecret: String = "",
    val theme: String = "SYSTEM",
    val isAppLockOn: Boolean = false,
    val canLock: Boolean = true,
    val isAiOn: Boolean = false,
    val geminiKey: String = "",
    val geminiModel: String = "",
    val version: String = ""
)

typealias Outcome = Pair<Boolean, String>

/** Todo lo que se puede hacer desde Ajustes. Cada acción devuelve si fue bien y qué contar. */
interface SettingsActions {
    suspend fun login(serverUrl: String, username: String, password: String): Outcome
    suspend fun connectWithToken(serverUrl: String, token: String): Outcome
    suspend fun sync(): Outcome
    suspend fun testConnection(): Outcome
    suspend fun pendingCount(): Int
    suspend fun replaceWithServerData(): Outcome
    fun logout()
    fun setAutoSync(on: Boolean)
    fun setCloudflare(id: String, secret: String)
    fun setTheme(theme: String)
    fun setAppLock(on: Boolean)
    fun setAi(on: Boolean, key: String, model: String)
    suspend fun testAi(): Outcome
    suspend fun exportTo(uri: android.net.Uri): Outcome
    suspend fun restoreFrom(uri: android.net.Uri): Outcome
    suspend fun clearLocalData()
}

private val MODELS = listOf("gemini-3.8-flash" to "3.8 Flash", "gemini-3.5-flash-lite" to "3.5 Lite", "gemini-3.1-pro-preview" to "3.1 Pro")

@Composable
fun SettingsScreen(state: SettingsState, actions: SettingsActions, onBackClick: () -> Unit) {
    val scope = rememberCoroutineScope()
    var busy by remember { mutableStateOf<String?>(null) }
    // El resultado se muestra en la sección donde se pulsó.
    var outcome by remember { mutableStateOf<Pair<String, Outcome>?>(null) }
    var confirmReplace by remember { mutableStateOf<Int?>(null) }
    var confirmClear by rememberSaveable { mutableStateOf(false) }

    fun run(section: String, action: suspend () -> Outcome) {
        if (busy != null) return
        scope.launch {
            busy = section
            outcome = null
            outcome = section to action()
            busy = null
        }
    }

    val saveFile = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/json")) { uri ->
        if (uri != null) run("backup") { actions.exportTo(uri) }
    }
    val openFile = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
        if (uri != null) run("backup") { actions.restoreFrom(uri) }
    }

    Scaffold(
        topBar = { BackTopBar("Ajustes", onBackClick) },
        containerColor = MaterialTheme.colorScheme.background
    ) { padding ->
        LazyColumn(
            modifier = Modifier.fillMaxSize().padding(padding).padding(horizontal = 20.dp),
            contentPadding = PaddingValues(top = 8.dp, bottom = 40.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp)
        ) {
            item {
                Section("Conexión con la web") {
                    if (state.isConnected) {
                        ConnectedAccount(state, actions, busy == "account", ::run) {
                            scope.launch { confirmReplace = actions.pendingCount() }
                        }
                    } else {
                        LoginForm(state, actions, busy == "account", ::run)
                    }
                    Result(outcome, "account")
                }
            }
            item {
                Section("Apariencia") {
                    Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        listOf("SYSTEM" to "Como el teléfono", "LIGHT" to "Claro", "DARK" to "Oscuro").forEach { (id, label) ->
                            FilterChip(selected = state.theme == id, onClick = { actions.setTheme(id) }, label = { Text(label, fontSize = 13.sp) })
                        }
                    }
                }
            }
            item {
                Section("Seguridad") {
                    SwitchRow(
                        "Bloquear la app",
                        if (state.canLock) "Pide la huella, el PIN o el patrón del teléfono al abrirla."
                        else "Primero pon un PIN, patrón o huella en los ajustes del teléfono.",
                        state.isAppLockOn, enabled = state.canLock || state.isAppLockOn, onChange = actions::setAppLock
                    )
                }
            }
            item {
                Section("Copia de seguridad") {
                    Hint("El archivo contiene tus movimientos sin cifrar. Guárdalo en un sitio de confianza.")
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        OutlinedButton(
                            onClick = { saveFile.launch("financias-${AppDates.today()}.json") },
                            enabled = busy == null, modifier = Modifier.weight(1f)
                        ) { Text("Guardar copia") }
                        OutlinedButton(
                            onClick = { openFile.launch(arrayOf("application/json", "text/plain", "application/octet-stream")) },
                            enabled = busy == null, modifier = Modifier.weight(1f)
                        ) { Text("Restaurar") }
                    }
                    Result(outcome, "backup")
                    HorizontalDivider()
                    TextButton(onClick = { confirmClear = true }) { Text("Vaciar los datos de este móvil", color = ExpenseRed) }
                }
            }
            item { AiSection(state, actions, busy == "ai", ::run) { Result(outcome, "ai") } }
            item {
                Text(
                    "FinancIAs ${state.version}", modifier = Modifier.fillMaxWidth().padding(8.dp),
                    fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
    }

    confirmReplace?.let { pending ->
        AlertDialog(
            onDismissRequest = { confirmReplace = null },
            title = { Text("¿Volver a descargar todo?") },
            text = {
                Text(
                    "Lo que hay en el móvil se sustituye por lo que hay en la web." +
                        when (pending) {
                            0 -> " No tienes cambios sin subir."
                            1 -> " Tienes 1 cambio sin subir que se perderá. Si lo quieres, cancela y sincroniza antes."
                            else -> " Tienes $pending cambios sin subir que se perderán. Si los quieres, cancela y sincroniza antes."
                        }
                )
            },
            confirmButton = {
                Button(onClick = { confirmReplace = null; run("account") { actions.replaceWithServerData() } }) {
                    Text(if (pending == 0) "Descargar" else "Descargar y perder cambios")
                }
            },
            dismissButton = { TextButton(onClick = { confirmReplace = null }) { Text("Cancelar") } }
        )
    }
    if (confirmClear) {
        AlertDialog(
            onDismissRequest = { confirmClear = false },
            title = { Text("¿Vaciar los datos del móvil?") },
            text = {
                Text(
                    if (state.isConnected) "Se borran los movimientos y presupuestos de este móvil. En la web no cambia nada y volverán a descargarse al sincronizar. Lo que no hayas subido se pierde."
                    else "Se borran los movimientos y presupuestos de este móvil. No estás conectado con la web, así que solo podrás recuperarlos con una copia."
                )
            },
            confirmButton = {
                Button(
                    onClick = { confirmClear = false; run("backup") { actions.clearLocalData(); true to "Datos del móvil borrados." } },
                    colors = ButtonDefaults.buttonColors(containerColor = ExpenseRed)
                ) { Text("Vaciar", color = Color.White) }
            },
            dismissButton = { TextButton(onClick = { confirmClear = false }) { Text("Cancelar") } }
        )
    }
}

@Composable
private fun ConnectedAccount(
    state: SettingsState, actions: SettingsActions, busy: Boolean,
    run: (String, suspend () -> Outcome) -> Unit, onReplace: () -> Unit
) {
    Text(
        if (state.username.isBlank()) "Conectado con un token" else "Conectado como ${state.username}",
        fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.onSurface
    )
    Hint("${state.serverUrl}\n${state.syncStatus}")
    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        BusyButton("Sincronizar", busy, Modifier.weight(1f)) { run("account") { actions.sync() } }
        OutlinedButton(onClick = { run("account") { actions.testConnection() } }, enabled = !busy, modifier = Modifier.weight(1f)) {
            Text("Probar conexión", maxLines = 1, fontSize = 13.sp)
        }
    }
    SwitchRow("Sincronizar sola cada hora", "También con la app cerrada.", state.isAutoSyncOn, onChange = actions::setAutoSync)
    HorizontalDivider()
    Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween) {
        TextButton(onClick = onReplace, enabled = !busy) { Text("Volver a descargar todo", fontSize = 13.sp) }
        TextButton(onClick = actions::logout, enabled = !busy) { Text("Cerrar sesión", fontSize = 13.sp, color = ExpenseRed) }
    }
}

@Composable
private fun LoginForm(
    state: SettingsState, actions: SettingsActions, busy: Boolean, run: (String, suspend () -> Outcome) -> Unit
) {
    var url by rememberSaveable { mutableStateOf(state.serverUrl) }
    var username by rememberSaveable { mutableStateOf(state.username) }
    var password by remember { mutableStateOf("") }
    var token by remember { mutableStateOf("") }
    var showAdvanced by rememberSaveable { mutableStateOf(state.cloudflareId.isNotBlank()) }

    Hint("Entra con el mismo usuario y contraseña que en la web para tener tus movimientos en los dos sitios.")
    Field("Dirección de la web", url, { url = it }, placeholder = "https://finanzas.ejemplo.es", type = KeyboardType.Uri)
    Field("Usuario", username, { username = it })
    Field("Contraseña", password, { password = it }, secret = true)
    BusyButton("Conectar", busy, Modifier.fillMaxWidth(), enabled = url.isNotBlank() && username.isNotBlank() && password.isNotEmpty()) {
        run("account") { actions.login(url, username.trim(), password).also { if (it.first) password = "" } }
    }
    Expander("Opciones avanzadas", showAdvanced) { showAdvanced = !showAdvanced }
    if (showAdvanced) {
        Hint("Si tu servidor está detrás de Cloudflare Access, pon aquí los datos del token de servicio.")
        Field("CF-Access-Client-Id", state.cloudflareId, { actions.setCloudflare(it, state.cloudflareSecret) })
        Field("CF-Access-Client-Secret", state.cloudflareSecret, { actions.setCloudflare(state.cloudflareId, it) }, secret = true)
        HorizontalDivider()
        Hint("Si entras en la web con Google y no tienes contraseña, usa un token de sincronización creado en el servidor.")
        Field("Token de sincronización", token, { token = it }, secret = true)
        OutlinedButton(
            onClick = { run("account") { actions.connectWithToken(url, token) } },
            enabled = !busy && url.isNotBlank() && token.isNotBlank(), modifier = Modifier.fillMaxWidth()
        ) { Text("Conectar con token") }
    }
}

@Composable
private fun AiSection(
    state: SettingsState, actions: SettingsActions, busy: Boolean,
    run: (String, suspend () -> Outcome) -> Unit, result: @Composable () -> Unit
) {
    Section("Categorías con IA (opcional)") {
        SwitchRow(
            "Usar Gemini", "Solo para comercios que la app no reconoce. Envía a Google el concepto y el importe de ese movimiento.",
            state.isAiOn
        ) { actions.setAi(it, state.geminiKey, state.geminiModel) }
        if (state.isAiOn) {
            Field("Tu clave de Gemini", state.geminiKey, { actions.setAi(true, it.trim(), state.geminiModel) }, secret = true)
            Row(Modifier.horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                MODELS.forEach { (id, label) ->
                    FilterChip(
                        selected = state.geminiModel == id, label = { Text(label, fontSize = 13.sp) },
                        onClick = { actions.setAi(true, state.geminiKey, id) }
                    )
                }
            }
            BusyButton("Probar", busy, Modifier.fillMaxWidth(), enabled = state.geminiKey.isNotBlank()) { run("ai") { actions.testAi() } }
            result()
        }
    }
}

@Composable
private fun Section(title: String, content: @Composable ColumnScope.() -> Unit) {
    Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
        Text(
            title, fontSize = 17.sp, fontWeight = FontWeight.Bold,
            color = MaterialTheme.colorScheme.onBackground, modifier = Modifier.semantics { heading() }
        )
        Card(
            modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(16.dp),
            colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
            border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.35f))
        ) { Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(10.dp), content = content) }
    }
}

@Composable
private fun Hint(text: String) = Text(text, fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)

@Composable
private fun Result(outcome: Pair<String, Outcome>?, section: String) {
    val (success, message) = outcome?.takeIf { it.first == section }?.second ?: return
    Text(
        message, fontSize = 13.sp, fontWeight = FontWeight.Medium, color = if (success) IncomeGreen else ExpenseRed,
        modifier = Modifier.semantics { liveRegion = LiveRegionMode.Polite }
    )
}

@Composable
private fun SwitchRow(title: String, subtitle: String, checked: Boolean, enabled: Boolean = true, onChange: (Boolean) -> Unit) {
    Row(Modifier.fillMaxWidth(), verticalAlignment = Alignment.CenterVertically) {
        Column(Modifier.weight(1f).padding(end = 12.dp)) {
            Text(title, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.onSurface)
            Hint(subtitle)
        }
        Switch(checked = checked, onCheckedChange = onChange, enabled = enabled)
    }
}

@Composable
private fun BusyButton(label: String, busy: Boolean, modifier: Modifier, enabled: Boolean = true, onClick: () -> Unit) {
    Button(onClick = onClick, enabled = enabled && !busy, modifier = modifier) {
        if (busy) CircularProgressIndicator(Modifier.size(18.dp), strokeWidth = 2.dp) else Text(label, fontSize = 13.sp)
    }
}

@Composable
private fun Expander(label: String, open: Boolean, onClick: () -> Unit) {
    TextButton(onClick = onClick) {
        Text(label, fontSize = 13.sp)
        Icon(if (open) Icons.Default.ExpandLess else Icons.Default.ExpandMore, contentDescription = null)
    }
}

@Composable
private fun Field(
    label: String, value: String, onChange: (String) -> Unit,
    placeholder: String = "", secret: Boolean = false, type: KeyboardType = KeyboardType.Text
) {
    var visible by remember { mutableStateOf(false) }
    OutlinedTextField(
        value = value,
        onValueChange = onChange,
        label = { Text(label) },
        placeholder = { Text(placeholder) },
        singleLine = true,
        visualTransformation = if (secret && !visible) PasswordVisualTransformation() else VisualTransformation.None,
        keyboardOptions = KeyboardOptions(
            capitalization = KeyboardCapitalization.None, autoCorrectEnabled = false,
            keyboardType = if (secret) KeyboardType.Password else type
        ),
        trailingIcon = if (!secret) null else {
            {
                IconButton(onClick = { visible = !visible }) {
                    Icon(
                        if (visible) Icons.Default.VisibilityOff else Icons.Default.Visibility,
                        contentDescription = if (visible) "Ocultar" else "Mostrar"
                    )
                }
            }
        },
        shape = RoundedCornerShape(12.dp),
        modifier = Modifier.fillMaxWidth()
    )
}

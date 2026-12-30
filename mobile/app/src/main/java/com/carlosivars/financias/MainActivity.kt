package com.carlosivars.financias

import android.app.KeyguardManager
import android.content.pm.PackageManager
import android.net.Uri
import android.os.Build
import android.os.Bundle
import android.os.SystemClock
import android.view.WindowManager
import androidx.activity.ComponentActivity
import androidx.activity.compose.BackHandler
import androidx.activity.compose.setContent
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Lock
import androidx.compose.material3.Button
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.SnackbarDuration
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.SnackbarResult
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.lifecycle.lifecycleScope
import com.carlosivars.financias.data.TransactionRepository
import com.carlosivars.financias.model.Transaction
import com.carlosivars.financias.model.TransactionType
import com.carlosivars.financias.notification.AICategorizer
import com.carlosivars.financias.sync.CloudApi
import com.carlosivars.financias.sync.HourlySyncWorker
import com.carlosivars.financias.sync.SyncResult
import com.carlosivars.financias.ui.components.MergeConflictDialog
import com.carlosivars.financias.ui.components.RecategorizeDialog
import com.carlosivars.financias.ui.components.TransactionDetailDialog
import com.carlosivars.financias.ui.components.TransactionFormDialog
import com.carlosivars.financias.ui.navigation.FinancIAsTab
import com.carlosivars.financias.ui.navigation.SubScreen
import com.carlosivars.financias.ui.screens.AnalyticsScreen
import com.carlosivars.financias.ui.screens.BankingHubScreen
import com.carlosivars.financias.ui.screens.BudgetScreen
import com.carlosivars.financias.ui.screens.CategoriesScreen
import com.carlosivars.financias.ui.screens.DashboardScreen
import com.carlosivars.financias.ui.screens.HubScreen
import com.carlosivars.financias.ui.screens.InsightsScreen
import com.carlosivars.financias.ui.screens.Outcome
import com.carlosivars.financias.ui.screens.PrivacyScreen
import com.carlosivars.financias.ui.screens.SettingsActions
import com.carlosivars.financias.ui.screens.SettingsScreen
import com.carlosivars.financias.ui.screens.SettingsState
import com.carlosivars.financias.ui.screens.TransactionsScreen
import com.carlosivars.financias.ui.theme.FinancIAsTheme
import com.carlosivars.financias.utils.AppDates
import com.carlosivars.financias.utils.NotificationUtils
import com.carlosivars.financias.utils.TestNotificationHelper
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

class MainActivity : ComponentActivity() {

    private lateinit var repository: TransactionRepository
    private val snackbar = SnackbarHostState()

    private var isTrackerActive by mutableStateOf(false)
    private var isLocked by mutableStateOf(false)
    private var isSyncing by mutableStateOf(false)
    private var settings by mutableStateOf(SettingsState())
    private var stoppedAt = 0L

    private val unlock = registerForActivityResult(ActivityResultContracts.StartActivityForResult()) { result ->
        if (result.resultCode == RESULT_OK) isLocked = false
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        repository = TransactionRepository(applicationContext)
        HourlySyncWorker.schedule(applicationContext)
        refreshSettings()
        isLocked = settings.isAppLockOn && !(savedInstanceState?.getBoolean(KEY_UNLOCKED) ?: false)

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
        ) {
            requestPermissions(arrayOf(android.Manifest.permission.POST_NOTIFICATIONS), 101)
        }

        setContent {
            val isDark = when (settings.theme) {
                "LIGHT" -> false
                "DARK" -> true
                else -> isSystemInDarkTheme()
            }
            FinancIAsTheme(darkTheme = isDark) {
                if (isLocked) LockScreen(onUnlock = ::askToUnlock) else AppContent()
            }
        }
    }

    override fun onStart() {
        super.onStart()
        // Un cambio rápido a otra app no obliga a desbloquear de nuevo.
        if (settings.isAppLockOn && stoppedAt > 0 && SystemClock.elapsedRealtime() - stoppedAt > RELOCK_AFTER_MS) isLocked = true
        if (isLocked) askToUnlock()
    }

    override fun onStop() {
        stoppedAt = SystemClock.elapsedRealtime()
        super.onStop()
    }

    override fun onResume() {
        super.onResume()
        isTrackerActive = NotificationUtils.isNotificationListenerEnabled(this)
        refreshSettings()
    }

    override fun onSaveInstanceState(outState: Bundle) {
        outState.putBoolean(KEY_UNLOCKED, !isLocked && isChangingConfigurations)
        super.onSaveInstanceState(outState)
    }

    @Suppress("DEPRECATION") // Vale para huella, PIN y patrón en todas las versiones compatibles.
    private fun askToUnlock() {
        val intent = getSystemService(KeyguardManager::class.java)
            .createConfirmDeviceCredentialIntent("FinancIAs", "Desbloquea para ver tus finanzas")
        // Sin bloqueo en el teléfono no hay nada que pedir.
        if (intent == null) isLocked = false else unlock.launch(intent)
    }

    // ------------------------------------------------------------------ interfaz

    @Composable
    private fun AppContent() {
        val transactions by repository.allTransactions.collectAsState(initial = emptyList())
        val budgets by repository.allBudgets.collectAsState(initial = emptyList())
        val categories by repository.allCategories.collectAsState(initial = emptyList())
        val conflicts by repository.conflicts.collectAsState()
        val pendingCount by repository.pendingCount.collectAsState(initial = 0)

        var tab by rememberSaveable { mutableStateOf(FinancIAsTab.DASHBOARD) }
        var subScreen by rememberSaveable { mutableStateOf<SubScreen?>(null) }
        var newType by rememberSaveable { mutableStateOf<TransactionType?>(null) }
        var openId by rememberSaveable { mutableStateOf<String?>(null) }
        var editId by rememberSaveable { mutableStateOf<String?>(null) }
        var recategorizeId by rememberSaveable { mutableStateOf<String?>(null) }

        BackHandler(enabled = subScreen != null || tab != FinancIAsTab.DASHBOARD) {
            if (subScreen != null) subScreen = null else tab = FinancIAsTab.DASHBOARD
        }

        val syncStatus = syncStatus(pendingCount)
        val current = subScreen
        if (current != null) {
            Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
                when (current) {
                    SubScreen.SETTINGS -> SettingsScreen(settings.copy(syncStatus = syncStatus), settingsActions) { subScreen = null }
                    SubScreen.BANKING -> BankingHubScreen(
                        securePrefs = repository.securePrefs,
                        isTrackerActive = isTrackerActive,
                        onOpenSettings = ::openNotificationAccess,
                        onTriggerTest = if (BuildConfig.DEBUG) TestNotificationHelper::sendSample else null,
                        onBackClick = { subScreen = null }
                    )
                    SubScreen.CATEGORIES -> CategoriesScreen(categories = categories, onBackClick = { subScreen = null })
                    SubScreen.INSIGHTS -> InsightsScreen(transactions) { subScreen = null }
                    SubScreen.PRIVACY -> PrivacyScreen(
                        isNotificationListenerActive = isTrackerActive,
                        isConnected = settings.isConnected,
                        isAiOn = settings.isAiOn,
                        onOpenNotificationSettings = ::openNotificationAccess,
                        onOpenSettings = { subScreen = SubScreen.SETTINGS },
                        onClearAllData = {
                            lifecycleScope.launch {
                                repository.clearEverything()
                                refreshSettings()
                                snackbar.showSnackbar("Todo borrado de este móvil.")
                            }
                            subScreen = null
                        },
                        onBackClick = { subScreen = null }
                    )
                }
            }
        } else {
            Scaffold(
                containerColor = MaterialTheme.colorScheme.background,
                snackbarHost = { SnackbarHost(snackbar) },
                bottomBar = {
                    NavigationBar(containerColor = MaterialTheme.colorScheme.surface) {
                        FinancIAsTab.entries.forEach { item ->
                            NavigationBarItem(
                                selected = tab == item,
                                onClick = { tab = item },
                                icon = { Icon(item.icon, contentDescription = null) },
                                label = { Text(item.title, fontSize = 11.sp, maxLines = 1, softWrap = false) }
                            )
                        }
                    }
                }
            ) { padding ->
                Surface(Modifier.fillMaxSize().padding(padding), color = MaterialTheme.colorScheme.background) {
                    when (tab) {
                        FinancIAsTab.DASHBOARD -> DashboardScreen(
                            transactions, categories, isTrackerActive, syncStatus, isSyncing,
                            onSync = { syncNow { subScreen = SubScreen.SETTINGS } },
                            onActivateTracker = ::openNotificationAccess,
                            onNavigateToTransactions = { tab = FinancIAsTab.TRANSACTIONS },
                            onOpenTransaction = { openId = it.id },
                            onOpenAddTransaction = { newType = it }
                        )
                        FinancIAsTab.TRANSACTIONS -> TransactionsScreen(
                            transactions, categories, isSyncing,
                            onSync = { syncNow { subScreen = SubScreen.SETTINGS } },
                            onAddTransactionClick = { newType = TransactionType.EXPENSE },
                            onOpenTransaction = { openId = it.id }
                        )
                        FinancIAsTab.ANALYTICS -> AnalyticsScreen(transactions, categories)
                        FinancIAsTab.BUDGETS -> BudgetScreen(budgets, transactions, categories) { id, name, limit, color ->
                            lifecycleScope.launch { repository.setBudget(id, name, limit, color) }
                        }
                        FinancIAsTab.MORE -> HubScreen(onNavigateToSubScreen = { subScreen = it })
                    }
                }
            }
        }

        newType?.let { type ->
            TransactionFormDialog(categories, type, onDismiss = { newType = null }, onConfirm = { form ->
                newType = null
                lifecycleScope.launch {
                    repository.addManualTransaction(form.description, form.amount, form.type, form.category, form.date)
                }
            })
        }

        transactions.find { it.id == editId }?.let { tx ->
            TransactionFormDialog(categories, tx.type, onDismiss = { editId = null }, editing = tx, onConfirm = { form ->
                editId = null
                lifecycleScope.launch {
                    repository.editTransaction(tx.id, form.description, form.amount, form.type, form.category, form.date)
                }
            })
        }

        transactions.find { it.id == openId }?.let { tx ->
            TransactionDetailDialog(
                transaction = tx,
                categories = categories,
                onDismiss = { openId = null },
                onRecategorizeClick = { openId = null; recategorizeId = tx.id },
                onEditClick = { openId = null; editId = tx.id },
                onConfirmClick = { openId = null; lifecycleScope.launch { repository.confirmTransaction(tx.id) } },
                onDeleteClick = { openId = null; deleteWithUndo(tx) }
            )
        }

        transactions.find { it.id == recategorizeId }?.let { tx ->
            RecategorizeDialog(
                categories = categories.filter { tx.type.isTransfer || it.isIncome == tx.type.isPositive },
                currentCategory = tx.category,
                transactionDescription = tx.description,
                onCategorySelected = { recategorizeId = null; lifecycleScope.launch { repository.updateCategory(tx.id, it) } },
                onDismiss = { recategorizeId = null }
            )
        }

        conflicts.firstOrNull()?.let { conflict ->
            MergeConflictDialog(
                conflict = conflict,
                remaining = conflicts.size,
                onResolve = { keepLocal ->
                    lifecycleScope.launch {
                        repository.resolveConflict(conflict, keepLocal)
                        if (repository.conflicts.value.isEmpty()) syncNow {}
                    }
                },
                onDismiss = { repository.postponeConflict(conflict) }
            )
        }
    }

    private fun syncStatus(pending: Int): String {
        if (!settings.isConnected) return "Datos solo en este móvil"
        if (pending > 0) return if (pending == 1) "1 cambio sin subir" else "$pending cambios sin subir"
        val last = repository.securePrefs.lastSyncTimestamp
        if (last == 0L) return "Aún sin sincronizar"
        val time = DateTimeFormatter.ofPattern("HH:mm").format(Instant.ofEpochMilli(last).atZone(ZoneId.systemDefault()))
        return "Sincronizado: ${AppDates.display(AppDates.fromMillis(last)).lowercase()}, $time"
    }

    // ------------------------------------------------------------------ acciones

    private fun openNotificationAccess() = NotificationUtils.openNotificationListenerSettings(this)

    /** Siempre se cuenta qué ha pasado, también si ha fallado. */
    private fun syncNow(openSettings: () -> Unit) {
        if (isSyncing) return
        lifecycleScope.launch {
            isSyncing = true
            val result = repository.performSync()
            isSyncing = false
            refreshSettings()
            val answer = snackbar.showSnackbar(
                message = result.message,
                actionLabel = if (settings.isConnected) null else "Ajustes",
                duration = if (result.success) SnackbarDuration.Short else SnackbarDuration.Long
            )
            if (answer == SnackbarResult.ActionPerformed) openSettings()
        }
    }

    private fun deleteWithUndo(tx: Transaction) {
        lifecycleScope.launch {
            repository.deleteTransaction(tx.id)
            val answer = snackbar.showSnackbar("Eliminado: ${tx.description}", actionLabel = "Deshacer", duration = SnackbarDuration.Long)
            if (answer == SnackbarResult.ActionPerformed) repository.undoDelete(tx)
        }
    }

    private fun refreshSettings() {
        val prefs = repository.securePrefs
        settings = SettingsState(
            serverUrl = prefs.cloudServerUrl,
            username = prefs.cloudUsername,
            isConnected = prefs.isCloudConfigured,
            isAutoSyncOn = prefs.isCloudSyncEnabled,
            cloudflareId = prefs.cloudFlareClientId,
            cloudflareSecret = prefs.cloudFlareClientSecret,
            theme = prefs.appTheme,
            isAppLockOn = prefs.isAppLockEnabled,
            canLock = getSystemService(KeyguardManager::class.java).isDeviceSecure,
            isAiOn = prefs.isAiCategorizationEnabled,
            geminiKey = prefs.geminiApiKey,
            geminiModel = prefs.geminiModel,
            version = BuildConfig.VERSION_NAME
        )
        // Con el bloqueo activado, el contenido tampoco se ve en la lista de apps recientes.
        if (prefs.isAppLockEnabled) window.addFlags(WindowManager.LayoutParams.FLAG_SECURE)
        else window.clearFlags(WindowManager.LayoutParams.FLAG_SECURE)
    }

    private val settingsActions = object : SettingsActions {
        private val prefs get() = repository.securePrefs

        private fun SyncResult.toOutcome(): Outcome = (success to message).also { refreshSettings() }

        override suspend fun login(serverUrl: String, username: String, password: String) =
            repository.login(serverUrl, username, password).toOutcome()

        override suspend fun connectWithToken(serverUrl: String, token: String): Outcome {
            prefs.cloudServerUrl = CloudApi.normalizeBaseUrl(serverUrl)
            prefs.cloudAuthToken = token.trim()
            prefs.cloudRefreshToken = ""
            val test = repository.testCloudConnection()
            if (!test.first) {
                prefs.cloudAuthToken = ""
                refreshSettings()
                return test
            }
            prefs.cloudUsername = ""
            prefs.isCloudSyncEnabled = true
            return sync()
        }

        override suspend fun sync() = repository.performSync().toOutcome()
        override suspend fun testConnection() = repository.testCloudConnection().also { refreshSettings() }
        override suspend fun pendingCount() = repository.getPendingSyncCount()
        override suspend fun replaceWithServerData() = repository.replaceWithServerData().toOutcome()
        override fun logout() = change { repository.logout() }
        override fun setAutoSync(on: Boolean) = change { prefs.isCloudSyncEnabled = on }
        override fun setCloudflare(id: String, secret: String) = change {
            prefs.cloudFlareClientId = id
            prefs.cloudFlareClientSecret = secret
        }

        override fun setTheme(theme: String) = change { prefs.appTheme = theme }
        override fun setAppLock(on: Boolean) = change { prefs.isAppLockEnabled = on }
        override fun setAi(on: Boolean, key: String, model: String) = change {
            prefs.isAiCategorizationEnabled = on
            prefs.geminiApiKey = key
            prefs.geminiModel = model
        }

        override suspend fun testAi() = AICategorizer.testCategorization("Leroy Merlin", prefs.geminiApiKey, prefs.geminiModel)
        override suspend fun clearLocalData() = repository.clearLocalData()

        override suspend fun exportTo(uri: Uri): Outcome = withContext(Dispatchers.IO) {
            try {
                val content = repository.exportBackupJson()
                checkNotNull(contentResolver.openOutputStream(uri, "wt")).use { it.write(content.toByteArray()) }
                true to "Copia guardada."
            } catch (_: Exception) {
                false to "No se ha podido guardar la copia."
            }
        }

        override suspend fun restoreFrom(uri: Uri): Outcome = withContext(Dispatchers.IO) {
            val content = try {
                checkNotNull(contentResolver.openInputStream(uri)).use { it.readBytes().decodeToString() }
            } catch (_: Exception) {
                return@withContext false to "No se ha podido abrir el archivo."
            }
            repository.restoreBackupJson(content).fold(
                onSuccess = { true to if (it == 0) "No faltaba ningún movimiento de la copia." else "Recuperados $it movimientos." },
                onFailure = { false to "El archivo no es una copia de FinancIAs." }
            )
        }

        private fun change(block: () -> Unit) {
            block()
            refreshSettings()
        }
    }

    private companion object {
        const val KEY_UNLOCKED = "unlocked"
        const val RELOCK_AFTER_MS = 60_000L
    }
}

@Composable
private fun LockScreen(onUnlock: () -> Unit) {
    Surface(Modifier.fillMaxSize(), color = MaterialTheme.colorScheme.background) {
        Column(
            Modifier.fillMaxSize().padding(32.dp),
            verticalArrangement = Arrangement.spacedBy(16.dp, Alignment.CenterVertically),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Icon(Icons.Default.Lock, contentDescription = null, Modifier.size(48.dp), tint = MaterialTheme.colorScheme.primary)
            Text("FinancIAs está bloqueada")
            Button(onClick = onUnlock) { Text("Desbloquear") }
        }
    }
}

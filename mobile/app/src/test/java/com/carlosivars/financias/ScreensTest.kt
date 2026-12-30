package com.carlosivars.financias

import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.hasSetTextAction
import androidx.compose.ui.test.hasText
import androidx.compose.ui.test.isDialog
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.compose.ui.test.onNodeWithContentDescription
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.onRoot
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.performScrollTo
import androidx.compose.ui.test.performTextInput
import com.carlosivars.financias.data.BudgetEntity
import com.carlosivars.financias.data.TransactionEntity
import com.carlosivars.financias.model.Category
import com.carlosivars.financias.model.Transaction
import com.carlosivars.financias.model.TransactionSource
import com.carlosivars.financias.model.TransactionType
import com.carlosivars.financias.sync.MobileSyncConflict
import com.carlosivars.financias.ui.components.MergeConflictDialog
import com.carlosivars.financias.ui.components.TransactionDetailDialog
import com.carlosivars.financias.ui.components.TransactionForm
import com.carlosivars.financias.ui.components.TransactionFormDialog
import com.carlosivars.financias.ui.screens.AnalyticsScreen
import com.carlosivars.financias.ui.screens.BudgetScreen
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
import com.github.takahirom.roborazzi.captureRoboImage
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config
import java.time.LocalDate

/**
 * Usa las pantallas de verdad y guarda una imagen de cada una en build/screens.
 *
 * Las del formulario usan una pantalla pequeña: con la grande, Robolectric no termina de medir ningún
 * campo de texto dentro de un diálogo (también con uno vacío, sin código de la app).
 */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34], qualifiers = "es-rES-w390dp-h844dp-440dpi")
class ScreensTest {

    @get:Rule
    val compose = createComposeRule()

    private val today = LocalDate.now()
    private var next = 0

    private fun tx(name: String, amount: Double, category: String, daysAgo: Long = 0, type: TransactionType = TransactionType.EXPENSE, review: Boolean = false) =
        Transaction(
            id = "t${next++}", description = name, amount = amount, currency = "EUR", type = type, category = category,
            date = today.minusDays(daysAgo).toString(), timestamp = 0, source = TransactionSource.MANUAL,
            metadata = if (review) mapOf(Transaction.NEEDS_REVIEW to "true") else emptyMap()
        )

    private val transactions = listOf(
        tx("Mercadona", 54.2, "Supermercado"), tx("Movimiento del banco sin identificar", 1234.56, "Otros gastos", review = true),
        tx("Nómina", 1850.0, "Nómina", type = TransactionType.INCOME), tx("A la cuenta de ahorro", 300.0, "Otros gastos", type = TransactionType.TRANSFER_OUT),
        tx("Repsol", 45.0, "Gasolina"), tx("Netflix", 12.99, "Suscripciones"), tx("Netflix", 12.99, "Suscripciones", 31), tx("Netflix", 12.99, "Suscripciones", 62),
        tx("Alquiler", 700.0, "Hogar", 31), tx("Nómina", 1850.0, "Nómina", 31, TransactionType.INCOME)
    )
    private val budgets = listOf(BudgetEntity("leisure", "Ocio", 150.0, "#22c55e"), BudgetEntity("food", "Alimentación", 60.0, "#ef4444"))

    private fun show(dark: Boolean = false, content: @Composable () -> Unit) =
        compose.setContent {
            FinancIAsTheme(darkTheme = dark) { Surface(color = MaterialTheme.colorScheme.background, content = content) }
        }

    private fun shot(name: String) = compose.onRoot().captureRoboImage("build/screens/$name.png")
    private fun shotDialog(name: String) = compose.onNode(isDialog()).captureRoboImage("build/screens/$name.png")

    @Test
    fun `inicio cuenta solo el mes y abre el alta como ingreso`() {
        var opened: TransactionType? = null
        show {
            DashboardScreen(transactions, Category.ALL, false, "2 cambios sin subir", false, {}, {}, {}, {}, { opened = it })
        }
        shot("inicio")
        compose.onNodeWithText("503,25 €").assertIsDisplayed() // 1850 − (54,20 + 1234,56 + 45 + 12,99)
        compose.onNodeWithText("Añadir ingreso").performClick()
        assertEquals(TransactionType.INCOME, opened)
        compose.onNodeWithContentDescription("Mes anterior").performClick()
        compose.onNodeWithText("Ingresos").assertIsDisplayed()
    }

    @Test
    fun `movimientos se busca sin acentos`() {
        show { TransactionsScreen(transactions, Category.ALL, false, {}, {}, {}) }
        shot("movimientos")
        compose.onNode(hasSetTextAction()).performTextInput("nomina")
        compose.onNodeWithText("2 de ${transactions.size}").assertIsDisplayed()
    }

    @Test
    @Config(qualifiers = SMALL)
    fun `alta con importe español, categoria y fecha`() {
        var saved: TransactionForm? = null
        show { TransactionFormDialog(Category.ALL, TransactionType.INCOME, {}, { saved = it }) }
        compose.onNodeWithText("Guardar").performClick()
        compose.onNodeWithText("Escribe un importe, por ejemplo 12,50").assertIsDisplayed()
        compose.onNode(hasSetTextAction() and hasText("Importe")).performTextInput("1.234,50")
        compose.onNode(hasSetTextAction() and hasText("Concepto")).performScrollTo().performTextInput("Paga extra")
        shotDialog("alta")
        compose.onNodeWithText("Guardar").performClick()
        assertEquals(1234.5, saved!!.amount, 0.001)
        assertEquals("Otros ingresos", saved!!.category.name)
        assertEquals(AppDates.today(), saved!!.date)
        assertEquals(TransactionType.INCOME, saved!!.type)
    }

    @Test
    @Config(qualifiers = SMALL)
    fun `editar parte de los datos actuales`() {
        val original = tx("Zara", 1020.5, "Ropa", 40)
        var saved: TransactionForm? = null
        show { TransactionFormDialog(Category.ALL, TransactionType.EXPENSE, {}, { saved = it }, editing = original) }
        compose.onNodeWithText("Guardar").performClick()
        assertEquals(TransactionForm("Zara", 1020.5, TransactionType.EXPENSE, Category.findByName("Ropa"), original.date), saved)
    }

    @Test
    fun `detalle por revisar`() {
        var confirmed = false
        show { TransactionDetailDialog(transactions[1], Category.ALL, {}, {}, {}, onConfirmClick = { confirmed = true }) }
        shotDialog("detalle")
        compose.onNodeWithText("Está bien así").performClick()
        assertEquals(true, confirmed)
    }

    @Test
    fun conflicto() {
        val local = TransactionEntity.fromDomain(transactions[0].copy(category = "Ocio"), "h")
        var keepLocal: Boolean? = null
        show { MergeConflictDialog(MobileSyncConflict(local, local.copy(description = "Mercadona Online", category = "Hogar")), 2, { keepLocal = it }, {}) }
        shotDialog("conflicto")
        compose.onNodeWithText("Quedarme con la de la web").performScrollTo().performClick()
        assertEquals(false, keepLocal)
    }

    @Test
    fun `presupuestos del mes`() {
        show { BudgetScreen(budgets, transactions, Category.ALL) { _, _, _, _ -> } }
        shot("presupuestos")
        compose.onNodeWithText("210,00 €").assertIsDisplayed()
    }

    @Test
    fun `analisis, consejos y resto de pantallas en oscuro`() {
        show(dark = true) { AnalyticsScreen(transactions, Category.ALL) }
        shot("analisis")
    }

    @Test
    fun consejos() {
        show { InsightsScreen(transactions) {} }
        shot("consejos")
    }

    @Test
    fun mas() {
        show { HubScreen(onNavigateToSubScreen = {}) }
        shot("mas")
    }

    @Test
    fun privacidad() {
        show { PrivacyScreen(false, onOpenNotificationSettings = {}, isConnected = true, isAiOn = false, onOpenSettings = {}, onClearAllData = {}, onBackClick = {}) }
        shot("privacidad")
    }

    @Test
    fun `ajustes sin conectar`() {
        var sent = ""
        show { SettingsScreen(SettingsState(version = "1.1.0"), actions { sent = it }) {} }
        compose.onNode(hasSetTextAction() and hasText("Dirección de la web")).performTextInput("finanzas.es")
        compose.onNode(hasSetTextAction() and hasText("Usuario")).performTextInput("carlos")
        compose.onNode(hasSetTextAction() and hasText("Contraseña")).performTextInput("secreta")
        shot("ajustes_entrar")
        compose.onNodeWithText("Conectar").performScrollTo().performClick()
        assertEquals("finanzas.es|carlos|secreta", sent)
    }

    @Test
    fun `ajustes conectado avisa de lo que se perderia`() {
        val state = SettingsState("https://finanzas.es", "carlos", true, "3 cambios sin subir", true, isAiOn = true, version = "1.1.0")
        show(dark = true) { SettingsScreen(state, actions {}) {} }
        shot("ajustes")
        compose.onNodeWithText("Volver a descargar todo").performScrollTo().performClick()
        compose.onNodeWithText("3 cambios sin subir que se perderán", substring = true).assertIsDisplayed()
    }

    private fun actions(onLogin: (String) -> Unit) = object : SettingsActions {
        override suspend fun login(serverUrl: String, username: String, password: String): Outcome {
            onLogin("$serverUrl|$username|$password")
            return true to "Todo al día."
        }

        override suspend fun connectWithToken(serverUrl: String, token: String) = true to ""
        override suspend fun sync() = true to ""
        override suspend fun testConnection() = true to ""
        override suspend fun pendingCount() = 3
        override suspend fun replaceWithServerData() = true to ""
        override fun logout() = Unit
        override fun setAutoSync(on: Boolean) = Unit
        override fun setCloudflare(id: String, secret: String) = Unit
        override fun setTheme(theme: String) = Unit
        override fun setAppLock(on: Boolean) = Unit
        override fun setAi(on: Boolean, key: String, model: String) = Unit
        override suspend fun testAi() = true to ""
        override suspend fun exportTo(uri: android.net.Uri) = true to ""
        override suspend fun restoreFrom(uri: android.net.Uri) = true to ""
        override suspend fun clearLocalData() = Unit
    }

    private companion object {
        const val SMALL = "es-rES-w320dp-h470dp-mdpi"
    }
}

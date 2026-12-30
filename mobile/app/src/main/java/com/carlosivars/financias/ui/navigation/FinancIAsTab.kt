package com.carlosivars.financias.ui.navigation

import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.*
import androidx.compose.ui.graphics.vector.ImageVector

/**
 * Las 4 opciones prioritarias de uso frecuente + opción "Más" en el footer de navegación inferior.
 */
enum class FinancIAsTab(
    val title: String,
    val icon: ImageVector
) {
    DASHBOARD("Inicio", Icons.Default.Home),
    TRANSACTIONS("Movimientos", Icons.Default.ReceiptLong),
    ANALYTICS("Análisis", Icons.Default.PieChart),
    BUDGETS("Presupuesto", Icons.Default.AccountBalanceWallet),
    MORE("Más", Icons.Default.Widgets)
}

/**
 * Pantallas accesibles desde «Más».
 */
enum class SubScreen(
    val title: String,
    val subtitle: String,
    val icon: ImageVector
) {
    BANKING("Avisos del banco", "Qué apps se leen para apuntar tus pagos", Icons.Default.AccountBalance),
    CATEGORIES("Categorías", "Categorías y subcategorías disponibles", Icons.Default.Category),
    INSIGHTS("Consejos", "Comparación con otros meses, cobros repetidos y pagos fijos", Icons.Default.AutoAwesome),
    PRIVACY("Privacidad", "Dónde están tus datos y cómo borrarlos", Icons.Default.Shield),
    SETTINGS("Ajustes", "Conexión con la web, bloqueo, apariencia y copias", Icons.Default.Settings)
}

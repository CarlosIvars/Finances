package com.carlosivars.financias.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Info
import androidx.compose.material.icons.filled.Remove
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.carlosivars.financias.model.Category
import com.carlosivars.financias.model.Transaction
import com.carlosivars.financias.model.TransactionType
import com.carlosivars.financias.model.inMonth
import com.carlosivars.financias.model.summary
import com.carlosivars.financias.ui.components.MonthSaver
import com.carlosivars.financias.ui.components.MonthSelector
import com.carlosivars.financias.ui.components.ScreenHeader
import com.carlosivars.financias.ui.components.TransactionRow
import com.carlosivars.financias.ui.theme.ExpenseRed
import com.carlosivars.financias.ui.theme.IncomeGreen
import com.carlosivars.financias.ui.theme.ReviewAmber
import com.carlosivars.financias.utils.Money
import java.time.YearMonth
import kotlin.math.roundToInt

@Composable
fun DashboardScreen(
    transactions: List<Transaction>,
    categories: List<Category>,
    isTrackerActive: Boolean,
    syncStatus: String,
    isSyncing: Boolean,
    onSync: () -> Unit,
    onActivateTracker: () -> Unit,
    onNavigateToTransactions: () -> Unit,
    onOpenTransaction: (Transaction) -> Unit,
    onOpenAddTransaction: (TransactionType) -> Unit
) {
    var month by rememberSaveable(stateSaver = MonthSaver) { mutableStateOf(YearMonth.now()) }
    val visible = remember(transactions, month) { transactions.inMonth(month) }
    val summary = remember(visible) { visible.summary() }
    val toReview = remember(transactions) { transactions.count { it.needsReview } }

    LazyColumn(
        modifier = Modifier.fillMaxSize().padding(horizontal = 20.dp),
        contentPadding = PaddingValues(top = 20.dp, bottom = 32.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp)
    ) {
        item { ScreenHeader("Inicio", syncStatus, isSyncing, onSync) }
        item { MonthSelector(month, { month = it }) }

        item {
            Card(
                modifier = Modifier.fillMaxWidth(),
                colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.35f)),
                shape = RoundedCornerShape(16.dp)
            ) {
                Column(Modifier.padding(20.dp)) {
                    Text("Balance", color = MaterialTheme.colorScheme.onSurfaceVariant, fontSize = 14.sp)
                    Text(
                        Money.format(summary.balance), fontSize = 32.sp, fontWeight = FontWeight.ExtraBold,
                        color = MaterialTheme.colorScheme.onSurface, maxLines = 1
                    )
                    Spacer(Modifier.height(14.dp))
                    Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        Figure("Ingresos", Money.format(summary.income), IncomeGreen, Modifier.weight(1f))
                        Figure("Gastos", Money.format(summary.expense), ExpenseRed, Modifier.weight(1f))
                    }
                    summary.savingsRate?.let { rate ->
                        Spacer(Modifier.height(10.dp))
                        Text(
                            text = if (rate >= 0) "Has ahorrado el ${rate.roundToInt()} % de lo que has ingresado."
                            else "Has gastado ${Money.format(-summary.balance)} más de lo que has ingresado.",
                            fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            }
        }

        item {
            Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                AddButton("Añadir gasto", Icons.Default.Remove, ExpenseRed, Modifier.weight(1f)) { onOpenAddTransaction(TransactionType.EXPENSE) }
                AddButton("Añadir ingreso", Icons.Default.Add, IncomeGreen, Modifier.weight(1f)) { onOpenAddTransaction(TransactionType.INCOME) }
            }
        }

        if (!isTrackerActive) {
            item {
                Notice(
                    "Los pagos del banco no se están apuntando solos: falta el permiso para leer notificaciones.",
                    "Activar", onActivateTracker
                )
            }
        }
        if (toReview > 0) {
            item {
                Notice(
                    if (toReview == 1) "Hay 1 movimiento por revisar." else "Hay $toReview movimientos por revisar.",
                    "Ver", onNavigateToTransactions
                )
            }
        }

        item {
            Row(Modifier.fillMaxWidth(), Arrangement.SpaceBetween, Alignment.CenterVertically) {
                Text("Últimos movimientos", fontSize = 18.sp, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.onBackground)
                if (transactions.isNotEmpty()) TextButton(onClick = onNavigateToTransactions) { Text("Ver todos", fontSize = 13.sp) }
            }
        }
        if (visible.isEmpty()) {
            item {
                Text(
                    text = if (transactions.isEmpty()) {
                        "Aún no hay movimientos. Añade uno, activa la lectura de avisos del banco o conéctate con la web en Más › Ajustes."
                    } else "No hay movimientos en este mes.",
                    modifier = Modifier.fillMaxWidth().padding(24.dp),
                    textAlign = TextAlign.Center, fontSize = 14.sp, color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
        }
        items(visible.take(5), key = { it.id }) { tx -> TransactionRow(tx, categories) { onOpenTransaction(tx) } }
    }
}

@Composable
private fun Figure(label: String, value: String, color: Color, modifier: Modifier) {
    Column(modifier) {
        Text(label, fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
        Text(value, fontSize = 17.sp, fontWeight = FontWeight.Bold, color = color, maxLines = 1)
    }
}

@Composable
private fun AddButton(
    label: String, icon: ImageVector, color: Color, modifier: Modifier, onClick: () -> Unit
) {
    OutlinedButton(
        onClick = onClick, modifier = modifier, shape = RoundedCornerShape(12.dp),
        border = BorderStroke(1.dp, color.copy(alpha = 0.35f)), contentPadding = PaddingValues(vertical = 12.dp, horizontal = 8.dp)
    ) {
        Icon(icon, contentDescription = null, tint = color, modifier = Modifier.size(18.dp))
        Spacer(Modifier.width(6.dp))
        Text(label, fontSize = 13.sp, fontWeight = FontWeight.SemiBold, color = color, maxLines = 1)
    }
}

@Composable
private fun Notice(text: String, action: String, onClick: () -> Unit) {
    Card(
        modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(12.dp),
        colors = CardDefaults.cardColors(containerColor = ReviewAmber.copy(alpha = 0.12f))
    ) {
        Row(Modifier.padding(start = 14.dp, end = 6.dp, top = 6.dp, bottom = 6.dp), verticalAlignment = Alignment.CenterVertically) {
            Icon(Icons.Default.Info, contentDescription = null, tint = ReviewAmber, modifier = Modifier.size(18.dp))
            Spacer(Modifier.width(10.dp))
            Text(text, fontSize = 13.sp, color = MaterialTheme.colorScheme.onBackground, modifier = Modifier.weight(1f))
            TextButton(onClick = onClick) { Text(action, fontSize = 13.sp) }
        }
    }
}

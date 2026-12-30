package com.carlosivars.financias.ui.screens

import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FloatingActionButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.carlosivars.financias.model.Category
import com.carlosivars.financias.model.Transaction
import com.carlosivars.financias.model.TransactionType
import com.carlosivars.financias.model.inMonth
import com.carlosivars.financias.notification.CategoryClassifier
import com.carlosivars.financias.ui.components.MonthSaver
import com.carlosivars.financias.ui.components.MonthSelector
import com.carlosivars.financias.ui.components.RecategorizeDialog
import com.carlosivars.financias.ui.components.ScreenHeader
import com.carlosivars.financias.ui.components.TransactionRow
import com.carlosivars.financias.utils.Money
import java.time.YearMonth

private enum class TypeFilter(val label: String) { ALL("Todos"), REVIEW("Por revisar"), EXPENSE("Gastos"), INCOME("Ingresos"), TRANSFER("Traspasos") }

@Composable
fun TransactionsScreen(
    transactions: List<Transaction>,
    categories: List<Category>,
    isSyncing: Boolean,
    onSync: () -> Unit,
    onAddTransactionClick: () -> Unit,
    onOpenTransaction: (Transaction) -> Unit
) {
    var query by rememberSaveable { mutableStateOf("") }
    var filter by rememberSaveable { mutableStateOf(TypeFilter.ALL) }
    var categoryId by rememberSaveable { mutableStateOf<String?>(null) }
    var month by rememberSaveable(stateSaver = MonthSaver) { mutableStateOf<YearMonth?>(null) }
    var showCategories by rememberSaveable { mutableStateOf(false) }
    val category = categories.find { it.id == categoryId }

    val visible = remember(transactions, categories, query, filter, categoryId, month) {
        val words = CategoryClassifier.normalize(query).trim()
        val amount = Money.parse(query)
        transactions.inMonth(month).filter { tx ->
            val own = Category.of(tx, categories)
            val matchesQuery = words.isEmpty() ||
                CategoryClassifier.normalize("${tx.description} ${own.fullName}").contains(words) ||
                (amount != null && (tx.amount == amount || Money.toInput(tx.amount).startsWith(query.trim())))
            val matchesType = when (filter) {
                TypeFilter.ALL -> true
                TypeFilter.REVIEW -> tx.needsReview
                TypeFilter.EXPENSE -> tx.type == TransactionType.EXPENSE
                TypeFilter.INCOME -> tx.type == TransactionType.INCOME
                TypeFilter.TRANSFER -> tx.type.isTransfer
            }
            // Al filtrar por una categoría entran también sus subcategorías.
            val matchesCategory = categoryId == null || own.id == categoryId || own.parentId == categoryId
            matchesQuery && matchesType && matchesCategory
        }
    }
    val isFiltered = query.isNotBlank() || filter != TypeFilter.ALL || categoryId != null || month != null

    Scaffold(
        containerColor = MaterialTheme.colorScheme.background,
        contentWindowInsets = WindowInsets(0, 0, 0, 0),
        floatingActionButton = {
            FloatingActionButton(
                onClick = onAddTransactionClick, containerColor = MaterialTheme.colorScheme.primary,
                contentColor = Color.White, shape = RoundedCornerShape(16.dp)
            ) { Icon(Icons.Default.Add, contentDescription = "Añadir movimiento") }
        }
    ) { padding ->
        LazyColumn(
            modifier = Modifier.fillMaxSize().padding(padding).padding(horizontal = 20.dp),
            contentPadding = PaddingValues(top = 20.dp, bottom = 96.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp)
        ) {
            item {
                ScreenHeader(
                    "Movimientos",
                    if (isFiltered) "${visible.size} de ${transactions.size}" else "${transactions.size} en total",
                    isSyncing, onSync
                )
            }
            item {
                OutlinedTextField(
                    value = query,
                    onValueChange = { query = it },
                    modifier = Modifier.fillMaxWidth(),
                    placeholder = { Text("Concepto, categoría o importe", fontSize = 14.sp) },
                    leadingIcon = { Icon(Icons.Default.Search, contentDescription = null) },
                    trailingIcon = {
                        if (query.isNotEmpty()) {
                            IconButton(onClick = { query = "" }) { Icon(Icons.Default.Close, contentDescription = "Borrar búsqueda") }
                        }
                    },
                    shape = RoundedCornerShape(12.dp),
                    singleLine = true
                )
            }
            item { MonthSelector(month, { month = it }) }
            item {
                Row(Modifier.fillMaxWidth().horizontalScroll(rememberScrollState()), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    // Un solo botón para las categorías: con todas en fila había que desplazarse sin fin.
                    FilterChip(
                        selected = category != null,
                        onClick = { if (category != null) categoryId = null else showCategories = true },
                        label = { Text(category?.name ?: "Categoría") },
                        trailingIcon = {
                            Icon(
                                if (category != null) Icons.Default.Close else Icons.Default.ExpandMore,
                                contentDescription = if (category != null) "Quitar filtro" else null
                            )
                        }
                    )
                    TypeFilter.entries.forEach { option ->
                        FilterChip(selected = filter == option, onClick = { filter = option }, label = { Text(option.label) })
                    }
                }
            }

            if (visible.isEmpty()) {
                item {
                    Text(
                        text = if (isFiltered) "Ningún movimiento coincide." else "Aún no hay movimientos. Pulsa + para añadir el primero.",
                        modifier = Modifier.fillMaxWidth().padding(top = 32.dp),
                        textAlign = TextAlign.Center, color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
                if (isFiltered) {
                    item {
                        TextButton(
                            onClick = { query = ""; filter = TypeFilter.ALL; categoryId = null; month = null },
                            modifier = Modifier.fillMaxWidth()
                        ) { Text("Quitar los filtros") }
                    }
                }
            }
            items(visible, key = { it.id }) { tx -> TransactionRow(tx, categories) { onOpenTransaction(tx) } }
        }
    }

    if (showCategories) {
        RecategorizeDialog(
            categories = categories,
            currentCategory = "",
            transactionDescription = "Ver solo los movimientos de…",
            onCategorySelected = { categoryId = it.id; showCategories = false },
            onDismiss = { showCategories = false }
        )
    }
}

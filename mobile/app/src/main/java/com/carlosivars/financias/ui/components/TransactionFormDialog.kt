package com.carlosivars.financias.ui.components

import androidx.compose.foundation.clickable
import androidx.compose.foundation.interaction.MutableInteractionSource
import androidx.compose.foundation.interaction.PressInteraction
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CalendarMonth
import androidx.compose.material.icons.filled.ExpandMore
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.DatePicker
import androidx.compose.material3.DatePickerDialog
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilterChipDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.rememberDatePickerState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.input.KeyboardCapitalization
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.carlosivars.financias.model.Category
import com.carlosivars.financias.model.Transaction
import com.carlosivars.financias.model.TransactionType
import com.carlosivars.financias.ui.theme.ExpenseRed
import com.carlosivars.financias.ui.theme.IncomeGreen
import com.carlosivars.financias.utils.AppDates
import com.carlosivars.financias.utils.Money

data class TransactionForm(
    val description: String,
    val amount: Double,
    val type: TransactionType,
    val category: Category,
    val date: String
)

/** Alta y edición de un movimiento. Con [editing] se rellenan sus datos. */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun TransactionFormDialog(
    categories: List<Category>,
    initialType: TransactionType,
    onDismiss: () -> Unit,
    onConfirm: (TransactionForm) -> Unit,
    editing: Transaction? = null
) {
    val available = categories.ifEmpty { Category.ALL }
    var type by rememberSaveable { mutableStateOf(editing?.type ?: initialType) }
    var description by rememberSaveable { mutableStateOf(editing?.description ?: "") }
    var amountText by rememberSaveable { mutableStateOf(editing?.let { Money.toInput(it.amount) } ?: "") }
    var date by rememberSaveable { mutableStateOf(editing?.let { AppDates.normalize(it.date) } ?: AppDates.today()) }
    var categoryId by rememberSaveable {
        mutableStateOf(editing?.let { Category.of(it, available).id } ?: defaultCategory(available, initialType).id)
    }
    var amountError by rememberSaveable { mutableStateOf<String?>(null) }
    var descriptionError by rememberSaveable { mutableStateOf<String?>(null) }
    var showCategories by rememberSaveable { mutableStateOf(false) }
    var showCalendar by rememberSaveable { mutableStateOf(false) }

    val category = available.find { it.id == categoryId } ?: defaultCategory(available, type)

    fun changeType(newType: TransactionType) {
        type = newType
        if (category.isIncome != newType.isPositive) categoryId = defaultCategory(available, newType).id
    }

    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = MaterialTheme.colorScheme.surface,
        title = {
            Text(if (editing == null) "Nuevo movimiento" else "Editar movimiento", fontWeight = FontWeight.Bold, fontSize = 20.sp)
        },
        text = {
            Column(Modifier.fillMaxWidth().verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    TypeChip("Gasto", type == TransactionType.EXPENSE, ExpenseRed) { changeType(TransactionType.EXPENSE) }
                    TypeChip("Ingreso", type == TransactionType.INCOME, IncomeGreen) { changeType(TransactionType.INCOME) }
                    TypeChip("Traspaso", type.isTransfer, MaterialTheme.colorScheme.primary) {
                        // Se mantiene el sentido: lo que entraba sigue entrando.
                        if (!type.isTransfer) changeType(if (type.isPositive) TransactionType.TRANSFER_IN else TransactionType.TRANSFER_OUT)
                    }
                }
                if (type.isTransfer) {
                    Text(
                        "Dinero que mueves entre tus propias cuentas. No cuenta como ingreso ni como gasto.",
                        fontSize = 12.sp, color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }

                OutlinedTextField(
                    value = amountText,
                    onValueChange = { amountText = it; amountError = null },
                    isError = amountError != null,
                    supportingText = amountError?.let { { Text(it) } },
                    label = { Text("Importe") },
                    placeholder = { Text("0,00") },
                    suffix = { Text("€") },
                    keyboardOptions = KeyboardOptions(keyboardType = KeyboardType.Decimal, imeAction = ImeAction.Next),
                    singleLine = true,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth()
                )
                OutlinedTextField(
                    value = description,
                    onValueChange = { description = it; descriptionError = null },
                    isError = descriptionError != null,
                    supportingText = descriptionError?.let { { Text(it) } },
                    label = { Text("Concepto") },
                    placeholder = { Text("Mercadona, alquiler…") },
                    keyboardOptions = KeyboardOptions(capitalization = KeyboardCapitalization.Sentences, imeAction = ImeAction.Done),
                    singleLine = true,
                    shape = RoundedCornerShape(12.dp),
                    modifier = Modifier.fillMaxWidth()
                )
                PickerField("Categoría", category.fullName, Icons.Default.ExpandMore) { showCategories = true }
                PickerField("Fecha", AppDates.display(date), Icons.Default.CalendarMonth) { showCalendar = true }
            }
        },
        confirmButton = {
            Button(
                onClick = {
                    val amount = Money.parse(amountText)
                    amountError = if (amount == null || amount <= 0) "Escribe un importe, por ejemplo 12,50" else null
                    descriptionError = if (description.isBlank()) "Escribe un concepto" else null
                    if (amount != null && amountError == null && descriptionError == null) {
                        onConfirm(TransactionForm(description.trim(), amount, type, category, date))
                    }
                },
                shape = RoundedCornerShape(12.dp)
            ) { Text("Guardar", color = Color.White, fontWeight = FontWeight.SemiBold) }
        },
        dismissButton = { TextButton(onClick = onDismiss) { Text("Cancelar") } }
    )

    if (showCategories) {
        RecategorizeDialog(
            categories = available.filter { type.isTransfer || it.isIncome == type.isPositive },
            currentCategory = category.name,
            transactionDescription = description,
            onCategorySelected = { categoryId = it.id; showCategories = false },
            onDismiss = { showCategories = false }
        )
    }

    if (showCalendar) {
        val state = rememberDatePickerState(initialSelectedDateMillis = AppDates.toPickerMillis(date))
        DatePickerDialog(
            onDismissRequest = { showCalendar = false },
            confirmButton = {
                TextButton(onClick = {
                    state.selectedDateMillis?.let { date = AppDates.fromPickerMillis(it) }
                    showCalendar = false
                }) { Text("Aceptar") }
            },
            dismissButton = { TextButton(onClick = { showCalendar = false }) { Text("Cancelar") } }
        ) { DatePicker(state = state, title = null) }
    }
}

private fun defaultCategory(categories: List<Category>, type: TransactionType): Category {
    val candidates = categories.filter { it.isIncome == type.isPositive }
    val other = if (type.isPositive) "Otros ingresos" else "Otros gastos"
    return candidates.find { it.name.equals(other, ignoreCase = true) } ?: candidates.firstOrNull() ?: categories.first()
}

@Composable
private fun TypeChip(label: String, selected: Boolean, color: Color, onClick: () -> Unit) {
    FilterChip(
        selected = selected,
        onClick = onClick,
        label = { Text(label, fontSize = 13.sp, maxLines = 1) },
        colors = FilterChipDefaults.filterChipColors(selectedContainerColor = color.copy(alpha = 0.2f), selectedLabelColor = color)
    )
}

/** Campo que no se escribe: al tocarlo abre una lista o un calendario. */
@Composable
private fun PickerField(label: String, value: String, icon: ImageVector, onClick: () -> Unit) {
    val interactions = remember { MutableInteractionSource() }
    LaunchedEffect(interactions) {
        interactions.interactions.collect { if (it is PressInteraction.Release) onClick() }
    }
    OutlinedTextField(
        value = value,
        onValueChange = {},
        readOnly = true,
        singleLine = true,
        label = { Text(label) },
        trailingIcon = { Icon(icon, contentDescription = null) },
        interactionSource = interactions,
        shape = RoundedCornerShape(12.dp),
        modifier = Modifier.fillMaxWidth().clickable(onClickLabel = "Cambiar $label", onClick = onClick)
    )
}

package com.carlosivars.financias.ui.components

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.ChevronLeft
import androidx.compose.material.icons.filled.ChevronRight
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.saveable.Saver
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.sp
import com.carlosivars.financias.utils.AppDates
import java.time.YearMonth

/** Conserva el mes elegido al girar el teléfono. Cadena vacía = todos los meses. */
val MonthSaver = Saver<YearMonth?, String>(
    save = { it?.toString() ?: "" },
    restore = { if (it.isEmpty()) null else YearMonth.parse(it) }
)

/** Mismo selector de mes en todas las pantallas. [month] null significa «todos los meses». */
@Composable
fun MonthSelector(
    month: YearMonth?,
    onMonthChange: (YearMonth?) -> Unit,
    modifier: Modifier = Modifier,
    allowAll: Boolean = true
) {
    val current = YearMonth.now()
    Surface(
        shape = MaterialTheme.shapes.medium,
        color = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.5f),
        contentColor = MaterialTheme.colorScheme.onSurface,
        modifier = modifier.fillMaxWidth()
    ) {
        Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.SpaceBetween) {
            IconButton(onClick = { onMonthChange((month ?: current.plusMonths(1)).minusMonths(1)) }) {
                Icon(Icons.Default.ChevronLeft, contentDescription = "Mes anterior")
            }
            Text(
                text = month?.let(AppDates::displayMonth) ?: "Todos los meses",
                modifier = Modifier.weight(1f),
                textAlign = TextAlign.Center,
                fontSize = 14.sp,
                fontWeight = FontWeight.SemiBold,
                color = MaterialTheme.colorScheme.onSurface
            )
            if (allowAll) {
                TextButton(onClick = { onMonthChange(if (month == null) current else null) }) {
                    Text(if (month == null) "Este mes" else "Todos", fontSize = 12.sp)
                }
            } else if (month != current) {
                TextButton(onClick = { onMonthChange(current) }) { Text("Hoy", fontSize = 12.sp) }
            }
            IconButton(
                onClick = { month?.let { onMonthChange(it.plusMonths(1)) } },
                enabled = month != null && month < current
            ) {
                Icon(Icons.Default.ChevronRight, contentDescription = "Mes siguiente")
            }
        }
    }
}

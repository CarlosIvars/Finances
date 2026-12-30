package com.carlosivars.financias.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.carlosivars.financias.model.Category
import com.carlosivars.financias.model.Transaction
import com.carlosivars.financias.ui.theme.ExpenseRed
import com.carlosivars.financias.ui.theme.IncomeGreen
import com.carlosivars.financias.ui.theme.ReviewAmber
import com.carlosivars.financias.utils.AppDates
import com.carlosivars.financias.utils.Money

fun signedAmount(tx: Transaction): String =
    (if (tx.type.isPositive) "+" else "−") + Money.format(tx.amount, tx.currency)

@Composable
fun amountColor(tx: Transaction): Color = when {
    tx.type.isTransfer -> MaterialTheme.colorScheme.onSurfaceVariant
    tx.type.isPositive -> IncomeGreen
    else -> ExpenseRed
}

/** Fila de movimiento de Inicio y Movimientos. */
@Composable
fun TransactionRow(tx: Transaction, categories: List<Category>, onClick: () -> Unit) {
    val category = Category.of(tx, categories)
    Card(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .clickable(onClickLabel = "Ver detalle", onClick = onClick),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
        shape = RoundedCornerShape(16.dp),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.25f))
    ) {
        Row(Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 12.dp), verticalAlignment = Alignment.CenterVertically) {
            CategoryIcon(
                categoryIdOrName = category.id,
                iconName = category.icon,
                colorHex = category.colorHex,
                categories = categories,
                size = 42.dp,
                iconSize = 21.dp,
                shapeRadius = 12.dp
            )
            Spacer(Modifier.width(12.dp))
            Column(Modifier.weight(1f)) {
                Text(
                    text = tx.description.lineSequence().first().trim(),
                    color = MaterialTheme.colorScheme.onSurface,
                    fontSize = 15.sp,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Spacer(Modifier.height(2.dp))
                Text(
                    text = "${AppDates.display(tx.date)} · ${if (tx.type.isTransfer) "Traspaso" else category.name}",
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    fontSize = 12.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                if (tx.needsReview) {
                    Text("Por revisar", color = ReviewAmber, fontSize = 12.sp, fontWeight = FontWeight.SemiBold)
                }
            }
            Spacer(Modifier.width(8.dp))
            Text(signedAmount(tx), color = amountColor(tx), fontSize = 15.sp, fontWeight = FontWeight.Bold, maxLines = 1)
        }
    }
}

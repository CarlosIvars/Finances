package com.carlosivars.financias.ui.components

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Computer
import androidx.compose.material.icons.filled.PhoneAndroid
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.carlosivars.financias.data.TransactionEntity
import com.carlosivars.financias.model.TransactionType
import com.carlosivars.financias.sync.MobileSyncConflict
import com.carlosivars.financias.utils.AppDates
import com.carlosivars.financias.utils.Money

@Composable
fun MergeConflictDialog(
    conflict: MobileSyncConflict,
    remaining: Int,
    onResolve: (keepLocal: Boolean) -> Unit,
    onDismiss: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        containerColor = MaterialTheme.colorScheme.surface,
        title = { Text("Cambiaste esto en dos sitios", fontSize = 19.sp, fontWeight = FontWeight.Bold) },
        text = {
            Column(Modifier.verticalScroll(rememberScrollState()), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                Text(
                    "Este movimiento se editó en el móvil y también en la web. ¿Con cuál te quedas?" +
                        if (remaining > 1) " Después ${if (remaining == 2) "queda 1" else "quedan ${remaining - 1}"} más." else "",
                    fontSize = 14.sp,
                    color = MaterialTheme.colorScheme.onSurfaceVariant
                )
                VersionCard("En el móvil", Icons.Default.PhoneAndroid, conflict.local, conflict.server, "Quedarme con la del móvil") { onResolve(true) }
                VersionCard("En la web", Icons.Default.Computer, conflict.server, conflict.local, "Quedarme con la de la web") { onResolve(false) }
            }
        },
        confirmButton = {},
        dismissButton = { TextButton(onClick = onDismiss) { Text("Decidir más tarde") } }
    )
}

@Composable
private fun VersionCard(
    title: String,
    icon: ImageVector,
    version: TransactionEntity,
    other: TransactionEntity,
    action: String,
    onClick: () -> Unit
) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surfaceVariant.copy(alpha = 0.35f)),
        border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline)
    ) {
        Column(Modifier.padding(14.dp), verticalArrangement = Arrangement.spacedBy(4.dp)) {
            Row(verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Icon(icon, contentDescription = null, modifier = Modifier.size(16.dp), tint = MaterialTheme.colorScheme.primary)
                Text(title, fontSize = 13.sp, fontWeight = FontWeight.Bold, color = MaterialTheme.colorScheme.primary)
            }
            Field(version.description, version.description != other.description)
            Field(signed(version), signed(version) != signed(other))
            Field(version.category, version.category != other.category)
            Field(AppDates.display(version.date), version.date != other.date)
            Button(onClick = onClick, modifier = Modifier.fillMaxWidth().padding(top = 6.dp)) { Text(action, fontSize = 13.sp) }
        }
    }
}

/** Lo que no coincide se resalta y se marca también con texto, no solo con color. */
@Composable
private fun Field(value: String, differs: Boolean) {
    Text(
        text = if (differs) "$value  · distinto" else value,
        fontSize = 14.sp,
        fontWeight = if (differs) FontWeight.Bold else FontWeight.Normal,
        color = MaterialTheme.colorScheme.onSurface
    )
}

private fun signed(tx: TransactionEntity): String =
    (if (TransactionType.fromName(tx.type).isPositive) "+" else "−") + Money.format(tx.amount, tx.currency)

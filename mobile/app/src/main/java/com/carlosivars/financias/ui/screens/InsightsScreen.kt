package com.carlosivars.financias.ui.screens

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.CompareArrows
import androidx.compose.material.icons.filled.Autorenew
import androidx.compose.material.icons.filled.Savings
import androidx.compose.material.icons.filled.Warning
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.Icon
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.remember
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.carlosivars.financias.model.FinancialInsights
import com.carlosivars.financias.model.InsightType
import com.carlosivars.financias.model.Transaction
import com.carlosivars.financias.ui.components.BackTopBar
import com.carlosivars.financias.ui.theme.IncomeGreen
import com.carlosivars.financias.ui.theme.PrimaryBlue
import com.carlosivars.financias.ui.theme.ReviewAmber

@Composable
fun InsightsScreen(transactions: List<Transaction>, onBackClick: () -> Unit) {
    val insights = remember(transactions) { FinancialInsights.build(transactions) }

    Scaffold(
        topBar = { BackTopBar("Consejos", onBackClick) },
        containerColor = MaterialTheme.colorScheme.background
    ) { padding ->
        LazyColumn(
            modifier = Modifier.fillMaxSize().padding(padding).padding(horizontal = 20.dp),
            contentPadding = PaddingValues(vertical = 16.dp),
            verticalArrangement = Arrangement.spacedBy(12.dp)
        ) {
            item {
                Text(
                    "Calculado en tu teléfono a partir de tus movimientos.",
                    fontSize = 13.sp, color = MaterialTheme.colorScheme.onSurfaceVariant
                )
            }
            if (insights.isEmpty()) {
                item {
                    Text(
                        "Todavía no hay suficientes movimientos para comparar. Con un par de meses empezarás a ver consejos aquí.",
                        modifier = Modifier.fillMaxWidth().padding(top = 40.dp),
                        textAlign = TextAlign.Center, color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
            items(insights, key = { it.id }) { insight ->
                val (icon, color) = when (insight.type) {
                    InsightType.WARNING -> Icons.Default.Warning to ReviewAmber
                    InsightType.COMPARISON -> Icons.AutoMirrored.Filled.CompareArrows to PrimaryBlue
                    InsightType.RECURRING -> Icons.Default.Autorenew to PrimaryBlue
                    InsightType.SAVINGS -> Icons.Default.Savings to IncomeGreen
                }
                Card(
                    modifier = Modifier.fillMaxWidth(), shape = RoundedCornerShape(16.dp),
                    colors = CardDefaults.cardColors(containerColor = MaterialTheme.colorScheme.surface),
                    border = BorderStroke(1.dp, MaterialTheme.colorScheme.outline.copy(alpha = 0.35f))
                ) {
                    Row(Modifier.padding(16.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                        Icon(icon, contentDescription = insight.type.label, tint = color, modifier = Modifier.size(22.dp))
                        Column(verticalArrangement = Arrangement.spacedBy(4.dp)) {
                            Text(insight.title, fontSize = 15.sp, fontWeight = FontWeight.SemiBold, color = MaterialTheme.colorScheme.onSurface)
                            Text(insight.description, fontSize = 14.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                }
            }
        }
    }
}

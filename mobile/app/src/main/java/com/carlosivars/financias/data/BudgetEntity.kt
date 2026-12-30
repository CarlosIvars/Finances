package com.carlosivars.financias.data

import androidx.room.Entity
import androidx.room.PrimaryKey

@Entity(tableName = "budgets")
data class BudgetEntity(
    @PrimaryKey val categoryId: String,
    val categoryName: String,
    /** 0 = eliminado en el móvil y pendiente de avisar al servidor. */
    val monthlyLimit: Double,
    val colorHex: String,
    val pendingSync: Boolean = false
)

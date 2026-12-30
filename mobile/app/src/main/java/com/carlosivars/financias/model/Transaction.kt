package com.carlosivars.financias.model

import com.carlosivars.financias.utils.AppDates
import java.time.YearMonth

enum class TransactionType {
    INCOME,
    EXPENSE,

    /** Traspasos entre cuentas propias: no son ni ingreso ni gasto. */
    TRANSFER_IN,
    TRANSFER_OUT;

    val isTransfer: Boolean get() = this == TRANSFER_IN || this == TRANSFER_OUT
    val isPositive: Boolean get() = this == INCOME || this == TRANSFER_IN

    companion object {
        fun fromName(name: String?): TransactionType = entries.find { it.name == name } ?: EXPENSE
    }
}

enum class TransactionSource {
    NOTIFICATION,
    STATEMENT,
    MANUAL;

    companion object {
        fun fromName(name: String?): TransactionSource = entries.find { it.name == name } ?: MANUAL
    }
}

data class Transaction(
    val id: String,
    val description: String,
    /** Siempre positivo; el signo lo da [type]. */
    val amount: Double,
    val currency: String,
    val type: TransactionType,
    val category: String,
    val categoryServerId: Int? = null,
    val subCategory: String? = null,
    val parentCategory: String? = null,
    val date: String,
    val timestamp: Long,
    val source: TransactionSource,
    val rawNotificationText: String? = null,
    val metadata: Map<String, String> = emptyMap(),
    val pendingSync: Boolean = true,
    val serverId: Int? = null
) {
    /** La detección no era segura (o el importe no está en euros) y conviene que la persona lo confirme. */
    val needsReview: Boolean get() = metadata[NEEDS_REVIEW] == "true"

    companion object {
        const val NEEDS_REVIEW = "needs_review"
    }
}

/** Cálculo común de ingresos y gastos para todas las pantallas. */
data class MoneySummary(val income: Double, val expense: Double) {
    val balance: Double get() = income - expense

    /** Porcentaje ahorrado de lo ingresado; null si no hubo ingresos. */
    val savingsRate: Double? get() = if (income > 0) balance / income * 100 else null
}

fun List<Transaction>.countable(): List<Transaction> =
    filter { !it.type.isTransfer && it.currency == "EUR" }

fun List<Transaction>.expenses(): List<Transaction> =
    countable().filter { it.type == TransactionType.EXPENSE }

fun List<Transaction>.summary(): MoneySummary {
    val counted = countable()
    return MoneySummary(
        income = counted.filter { it.type == TransactionType.INCOME }.sumOf { it.amount },
        expense = counted.filter { it.type == TransactionType.EXPENSE }.sumOf { it.amount }
    )
}

fun List<Transaction>.inMonth(month: YearMonth?): List<Transaction> =
    if (month == null) this else month.toString().let { prefix -> filter { AppDates.normalize(it.date)?.startsWith(prefix) == true } }

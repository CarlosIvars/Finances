package com.carlosivars.financias.model

import com.carlosivars.financias.utils.AppDates
import com.carlosivars.financias.utils.Money
import java.time.LocalDate
import java.time.YearMonth
import kotlin.math.abs
import kotlin.math.roundToInt

enum class InsightType(val label: String) {
    WARNING("Aviso"),
    COMPARISON("Comparación"),
    RECURRING("Pagos periódicos"),
    SAVINGS("Ahorro")
}

data class Insight(val id: String, val title: String, val description: String, val type: InsightType)

/** Consejos calculados solo con los movimientos reales. Si no hay datos suficientes, no se dice nada. */
object FinancialInsights {

    private const val MIN_AMOUNT = 20.0

    fun build(transactions: List<Transaction>, today: LocalDate = LocalDate.now()): List<Insight> {
        val expenses = transactions.expenses().mapNotNull { tx -> AppDates.parse(tx.date)?.let { it to tx } }
        val month = YearMonth.from(today)
        val thisMonth = expenses.filter { (day, _) -> YearMonth.from(day) == month && !day.isAfter(today) }.map { it.second }

        return listOfNotNull(
            duplicated(thisMonth),
            unusual(expenses, thisMonth),
            spendingPace(expenses, thisMonth, today),
            categoryRise(expenses, thisMonth, today),
            recurring(expenses, month),
            savings(transactions, month)
        )
    }

    private fun duplicated(thisMonth: List<Transaction>): Insight? {
        val repeated = thisMonth
            .filter { it.amount >= MIN_AMOUNT }
            .groupBy { Triple(it.date, it.description.trim().lowercase(), (it.amount * 100).roundToInt()) }
            .values.filter { it.size > 1 }
            .maxByOrNull { it.first().amount } ?: return null
        val tx = repeated.first()
        return Insight(
            "duplicated", "Posible cobro repetido",
            "«${tx.description}» aparece ${repeated.size} veces el mismo día por ${Money.format(tx.amount)}. Comprueba que no te lo hayan cobrado de más.",
            InsightType.WARNING
        )
    }

    private fun unusual(expenses: List<Pair<LocalDate, Transaction>>, thisMonth: List<Transaction>): Insight? {
        val byCategory = expenses.map { it.second }.groupBy { it.category }
        val tx = thisMonth.filter { candidate ->
            val others = byCategory[candidate.category].orEmpty().filter { it.id != candidate.id }.map { it.amount }.sorted()
            others.size >= 5 && candidate.amount >= 100 && candidate.amount > others[others.size / 2] * 4
        }.maxByOrNull { it.amount } ?: return null
        return Insight(
            "unusual", "Gasto fuera de lo habitual",
            "«${tx.description}», ${Money.format(tx.amount)}, es mucho más de lo que sueles pagar en ${tx.category}.",
            InsightType.WARNING
        )
    }

    /** Media de lo gastado hasta el mismo día en los meses anteriores con datos (hasta tres). */
    private fun averageToDate(expenses: List<Pair<LocalDate, Transaction>>, today: LocalDate): Double? {
        val totals = previousMonths(expenses, today).map { month ->
            expenses.filter { (day, _) -> YearMonth.from(day) == month && day.dayOfMonth <= today.dayOfMonth }.sumOf { it.second.amount }
        }
        return totals.takeIf { it.isNotEmpty() }?.average()
    }

    private fun previousMonths(expenses: List<Pair<LocalDate, Transaction>>, today: LocalDate): List<YearMonth> {
        val present = expenses.map { YearMonth.from(it.first) }.toSet()
        return (1L..3L).map { YearMonth.from(today).minusMonths(it) }.filter { it in present }
    }

    private fun spendingPace(expenses: List<Pair<LocalDate, Transaction>>, thisMonth: List<Transaction>, today: LocalDate): Insight? {
        val average = averageToDate(expenses, today)?.takeIf { it >= MIN_AMOUNT } ?: return null
        val current = thisMonth.sumOf { it.amount }
        val change = ((current - average) / average * 100).roundToInt()
        val detail = "Llevas ${Money.format(current)} este mes; a estas alturas sueles llevar ${Money.format(average)}."
        return when {
            abs(change) < 10 -> Insight("pace", "Gastas lo mismo que otros meses", detail, InsightType.COMPARISON)
            change > 0 -> Insight("pace", "Gastas un $change % más que otros meses", detail, InsightType.COMPARISON)
            else -> Insight("pace", "Gastas un ${-change} % menos que otros meses", detail, InsightType.COMPARISON)
        }
    }

    private fun categoryRise(expenses: List<Pair<LocalDate, Transaction>>, thisMonth: List<Transaction>, today: LocalDate): Insight? {
        val (category, current, average) = thisMonth.groupBy { it.category }.mapNotNull { (name, list) ->
            val usual = averageToDate(expenses.filter { it.second.category == name }, today) ?: return@mapNotNull null
            Triple(name, list.sumOf { it.amount }, usual)
        }.filter { (_, now, usual) -> now - usual >= MIN_AMOUNT && now > usual * 1.3 }
            .maxByOrNull { (_, now, usual) -> now - usual } ?: return null
        return Insight(
            "category_rise", "Sube el gasto en $category",
            "${Money.format(current)} este mes, frente a los ${Money.format(average)} habituales a estas alturas.",
            InsightType.COMPARISON
        )
    }

    private fun recurring(expenses: List<Pair<LocalDate, Transaction>>, month: YearMonth): Insight? {
        val recent = expenses.filter { (day, _) -> YearMonth.from(day) >= month.minusMonths(3) }
        val monthly = recent.groupBy { it.second.description.trim().lowercase() }.values.filter { group ->
            val months = group.map { YearMonth.from(it.first) }
            val amounts = group.map { it.second.amount }
            // Una vez al mes, tres meses o más y casi siempre lo mismo.
            months.toSet().size >= 3 && months.size == months.toSet().size && amounts.max() - amounts.min() <= amounts.max() * 0.15
        }
        if (monthly.isEmpty()) return null
        val latest = monthly.map { group -> group.maxBy { it.first }.second }.sortedByDescending { it.amount }
        val names = latest.take(4).joinToString(", ") { "${it.description} (${Money.format(it.amount)})" }
        val more = if (latest.size > 4) " y ${latest.size - 4} más" else ""
        return Insight(
            "recurring", "${Money.format(latest.sumOf { it.amount })} al mes en pagos fijos",
            "$names$more. Si alguno ya no lo usas, es dinero que recuperas cada mes.",
            InsightType.RECURRING
        )
    }

    /** Sobre el último mes completo: a mitad de mes el porcentaje engaña. */
    private fun savings(transactions: List<Transaction>, month: YearMonth): Insight? {
        val last = month.minusMonths(1)
        val summary = transactions.inMonth(last).summary()
        val rate = summary.savingsRate?.roundToInt() ?: return null
        val name = AppDates.displayMonth(last).lowercase()
        return if (rate >= 0) {
            Insight(
                "savings", "Ahorraste un $rate % en $name",
                "Entraron ${Money.format(summary.income)} y salieron ${Money.format(summary.expense)}.", InsightType.SAVINGS
            )
        } else {
            Insight(
                "savings", "En $name gastaste más de lo que ingresaste",
                "Entraron ${Money.format(summary.income)} y salieron ${Money.format(summary.expense)}.", InsightType.WARNING
            )
        }
    }
}

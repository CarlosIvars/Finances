package com.carlosivars.financias

import com.carlosivars.financias.model.FinancialInsights
import com.carlosivars.financias.model.Transaction
import com.carlosivars.financias.model.TransactionSource
import com.carlosivars.financias.model.TransactionType
import com.carlosivars.financias.model.inMonth
import com.carlosivars.financias.model.summary
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDate
import java.time.YearMonth

class FinancialInsightsTest {

    private var next = 0
    private val today = LocalDate.of(2026, 4, 20)

    private fun tx(
        date: String, amount: Double, name: String = "Tienda ${next}", category: String = "Ocio",
        type: TransactionType = TransactionType.EXPENSE, currency: String = "EUR"
    ) = Transaction(
        id = "t${next++}", description = name, amount = amount, currency = currency, type = type, category = category,
        date = date, timestamp = 0, source = TransactionSource.MANUAL
    )

    private fun insight(id: String, list: List<Transaction>) = FinancialInsights.build(list, today).find { it.id == id }

    @Test
    fun `sin datos no se inventa nada`() {
        assertTrue(FinancialInsights.build(emptyList(), today).isEmpty())
        assertTrue(FinancialInsights.build(listOf(tx("2026-04-02", 30.0)), today).isEmpty())
    }

    @Test
    fun `compara con los mismos dias de otros meses`() {
        val list = listOf(
            tx("2026-02-10", 100.0), tx("2026-02-28", 900.0), tx("2026-03-10", 100.0), tx("2026-03-29", 900.0),
            tx("2026-04-10", 150.0)
        )
        assertEquals("Gastas un 50 % más que otros meses", insight("pace", list)!!.title)
    }

    @Test
    fun `detecta pagos fijos y cobros repetidos`() {
        val list = listOf("2026-02-05", "2026-03-05", "2026-04-05").map { tx(it, 12.99, "Netflix", "Suscripciones") } +
            tx("2026-04-12", 40.0, "ZARA") + tx("2026-04-12", 40.0, "ZARA")
        assertEquals("12,99 € al mes en pagos fijos", insight("recurring", list)!!.title)
        assertTrue(insight("duplicated", list)!!.description.contains("ZARA"))
    }

    @Test
    fun `el ahorro es el del ultimo mes completo`() {
        val list = listOf(tx("2026-03-01", 2000.0, type = TransactionType.INCOME), tx("2026-03-09", 1500.0))
        assertEquals("Ahorraste un 25 % en marzo 2026", insight("savings", list)!!.title)
    }

    @Test
    fun `los traspasos y otras monedas no cuentan`() {
        val list = listOf(
            tx("2026-04-01", 100.0, type = TransactionType.INCOME), tx("2026-04-02", 30.0),
            tx("2026-04-03", 500.0, type = TransactionType.TRANSFER_OUT), tx("2026-04-04", 20.0, currency = "USD"),
            tx("02/04/2026 10:00", 10.0), tx("2026-03-31", 999.0)
        )
        val summary = list.inMonth(YearMonth.of(2026, 4)).summary()
        assertEquals(100.0, summary.income, 0.001)
        assertEquals(40.0, summary.expense, 0.001)
        assertEquals(60.0, summary.savingsRate!!, 0.001)
    }
}

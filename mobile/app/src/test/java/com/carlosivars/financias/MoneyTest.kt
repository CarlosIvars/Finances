package com.carlosivars.financias

import com.carlosivars.financias.utils.Money
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test

class MoneyTest {

    @Test
    fun `lee importes como los escribe un banco español`() {
        val cases = mapOf(
            "12,50" to 12.5, "12.50" to 12.5, "1.234" to 1234.0, "1.234,56" to 1234.56, "1234,56" to 1234.56,
            "1,234.56" to 1234.56, "15.000" to 15000.0, "1.234.567,89" to 1234567.89, "0,60" to 0.6, "0.500" to 0.5,
            "5" to 5.0, "-3,20 €" to -3.2, "1 234,50" to 1234.5, "12," to 12.0
        )
        cases.forEach { (text, expected) -> assertEquals(text, expected, Money.parse(text)!!, 0.0001) }
    }

    @Test
    fun `rechaza lo que no es un importe`() {
        listOf("", " ", "abc", "12a", ",", "--3", null).forEach { assertNull(it, Money.parse(it)) }
    }

    @Test
    fun `escribe en formato español`() {
        assertEquals("1.234,50 €", Money.format(1234.5))
        assertEquals("0,00 €", Money.format(-0.001))
        assertEquals("20,00 $", Money.format(20.0, "USD"))
        assertEquals("1234,50", Money.toInput(1234.5))
        assertEquals("300", Money.toInput(300.0))
    }
}

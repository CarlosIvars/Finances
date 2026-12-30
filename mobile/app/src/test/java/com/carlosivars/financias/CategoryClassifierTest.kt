package com.carlosivars.financias

import com.carlosivars.financias.notification.CategoryClassifier.classify
import org.junit.Assert.assertEquals
import org.junit.Test

class CategoryClassifierTest {

    @Test
    fun `solo cuentan palabras completas`() {
        assertEquals("Otros gastos", classify("MEDIAMARKT BARCELONA"))
        assertEquals("Otros gastos", classify("BARBERIA LUIS"))
        assertEquals("Otros gastos", classify("MEDIAMARKT"))
        assertEquals("Restaurantes", classify("BAR LUIS"))
        assertEquals("Supermercado", classify("Supermercados DIA"))
    }

    @Test
    fun `no importan los acentos`() {
        assertEquals("Salud", classify("CLÍNICA DENTAL"))
        assertEquals("Supermercado", classify("Panadería López"))
    }

    @Test
    fun `gana la coincidencia mas concreta`() {
        assertEquals("Restaurantes", classify("UBER EATS"))
        assertEquals("Transporte", classify("UBER TRIP"))
        assertEquals("Suscripciones", classify("AMAZON PRIME"))
        assertEquals("Otros gastos", classify("AMAZON MARKETPLACE"))
    }

    @Test
    fun `un ingreso solo es nomina si lo dice`() {
        assertEquals("Nómina", classify("Abono NÓMINA marzo", isIncome = true))
        assertEquals("Otros ingresos", classify("Juan Pérez", isIncome = true))
    }
}

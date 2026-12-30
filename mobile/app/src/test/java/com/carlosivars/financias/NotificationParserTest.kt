package com.carlosivars.financias

import com.carlosivars.financias.model.Transaction
import com.carlosivars.financias.model.TransactionType.EXPENSE
import com.carlosivars.financias.model.TransactionType.INCOME
import com.carlosivars.financias.notification.NotificationParser
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test
import java.time.LocalDateTime
import java.time.ZoneId

class NotificationParserTest {

    private val postedAt = LocalDateTime.of(2026, 3, 15, 23, 50).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()

    private fun parse(text: String, title: String = "Banco", pkg: String = "com.example.bank"): Transaction? =
        NotificationParser.parse(pkg, title, text, postedAt)

    private fun check(text: String, name: String, amount: Double, type: Any, category: String? = null) {
        val tx = parse(text)
        assertNotNull(text, tx)
        assertEquals(text, name, tx!!.description)
        assertEquals(text, amount, tx.amount, 0.001)
        assertEquals(text, type, tx.type)
        category?.let { assertEquals(text, it, tx.category) }
        assertFalse(text, tx.needsReview)
    }

    @Test
    fun `compras con tarjeta`() {
        check("Has pagado 12,50 € en MERCADONA", "MERCADONA", 12.5, EXPENSE, "Supermercado")
        check("Pago con tarjeta de 15,50 EUR en MERCADONA con tu tarjeta *1234", "MERCADONA", 15.5, EXPENSE)
        check("Compra de 1.234 € en MEDIAMARKT", "MEDIAMARKT", 1234.0, EXPENSE)
        check("Compra de 1.250,00 € en MEDIAMARKT.", "MEDIAMARKT", 1250.0, EXPENSE)
        check("Compra con tarjeta Santander de 22,00 EUR en Decathlon.", "Decathlon", 22.0, EXPENSE)
        check("Compra de 14,20 EUR con tarjeta *1234 en ZARA", "ZARA", 14.2, EXPENSE, "Ropa")
        check("Has pagado 12,30 € con tu tarjeta en CARREFOUR", "CARREFOUR", 12.3, EXPENSE)
        check("imagin: Compra por 14,99 € en Amazon", "Amazon", 14.99, EXPENSE)
        check("Has gastado 8,50 € en Starbucks", "Starbucks", 8.5, EXPENSE, "Restaurantes")
        check("Has pagado 12,00 € a Uber", "Uber", 12.0, EXPENSE, "Transporte")
        check("Pago aprobado: 19,90 € en FNAC", "FNAC", 19.9, EXPENSE)
        check("Has realizado una compra de 35,00 € en Repsol", "Repsol", 35.0, EXPENSE, "Gasolina")
        check("Pago autorizado de 9,00 € en VIPS", "VIPS", 9.0, EXPENSE)
        check("Has realizado un pago de 18,50 € en ZARA con tu tarjeta BBVA.", "ZARA", 18.5, EXPENSE)
        check("Compra de 20,00 € en BAR PACO. Saldo disponible: 1.300,00 €", "BAR PACO", 20.0, EXPENSE)
        check("Compra de 10,00 € en LIBRERIA EL CODIGO", "LIBRERIA EL CODIGO", 10.0, EXPENSE)
    }

    @Test
    fun `aviso de Sabadell con fecha de la operacion`() {
        val tx = parse("💳 Nueva compra de 1,00 EUR EL SUPER DE LOS PASTOR, ES, realizada el 21/SEP a las 13:16 h.")!!
        assertEquals("EL SUPER DE LOS PASTOR", tx.description)
        assertEquals(1.0, tx.amount, 0.0)
        assertEquals("21/SEP a las 13:16 h", tx.metadata["original_date"])
    }

    @Test
    fun `Google Wallet`() {
        val wallet = "com.google.android.apps.walletnfcrel"
        val card = parse("0,60 € con MASTERCARD BSCARD ••8016", "ARTURO SORIA", wallet)!!
        assertEquals("ARTURO SORIA", card.description)
        assertEquals("MASTERCARD BSCARD ••8016", card.metadata["card"])
        assertEquals("Mercadona", parse("Mercadona 24,90 €", "Google Wallet", wallet)!!.description)
        assertEquals("Repsol", parse("45,00 € en Repsol", "Google Wallet", wallet)!!.description)
    }

    @Test
    fun `bizum, transferencias, devoluciones y recibos`() {
        check("Has recibido un Bizum de 25,00 € de Juan Pérez.", "Bizum de Juan Pérez", 25.0, INCOME, "Otros ingresos")
        check("Has enviado un Bizum de 12,00 € a María.", "Bizum a María", 12.0, EXPENSE)
        check("Transferencia recibida de 500,00 € de ANA", "Transferencia de ANA", 500.0, INCOME, "Otros ingresos")
        check("Devolución de 30,00 € de ZARA", "Devolución de ZARA", 30.0, INCOME)
        check("Se ha realizado un cargo 1234,56 € IBERDROLA", "IBERDROLA", 1234.56, EXPENSE, "Hogar")
        check("Recibo de ENDESA por 45,20 €", "ENDESA", 45.2, EXPENSE, "Hogar")
        check("Has recibido tu nómina de 1.850,00 €", "Nómina", 1850.0, INCOME, "Nómina")
    }

    @Test
    fun `lo que no mueve dinero se ignora`() {
        listOf(
            "Tu saldo disponible es de 1.234,56 €",
            "Tu código es 482913 para autorizar el pago de 250,00 € en AMAZON",
            "Consigue un préstamo de 15.000 € al 5%",
            "Compra rechazada de 45,00 € en ZARA por saldo insuficiente",
            "Tu pago de 45,00 € en ZARA ha sido denegado",
            "Juan te ha solicitado un Bizum de 20,00 €",
            "El día 5 se cargará el recibo de ENDESA de 45,20 €",
            "Financia tu compra de 300,00 € en 3 meses",
            "Compra con un descuento de 10 €",
            "Has superado el límite de 500 €",
            "Hola, tienes un mensaje nuevo",
            ""
        ).forEach { assertNull(it, parse(it)) }
    }

    @Test
    fun `lo dudoso se guarda para revisar`() {
        val tx = parse("Movimiento: cargo realizado 1.234,56 €")!!
        assertEquals(1234.56, tx.amount, 0.001)
        assertTrue(tx.needsReview)

        val paid = parse("You paid €8.40 at the store", "PayPal")!!
        assertEquals(8.4, paid.amount, 0.001)
        assertTrue(paid.needsReview)
    }

    @Test
    fun `un importe en otra moneda se marca para revisar`() {
        val tx = parse("Compra de 20,00 $ en NYC DELI")!!
        assertEquals("USD", tx.currency)
        assertEquals("NYC DELI", tx.description)
        assertTrue(tx.needsReview)
    }

    @Test
    fun `la fecha es la del aviso, en formato del servidor`() {
        assertEquals("2026-03-15", parse("Has pagado 1,00 € en DIA")!!.date)
    }
}

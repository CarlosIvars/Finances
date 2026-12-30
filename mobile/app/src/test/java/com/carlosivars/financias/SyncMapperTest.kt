package com.carlosivars.financias

import com.carlosivars.financias.model.TransactionType
import com.carlosivars.financias.sync.SyncMapper
import com.carlosivars.financias.sync.CloudApi
import org.json.JSONObject
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class SyncMapperTest {

    private val fromServer = JSONObject(
        """{"id": 12, "client_id": null, "date": "2026-03-15", "description": "ZARA", "amount": "-20.50", "type": "expense",
            "category": null, "category_name": null, "parent_category_name": null, "raw_data": null, "metadata": {},
            "is_pending": true, "is_deleted": false, "updated_at": "2026-03-16T10:00:00Z"}"""
    )

    @Test
    fun `los null del servidor no se convierten en texto`() {
        val tx = SyncMapper.transactionFromServer(fromServer, null)
        assertEquals("srv_12", tx.id)
        assertEquals("Otros gastos", tx.category)
        assertNull(tx.categoryServerId)
        assertNull(tx.rawText)
        assertEquals("2026-03-15", tx.date)
        assertEquals(20.5, tx.amount, 0.001)
        assertFalse(tx.pendingSync)
        assertTrue(tx.toDomain().needsReview)
    }

    @Test
    fun `se envia la fecha del movimiento y la version de partida`() {
        val tx = SyncMapper.transactionFromServer(fromServer, null)
        val sent = SyncMapper.transactionToServer(tx.copy(timestamp = System.currentTimeMillis()), categoryId = 3)
        assertEquals("2026-03-15", sent.getString("date"))
        assertEquals("2026-03-16T10:00:00Z", sent.getString("base_updated_at"))
        assertEquals(-20.5, sent.getDouble("amount"), 0.001)
        assertFalse("por revisar: aún sin categoría", sent.has("category_id"))
    }

    @Test
    fun `los traspasos conservan su sentido`() {
        fromServer.put("type", "transfer")
        assertEquals(TransactionType.TRANSFER_OUT.name, SyncMapper.transactionFromServer(fromServer, null).type)
        fromServer.put("amount", "20.50")
        val tx = SyncMapper.transactionFromServer(fromServer, null)
        assertEquals(TransactionType.TRANSFER_IN.name, tx.type)
        assertEquals("transfer", SyncMapper.transactionToServer(tx, null).getString("type"))
    }

    @Test
    fun `la direccion se acepta escrita de varias formas`() {
        listOf("mi.servidor.es", "https://mi.servidor.es/", "https://mi.servidor.es/api", " https://mi.servidor.es/api/ ")
            .forEach { assertEquals("https://mi.servidor.es", CloudApi.normalizeBaseUrl(it)) }
    }
}

package com.carlosivars.financias

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.carlosivars.financias.data.AppDatabase
import com.carlosivars.financias.data.BudgetEntity
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

/** Actualizar la app no puede perder datos: se abre una base de la versión anterior con la nueva. */
@RunWith(RobolectricTestRunner::class)
@Config(sdk = [34])
class DatabaseMigrationTest {

    private val context = ApplicationProvider.getApplicationContext<Context>()
    private lateinit var db: AppDatabase

    @Before
    fun createVersion7() {
        context.openOrCreateDatabase(NAME, Context.MODE_PRIVATE, null).use { old ->
            old.execSQL(
                "CREATE TABLE transactions (id TEXT NOT NULL PRIMARY KEY, description TEXT NOT NULL, amount REAL NOT NULL, " +
                    "currency TEXT NOT NULL, type TEXT NOT NULL, category TEXT NOT NULL, categoryServerId INTEGER, subCategory TEXT, " +
                    "parentCategory TEXT, date TEXT NOT NULL, timestamp INTEGER NOT NULL, source TEXT NOT NULL, " +
                    "notificationHash TEXT NOT NULL, rawText TEXT, metadataJson TEXT NOT NULL, pendingSync INTEGER NOT NULL, " +
                    "serverId INTEGER, isDeleted INTEGER NOT NULL, updatedAt INTEGER NOT NULL)"
            )
            old.execSQL("CREATE UNIQUE INDEX index_transactions_notificationHash ON transactions (notificationHash)")
            old.execSQL("CREATE TABLE budgets (categoryId TEXT NOT NULL PRIMARY KEY, categoryName TEXT NOT NULL, monthlyLimit REAL NOT NULL, colorHex TEXT NOT NULL)")
            old.execSQL(
                "CREATE TABLE categories (serverId INTEGER NOT NULL PRIMARY KEY, name TEXT NOT NULL, parentServerId INTEGER, " +
                    "parentName TEXT, colorHex TEXT NOT NULL, icon TEXT NOT NULL, isIncome INTEGER NOT NULL)"
            )
            fun insert(id: String, date: String, hash: String) = old.execSQL(
                "INSERT INTO transactions VALUES (?, 'X', 10.0, 'EUR', 'EXPENSE', 'Ocio', NULL, NULL, NULL, ?, 1767000000000, 'MANUAL', ?, NULL, '{}', 0, NULL, 0, 0)",
                arrayOf(id, date, hash)
            )
            insert("local", "15/03/2026 21:40", "h1")
            insert("descargado", "2026-02-10", "server_sync_9")
            insert("null", "2026-01-01", "server_sync_10")
            old.execSQL("INSERT INTO budgets VALUES ('3', 'Ocio', 150.0, '#fff')")
            old.version = 7
        }
        db = Room.databaseBuilder(context, AppDatabase::class.java, NAME)
            .addMigrations(*AppDatabase.ALL_MIGRATIONS).allowMainThreadQueries().build()
    }

    @After
    fun close() {
        db.close()
        context.deleteDatabase(NAME)
    }

    @Test
    fun `los movimientos siguen ahi con la fecha en el formato nuevo`() = runBlocking {
        val all = db.transactionDao().getAllTransactions().first().associateBy { it.id }
        assertEquals(setOf("local", "descargado"), all.keys)
        assertEquals("2026-03-15", all.getValue("local").date)
        assertEquals("2026-02-10", all.getValue("descargado").date)
        // La hora de un descargado pasa a ser la de su día, no la de la descarga.
        assertEquals(1770724800000, all.getValue("descargado").timestamp)
        assertNull(all.getValue("local").serverUpdatedAt)
        assertFalse(db.budgetDao().getAllBudgets().first().single().pendingSync)
    }

    @Test
    fun `editar mientras se sube deja el cambio pendiente`() = runBlocking {
        val dao = db.transactionDao()
        val sent = dao.getRawTransactionById("local")!!.copy(pendingSync = true, updatedAt = 1)
        dao.updateTransaction(sent.copy(description = "editado", updatedAt = 2))
        dao.markAsSynced("local", 77, "2026-03-16T10:00:00Z", sentUpdatedAt = 1)
        assertTrue(dao.getRawTransactionById("local")!!.pendingSync)
        dao.markAsSynced("local", 77, "2026-03-16T10:00:00Z", sentUpdatedAt = 2)
        assertFalse(dao.getRawTransactionById("local")!!.pendingSync)
        assertEquals(77, dao.getRawTransactionById("local")!!.serverId)
    }

    @Test
    fun `un presupuesto quitado no se ve pero queda pendiente de avisar`() = runBlocking {
        db.budgetDao().setBudget(BudgetEntity("3", "Ocio", 0.0, "#fff", pendingSync = true))
        assertTrue(db.budgetDao().getAllBudgets().first().isEmpty())
        assertEquals(1, db.budgetDao().getPending().size)
    }

    private companion object {
        const val NAME = "migracion_test.db"
    }
}

package com.carlosivars.financias.data

import android.database.sqlite.SQLiteDatabase
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.runBlocking
import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import java.io.File

@RunWith(AndroidJUnit4::class)
class DatabaseEncryptionTest {

    private val context = InstrumentationRegistry.getInstrumentation().targetContext
    private val file = File(context.cacheDir, "plain.db")
    private val passphrase = "0123456789abcdef".repeat(4)

    @Before
    fun setUp() {
        DatabaseEncryption.loadLibrary()
        context.cacheDir.listFiles()?.forEach { it.delete() }
    }

    /** Como la app real: versión 7, modo WAL y filas todavía sin volcar al fichero principal. */
    private fun createPlaintextWithPendingWal(target: File) {
        val source = File(context.cacheDir, "source.db")
        val db = SQLiteDatabase.openOrCreateDatabase(source, null)
        db.enableWriteAheadLogging()
        db.version = 7
        db.execSQL("CREATE TABLE t (id INTEGER PRIMARY KEY, name TEXT)")
        repeat(50) { db.execSQL("INSERT INTO t (name) VALUES ('café $it')") }
        source.copyTo(target)
        File(source.path + "-wal").copyTo(File(target.path + "-wal"))
        db.close()
    }

    private fun count(db: net.zetetic.database.sqlcipher.SQLiteDatabase) =
        db.rawQuery("SELECT COUNT(*) FROM t", emptyArray<String>()).use {
            it.moveToFirst()
            it.getInt(0)
        }

    private fun open(key: String) = net.zetetic.database.sqlcipher.SQLiteDatabase.openDatabase(
        file.path, key, null, net.zetetic.database.sqlcipher.SQLiteDatabase.OPEN_READWRITE, null, null
    )

    @Test
    fun encryptsKeepingEveryRowAndTheVersion() {
        createPlaintextWithPendingWal(file)

        DatabaseEncryption.encryptIfNeeded(file, passphrase)

        assertFalse(DatabaseEncryption.isPlaintext(file))
        assertFalse(File(file.path + "-wal").exists())
        assertFalse(File(file.path + ".encrypting").exists())
        val db = open(passphrase)
        assertEquals(7, db.version)
        assertEquals(50, count(db))
        db.close()

        // Una segunda llamada no debe tocar nada.
        val before = file.readBytes()
        DatabaseEncryption.encryptIfNeeded(file, passphrase)
        assertTrue(before.contentEquals(file.readBytes()))
    }

    @Test(expected = Exception::class)
    fun wrongKeyCannotOpen() {
        createPlaintextWithPendingWal(file)
        DatabaseEncryption.encryptIfNeeded(file, passphrase)
        val db = open("otra clave")
        count(db)
    }

    @Test
    fun failureLeavesTheOriginalUntouched() {
        createPlaintextWithPendingWal(file)
        // Un directorio no vacío donde debería ir la copia impide crearla.
        val blocker = File(file.path + ".encrypting").apply { mkdir() }
        File(blocker, "x").writeText("x")

        assertTrue(runCatching { DatabaseEncryption.encryptIfNeeded(file, passphrase) }.isFailure)

        assertTrue(DatabaseEncryption.isPlaintext(file))
        val db = SQLiteDatabase.openDatabase(file.path, null, SQLiteDatabase.OPEN_READWRITE)
        db.rawQuery("SELECT COUNT(*) FROM t", null).use {
            it.moveToFirst()
            assertEquals(50, it.getInt(0))
        }
        db.close()
        File(blocker, "x").delete()
        blocker.delete()
    }

    /** El camino completo: clave en el Keystore, conversión y apertura con Room. */
    @Test
    fun roomReadsAnExistingPlaintextDatabase() = runBlocking {
        context.deleteDatabase(AppDatabase.NAME)
        val plain = androidx.room.Room
            .databaseBuilder(context, AppDatabase::class.java, AppDatabase.NAME)
            .build()
        plain.budgetDao().setBudget(BudgetEntity("food", "Alimentación", 350.0, "#10B981"))
        plain.close()
        val real = context.getDatabasePath(AppDatabase.NAME)
        assertTrue(DatabaseEncryption.isPlaintext(real))

        val budgets = AppDatabase.getDatabase(context).budgetDao().getAllBudgets().first()

        assertEquals(listOf("Alimentación"), budgets.map { it.categoryName })
        assertTrue(AppDatabase.isEncrypted)
        assertFalse(DatabaseEncryption.isPlaintext(real))
    }
}

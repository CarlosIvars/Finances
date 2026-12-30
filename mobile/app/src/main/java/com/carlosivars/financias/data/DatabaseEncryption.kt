package com.carlosivars.financias.data

import net.zetetic.database.sqlcipher.SQLiteDatabase
import java.io.File

/** Convierte una base de datos SQLite sin cifrar en una cifrada con SQLCipher. */
object DatabaseEncryption {

    private val PLAINTEXT_HEADER = "SQLite format 3\u0000".toByteArray()

    fun loadLibrary() = System.loadLibrary("sqlcipher")

    fun isPlaintext(file: File): Boolean {
        if (file.length() < PLAINTEXT_HEADER.size) return false
        val header = ByteArray(PLAINTEXT_HEADER.size)
        file.inputStream().use { java.io.DataInputStream(it).readFully(header) }
        return header.contentEquals(PLAINTEXT_HEADER)
    }

    /**
     * Cifra [file] si está en claro. Se trabaja sobre una copia y el original solo se sustituye,
     * con un renombrado atómico, cuando la copia se ha comprobado. Si algo falla, lanza una
     * excepción y el original queda intacto.
     */
    fun encryptIfNeeded(file: File, passphrase: String) {
        if (!isPlaintext(file)) return

        val copy = File(file.path + ".encrypting")
        deleteWithSidecars(copy)
        try {
            val (version, counts) = exportTo(file, copy, passphrase)
            verify(copy, passphrase, version, counts)
            check(copy.renameTo(file)) { "No se pudo sustituir la base de datos" }
        } finally {
            deleteWithSidecars(copy)
        }
    }

    private fun exportTo(source: File, target: File, passphrase: String): Pair<Int, Map<String, Long>> {
        // ATTACH hereda estos permisos: sin CREATE_IF_NECESSARY no puede crear la copia.
        val flags = SQLiteDatabase.OPEN_READWRITE or SQLiteDatabase.CREATE_IF_NECESSARY
        val db = SQLiteDatabase.openDatabase(source.path, "", null, flags, null, null)
        try {
            // Vuelca el WAL al fichero principal y lo elimina, para que no sobreviva al renombrado.
            val mode = db.rawQuery("PRAGMA journal_mode=DELETE", emptyArray<String>()).use {
                it.moveToFirst()
                it.getString(0)
            }
            check(mode.equals("delete", ignoreCase = true)) { "La base de datos está en uso ($mode)" }

            val version = db.version
            val counts = rowCounts(db)
            db.execSQL("ATTACH DATABASE ? AS encrypted KEY ?", arrayOf<Any>(target.path, passphrase))
            db.rawQuery("SELECT sqlcipher_export('encrypted')", emptyArray<String>()).use { it.moveToFirst() }
            db.execSQL("PRAGMA encrypted.user_version = $version")
            db.execSQL("DETACH DATABASE encrypted")
            return version to counts
        } finally {
            db.close()
        }
    }

    private fun verify(file: File, passphrase: String, version: Int, counts: Map<String, Long>) {
        check(!isPlaintext(file)) { "La copia no ha quedado cifrada" }
        val db = SQLiteDatabase.openDatabase(file.path, passphrase, null, SQLiteDatabase.OPEN_READWRITE, null, null)
        try {
            check(db.version == version) { "La versión del esquema no coincide" }
            check(rowCounts(db) == counts) { "El número de filas no coincide" }
        } finally {
            db.close()
        }
    }

    private fun rowCounts(db: SQLiteDatabase): Map<String, Long> {
        val tables = db.rawQuery(
            "SELECT name FROM sqlite_master WHERE type = 'table'",
            emptyArray<String>()
        ).use { cursor ->
            buildList { while (cursor.moveToNext()) add(cursor.getString(0)) }
        }
        return tables.associateWith { table ->
            db.rawQuery("SELECT COUNT(*) FROM `$table`", emptyArray<String>()).use {
                it.moveToFirst()
                it.getLong(0)
            }
        }
    }

    private fun deleteWithSidecars(file: File) {
        listOf("", "-wal", "-shm", "-journal").forEach { File(file.path + it).delete() }
    }
}

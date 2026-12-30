package com.carlosivars.financias.data

import android.content.Context
import android.util.Log
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase
import net.zetetic.database.sqlcipher.SupportOpenHelperFactory

@Database(
    entities = [TransactionEntity::class, BudgetEntity::class, CategoryEntity::class],
    version = 7,
    exportSchema = false
)
abstract class AppDatabase : RoomDatabase() {

    abstract fun transactionDao(): TransactionDao
    abstract fun budgetDao(): BudgetDao
    abstract fun categoryDao(): CategoryDao

    companion object {
        const val NAME = "financias_local.db"
        private const val TAG = "FinancIAsDatabase"

        @Volatile
        private var INSTANCE: AppDatabase? = null

        /** Refleja el estado real del fichero; la interfaz lo muestra al usuario. */
        @Volatile
        var isEncrypted = false
            private set

        /**
         * Migración 1 -> 2: Crear tabla budgets
         */
        val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("""
                    CREATE TABLE IF NOT EXISTS `budgets` (
                        `categoryId` TEXT NOT NULL PRIMARY KEY,
                        `categoryName` TEXT NOT NULL,
                        `monthlyLimit` REAL NOT NULL,
                        `colorHex` TEXT NOT NULL
                    )
                """.trimIndent())
            }
        }

        /**
         * Migración 2 -> 3: Soporte para sincronización (pendingSync, serverId)
         */
        val MIGRATION_2_3 = object : Migration(2, 3) {
            override fun migrate(db: SupportSQLiteDatabase) {
                try {
                    db.execSQL("ALTER TABLE `transactions` ADD COLUMN `pendingSync` INTEGER NOT NULL DEFAULT 1")
                } catch (_: Exception) {}
                try {
                    db.execSQL("ALTER TABLE `transactions` ADD COLUMN `serverId` INTEGER DEFAULT NULL")
                } catch (_: Exception) {}
            }
        }

        /**
         * Migración 3 -> 4: Soporte para metadatos ricos y categorías jerárquicas
         */
        val MIGRATION_3_4 = object : Migration(3, 4) {
            override fun migrate(db: SupportSQLiteDatabase) {
                try {
                    db.execSQL("ALTER TABLE `transactions` ADD COLUMN `subCategory` TEXT DEFAULT NULL")
                } catch (_: Exception) {}
                try {
                    db.execSQL("ALTER TABLE `transactions` ADD COLUMN `parentCategory` TEXT DEFAULT NULL")
                } catch (_: Exception) {}
                try {
                    db.execSQL("ALTER TABLE `transactions` ADD COLUMN `metadataJson` TEXT NOT NULL DEFAULT '{}'")
                } catch (_: Exception) {}
            }
        }

        /**
         * Migraciones directas para saltos de versión
         */
        val MIGRATION_1_4 = object : Migration(1, 4) {
            override fun migrate(db: SupportSQLiteDatabase) {
                MIGRATION_1_2.migrate(db)
                MIGRATION_2_3.migrate(db)
                MIGRATION_3_4.migrate(db)
            }
        }

        val MIGRATION_2_4 = object : Migration(2, 4) {
            override fun migrate(db: SupportSQLiteDatabase) {
                MIGRATION_2_3.migrate(db)
                MIGRATION_3_4.migrate(db)
            }
        }

        /** The mobile catalogue is a cache of the authenticated user's server categories. */
        val MIGRATION_4_5 = object : Migration(4, 5) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE `transactions` ADD COLUMN `categoryServerId` INTEGER DEFAULT NULL")
                db.execSQL("""
                    CREATE TABLE IF NOT EXISTS `categories` (
                        `serverId` INTEGER NOT NULL PRIMARY KEY,
                        `name` TEXT NOT NULL,
                        `parentServerId` INTEGER,
                        `parentName` TEXT,
                        `colorHex` TEXT NOT NULL,
                        `isIncome` INTEGER NOT NULL
                    )
                """.trimIndent())
            }
        }

        val MIGRATION_5_6 = object : Migration(5, 6) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE `categories` ADD COLUMN `icon` TEXT NOT NULL DEFAULT 'credit_card'")
            }
        }

        val MIGRATION_6_7 = object : Migration(6, 7) {
            override fun migrate(db: SupportSQLiteDatabase) {
                try {
                    db.execSQL("ALTER TABLE `transactions` ADD COLUMN `isDeleted` INTEGER NOT NULL DEFAULT 0")
                } catch (_: Exception) {}
                try {
                    db.execSQL("ALTER TABLE `transactions` ADD COLUMN `updatedAt` INTEGER NOT NULL DEFAULT 0")
                } catch (_: Exception) {}
            }
        }

        fun getDatabase(context: Context): AppDatabase {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: build(context.applicationContext).also { INSTANCE = it }
            }
        }

        private fun build(context: Context): AppDatabase {
            val builder = Room.databaseBuilder(context, AppDatabase::class.java, NAME)
                .addMigrations(
                    MIGRATION_1_2,
                    MIGRATION_2_3,
                    MIGRATION_3_4,
                    MIGRATION_1_4,
                    MIGRATION_2_4,
                    MIGRATION_4_5,
                    MIGRATION_5_6,
                    MIGRATION_6_7
                )

            DatabaseEncryption.loadLibrary()
            val file = context.getDatabasePath(NAME)
            val passphrase = try {
                DatabaseKey.getOrCreate(context).also { DatabaseEncryption.encryptIfNeeded(file, it) }
            } catch (e: Exception) {
                // Con los datos aún en claro es preferible seguir funcionando y reintentar en el
                // próximo arranque. Si ya están cifrados no hay alternativa: se propaga el error.
                if (file.exists() && !DatabaseEncryption.isPlaintext(file)) throw e
                Log.e(TAG, "No se pudo cifrar la base de datos; se reintentará", e)
                null
            }

            if (passphrase != null) {
                builder.openHelperFactory(SupportOpenHelperFactory(passphrase.toByteArray()))
                isEncrypted = true
            }
            return builder.build()
        }
    }
}

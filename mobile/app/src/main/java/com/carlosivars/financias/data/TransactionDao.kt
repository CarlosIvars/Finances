package com.carlosivars.financias.data

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import kotlinx.coroutines.flow.Flow

@Dao
interface TransactionDao {

    @Query("SELECT * FROM transactions WHERE isDeleted = 0 ORDER BY date DESC, timestamp DESC")
    fun getAllTransactions(): Flow<List<TransactionEntity>>

    @Query("SELECT * FROM transactions WHERE id = :id LIMIT 1")
    suspend fun getRawTransactionById(id: String): TransactionEntity?

    @Query("SELECT * FROM transactions WHERE serverId = :serverId LIMIT 1")
    suspend fun getByServerId(serverId: Int): TransactionEntity?

    @Query("SELECT * FROM transactions WHERE timestamp > :since AND source = 'NOTIFICATION' AND isDeleted = 0 ORDER BY timestamp DESC")
    suspend fun getNotificationsSince(since: Long): List<TransactionEntity>

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertTransaction(transaction: TransactionEntity): Long

    @Update
    suspend fun updateTransaction(transaction: TransactionEntity): Int

    // Un importe en otra moneda no se sube hasta que alguien lo pase a euros.
    @Query("SELECT * FROM transactions WHERE pendingSync = 1 AND isDeleted = 0 AND currency = 'EUR'")
    suspend fun getPendingSyncTransactions(): List<TransactionEntity>

    @Query("SELECT * FROM transactions WHERE pendingSync = 1 AND isDeleted = 1")
    suspend fun getPendingDeletedTransactions(): List<TransactionEntity>

    @Query("SELECT COUNT(*) FROM transactions WHERE pendingSync = 1 AND currency = 'EUR'")
    fun observePendingCount(): Flow<Int>

    @Query("SELECT COUNT(*) FROM transactions WHERE pendingSync = 1 AND currency = 'EUR'")
    suspend fun countPendingSync(): Int

    /** Si se editó mientras se enviaba, sigue pendiente. */
    @Query(
        """
        UPDATE transactions
        SET serverId = :serverId,
            serverUpdatedAt = :serverUpdatedAt,
            pendingSync = CASE WHEN updatedAt = :sentUpdatedAt THEN 0 ELSE 1 END
        WHERE id = :localId
        """
    )
    suspend fun markAsSynced(localId: String, serverId: Int, serverUpdatedAt: String?, sentUpdatedAt: Long): Int

    @Query("UPDATE transactions SET isDeleted = 1, pendingSync = 1, updatedAt = :updatedAt WHERE id = :id")
    suspend fun softDeleteTransaction(id: String, updatedAt: Long = System.currentTimeMillis()): Int

    @Query("DELETE FROM transactions WHERE id = :id")
    suspend fun purgeTransaction(id: String): Int

    @Query("DELETE FROM transactions WHERE serverId = :serverId")
    suspend fun purgeByServerId(serverId: Int): Int

    @Query("UPDATE transactions SET pendingSync = 1 WHERE serverId IS NULL AND isDeleted = 0")
    suspend fun markAllUnsyncedAsPending(): Int

    /** Al cambiar de cuenta se conserva lo que solo existe en el móvil. */
    @Query("DELETE FROM transactions WHERE serverId IS NOT NULL")
    suspend fun clearDownloaded()

    @Query("DELETE FROM transactions")
    suspend fun clearAll()
}

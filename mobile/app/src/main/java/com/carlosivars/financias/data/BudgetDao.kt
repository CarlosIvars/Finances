package com.carlosivars.financias.data

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

@Dao
interface BudgetDao {

    @Query("SELECT * FROM budgets WHERE monthlyLimit > 0 ORDER BY monthlyLimit DESC")
    fun getAllBudgets(): Flow<List<BudgetEntity>>

    @Query("SELECT * FROM budgets WHERE pendingSync = 1")
    suspend fun getPending(): List<BudgetEntity>

    @Query("SELECT COUNT(*) FROM budgets WHERE pendingSync = 1")
    suspend fun countPending(): Int

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun setBudget(budget: BudgetEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertAll(budgets: List<BudgetEntity>)

    /** Solo si no se ha vuelto a cambiar mientras se enviaba. */
    @Query("UPDATE budgets SET pendingSync = 0 WHERE categoryId = :categoryId AND monthlyLimit = :sentLimit")
    suspend fun markAsSynced(categoryId: String, sentLimit: Double)

    @Query("DELETE FROM budgets WHERE pendingSync = 0")
    suspend fun clearSynced()

    @Query("DELETE FROM budgets")
    suspend fun clear()
}

package com.carlosivars.financias.data

import android.content.Context
import com.carlosivars.financias.model.Category
import com.carlosivars.financias.model.Transaction
import com.carlosivars.financias.model.TransactionSource
import com.carlosivars.financias.model.TransactionType
import com.carlosivars.financias.sync.CloudApi
import com.carlosivars.financias.sync.CloudException
import com.carlosivars.financias.sync.MobileSyncConflict
import com.carlosivars.financias.sync.SyncManager
import com.carlosivars.financias.sync.SyncResult
import com.carlosivars.financias.sync.intOrNull
import com.carlosivars.financias.sync.objects
import com.carlosivars.financias.sync.stringOrNull
import com.carlosivars.financias.utils.AppDates
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.util.UUID

class TransactionRepository(context: Context) {

    private val db = AppDatabase.getDatabase(context)
    private val transactionDao = db.transactionDao()
    private val budgetDao = db.budgetDao()
    private val categoryDao = db.categoryDao()
    val securePrefs = SecurePreferencesManager(context)
    private val syncManager = SyncManager(context)
    private val api = CloudApi(securePrefs)

    val allTransactions: Flow<List<Transaction>> =
        transactionDao.getAllTransactions().map { entities -> entities.map { it.toDomain() } }

    val allBudgets: Flow<List<BudgetEntity>> = budgetDao.getAllBudgets()

    /** Las categorías del servidor mandan; las incluidas solo sirven hasta la primera sincronización. */
    val allCategories: Flow<List<Category>> = categoryDao.observeAll().map { entities ->
        entities.map { it.toDomain() }.ifEmpty { Category.ALL }
    }

    val pendingCount: Flow<Int> = transactionDao.observePendingCount()

    val conflicts: StateFlow<List<MobileSyncConflict>> = SyncManager.conflicts

    // ------------------------------------------------------------------ sincronización y cuenta

    suspend fun getPendingSyncCount(): Int = syncManager.countPendingSync()

    suspend fun performSync(): SyncResult = syncManager.performFullSync()

    suspend fun replaceWithServerData(): SyncResult = syncManager.replaceWithServerData()

    suspend fun resolveConflict(conflict: MobileSyncConflict, keepLocal: Boolean) =
        syncManager.resolveConflict(conflict, keepLocal)

    fun postponeConflict(conflict: MobileSyncConflict) = SyncManager.postpone(conflict)

    suspend fun login(serverUrl: String, username: String, password: String): SyncResult = withContext(Dispatchers.IO) {
        val previousUser = securePrefs.cloudUsername
        try {
            api.login(serverUrl, username, password)
        } catch (e: CloudException) {
            return@withContext SyncResult(false, message = e.message ?: "No se ha podido iniciar sesión.")
        }
        if (previousUser.isNotBlank() && !previousUser.equals(username, ignoreCase = true)) forgetDownloadedData()
        securePrefs.isCloudSyncEnabled = true
        performSync()
    }

    /** Los movimientos se quedan en el móvil; deja de sincronizarse. */
    fun logout() {
        val username = securePrefs.cloudUsername
        securePrefs.clearAccount()
        // Se recuerda para no mezclar los datos si después entra otra persona.
        securePrefs.cloudUsername = username
        SyncManager.clearConflicts()
    }

    private suspend fun forgetDownloadedData() {
        transactionDao.clearDownloaded()
        budgetDao.clear()
        categoryDao.clear()
        securePrefs.syncSince = ""
        SyncManager.clearConflicts()
    }

    /** Comprueba la dirección y la sesión a la vez: que el servidor exista no basta. */
    suspend fun testCloudConnection(): Pair<Boolean, String> = withContext(Dispatchers.IO) {
        try {
            api.get("/api/sync/status/")
            true to "Conectado y con la sesión iniciada."
        } catch (e: CloudException) {
            false to (e.message ?: "No se ha podido conectar.")
        }
    }

    // ------------------------------------------------------------------ movimientos

    suspend fun saveTransaction(transaction: Transaction, notificationHash: String): Boolean = withContext(Dispatchers.IO) {
        val category = transaction.categoryServerId?.let { categoryDao.getById(it) } ?: findCategory(transaction.category)
        val entity = TransactionEntity.fromDomain(
            if (category == null) transaction else transaction.copy(
                category = category.name,
                categoryServerId = category.serverId,
                parentCategory = category.parentName
            ),
            notificationHash
        )
        transactionDao.insertTransaction(entity) != -1L
    }

    /** Si la persona no tiene «Supermercado», sirve la categoría que lo contiene. */
    private suspend fun findCategory(name: String): CategoryEntity? =
        categoryDao.getByName(name)
            ?: Category.ALL.find { it.name.equals(name, ignoreCase = true) }?.parentName?.let { categoryDao.getByName(it) }

    suspend fun getRecentNotifications(windowMs: Long): List<Transaction> = withContext(Dispatchers.IO) {
        transactionDao.getNotificationsSince(System.currentTimeMillis() - windowMs).map { it.toDomain() }
    }

    suspend fun addManualTransaction(
        description: String,
        amount: Double,
        type: TransactionType,
        category: Category,
        date: String = AppDates.today()
    ): Boolean {
        val id = "manual_${UUID.randomUUID()}"
        return saveTransaction(
            Transaction(
                id = id,
                description = description,
                amount = amount,
                currency = "EUR",
                type = type,
                category = category.name,
                categoryServerId = category.id.toIntOrNull(),
                parentCategory = category.parentName,
                date = date,
                timestamp = if (date == AppDates.today()) System.currentTimeMillis() else AppDates.toMillis(date),
                source = TransactionSource.MANUAL
            ),
            id
        )
    }

    suspend fun editTransaction(
        id: String,
        description: String,
        amount: Double,
        type: TransactionType,
        category: Category,
        date: String
    ) = update(id) { current ->
        current.copy(
            description = description,
            amount = amount,
            currency = "EUR",
            type = type.name,
            date = date,
            timestamp = if (date == current.date) current.timestamp else AppDates.toMillis(date)
        ).withCategory(category)
    }

    suspend fun updateCategory(id: String, category: Category) = update(id) { it.withCategory(category) }

    /** «Es correcto»: se queda como está y deja de aparecer por revisar. */
    suspend fun confirmTransaction(id: String) = update(id) { it.reviewed() }

    private suspend fun update(id: String, change: (TransactionEntity) -> TransactionEntity): Boolean = withContext(Dispatchers.IO) {
        val current = transactionDao.getRawTransactionById(id) ?: return@withContext false
        transactionDao.updateTransaction(change(current).copy(pendingSync = true, updatedAt = System.currentTimeMillis())) > 0
    }

    private fun TransactionEntity.withCategory(category: Category) = copy(
        category = category.name,
        categoryServerId = category.id.toIntOrNull(),
        parentCategory = category.parentName,
        subCategory = null
    ).reviewed()

    private fun TransactionEntity.reviewed(): TransactionEntity = try {
        copy(metadataJson = JSONObject(metadataJson).apply { remove(Transaction.NEEDS_REVIEW) }.toString())
    } catch (_: Exception) {
        this
    }

    suspend fun deleteTransaction(id: String) = withContext(Dispatchers.IO) {
        val tx = transactionDao.getRawTransactionById(id) ?: return@withContext
        if (tx.serverId != null || !tx.pendingSync) {
            // Se oculta y se avisa al servidor en la próxima sincronización.
            transactionDao.softDeleteTransaction(id)
        } else {
            transactionDao.purgeTransaction(id)
        }
    }

    suspend fun undoDelete(tx: Transaction) = withContext(Dispatchers.IO) {
        val hidden = transactionDao.getRawTransactionById(tx.id)
        when {
            hidden != null -> transactionDao.updateTransaction(
                hidden.copy(isDeleted = false, pendingSync = tx.pendingSync, updatedAt = System.currentTimeMillis())
            )
            // Si ya se subió la baja, vuelve como un movimiento nuevo.
            tx.serverId != null -> {
                val id = "manual_${UUID.randomUUID()}"
                transactionDao.insertTransaction(
                    TransactionEntity.fromDomain(tx.copy(id = id, serverId = null, pendingSync = true), id)
                )
            }
            else -> transactionDao.insertTransaction(TransactionEntity.fromDomain(tx, "undo_${tx.id}"))
        }
    }

    suspend fun setBudget(categoryId: String, categoryName: String, limit: Double, colorHex: String) =
        budgetDao.setBudget(BudgetEntity(categoryId, categoryName, limit, colorHex, pendingSync = true))

    // ------------------------------------------------------------------ borrado y copias

    /** Vacía el móvil. La web no cambia y, al sincronizar, todo vuelve a descargarse. */
    suspend fun clearLocalData() = withContext(Dispatchers.IO) {
        transactionDao.clearAll()
        budgetDao.clear()
        categoryDao.clear()
        securePrefs.syncSince = ""
        SyncManager.clearConflicts()
    }

    /** Además olvida la cuenta, las claves y los ajustes. */
    suspend fun clearEverything() {
        clearLocalData()
        securePrefs.clearAll()
    }

    suspend fun exportBackupJson(): String = withContext(Dispatchers.IO) {
        val transactions = allTransactions.first().map { tx ->
            JSONObject()
                .put("id", tx.id)
                .put("description", tx.description)
                .put("amount", tx.amount)
                .put("currency", tx.currency)
                .put("type", tx.type.name)
                .put("category", tx.category)
                .put("categoryServerId", tx.categoryServerId ?: JSONObject.NULL)
                .put("parentCategory", tx.parentCategory ?: JSONObject.NULL)
                .put("date", tx.date)
                .put("timestamp", tx.timestamp)
                .put("source", tx.source.name)
                .put("serverId", tx.serverId ?: JSONObject.NULL)
                .put("rawText", tx.rawNotificationText ?: JSONObject.NULL)
                .put("metadata", JSONObject(tx.metadata))
        }
        val budgets = allBudgets.first().map { budget ->
            JSONObject()
                .put("categoryId", budget.categoryId)
                .put("categoryName", budget.categoryName)
                .put("monthlyLimit", budget.monthlyLimit)
                .put("colorHex", budget.colorHex)
        }
        JSONObject()
            .put("version", 2)
            .put("app", "FinancIAs")
            .put("exportDate", AppDates.today())
            .put("transactions", JSONArray(transactions))
            .put("budgets", JSONArray(budgets))
            .toString(2)
    }

    /** Añade lo que falte. No duplica ni pisa lo que ya está en el móvil. */
    suspend fun restoreBackupJson(content: String): Result<Int> = withContext(Dispatchers.IO) {
        runCatching {
            val root = JSONObject(content)
            var restored = 0
            for (item in root.getJSONArray("transactions").objects()) {
                val serverId = item.intOrNull("serverId")
                val id = item.getString("id")
                if (transactionDao.getRawTransactionById(id) != null) continue
                if (serverId != null && transactionDao.getByServerId(serverId) != null) continue

                val metadata = item.optJSONObject("metadata") ?: JSONObject()
                val saved = transactionDao.insertTransaction(
                    TransactionEntity(
                        id = id,
                        description = item.getString("description"),
                        amount = item.getDouble("amount"),
                        currency = item.stringOrNull("currency") ?: "EUR",
                        type = TransactionType.fromName(item.stringOrNull("type")).name,
                        category = item.getString("category"),
                        categoryServerId = item.intOrNull("categoryServerId"),
                        parentCategory = item.stringOrNull("parentCategory"),
                        date = AppDates.normalize(item.stringOrNull("date")) ?: AppDates.fromMillis(item.getLong("timestamp")),
                        timestamp = item.getLong("timestamp"),
                        source = TransactionSource.fromName(item.stringOrNull("source")).name,
                        notificationHash = "restore_$id",
                        rawText = item.stringOrNull("rawText"),
                        metadataJson = metadata.toString(),
                        pendingSync = true,
                        serverId = serverId
                    )
                )
                if (saved != -1L) restored++
            }

            val present = allBudgets.first().map { it.categoryId }.toSet()
            for (item in root.optJSONArray("budgets")?.objects().orEmpty()) {
                if (item.getString("categoryId") in present) continue
                setBudget(
                    item.getString("categoryId"), item.getString("categoryName"),
                    item.getDouble("monthlyLimit"), item.getString("colorHex")
                )
            }
            restored
        }
    }
}

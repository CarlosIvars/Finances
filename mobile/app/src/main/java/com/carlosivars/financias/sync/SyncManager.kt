package com.carlosivars.financias.sync

import android.content.Context
import android.util.Log
import androidx.room.withTransaction
import com.carlosivars.financias.data.AppDatabase
import com.carlosivars.financias.data.BudgetEntity
import com.carlosivars.financias.data.CategoryEntity
import com.carlosivars.financias.data.SecurePreferencesManager
import com.carlosivars.financias.data.TransactionEntity
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject
import java.time.OffsetDateTime

data class SyncResult(
    val success: Boolean,
    val pushedCount: Int = 0,
    val pulledCount: Int = 0,
    val message: String,
    val isSessionExpired: Boolean = false
)

/**
 * Sincronización con la web: primero sube lo pendiente y después descarga lo que haya cambiado.
 *
 * Nada de lo que hay en el móvil se toca hasta tener la descarga completa, y se aplica todo a la vez.
 */
class SyncManager(context: Context) {

    companion object {
        private const val TAG = "FinancIAsSync"
        private const val PUSH_BATCH = 200

        /** La sincronización manual y la periódica no pueden ir a la vez. */
        private val mutex = Mutex()

        private val _conflicts = MutableStateFlow<List<MobileSyncConflict>>(emptyList())
        val conflicts: StateFlow<List<MobileSyncConflict>> = _conflicts.asStateFlow()

        /** «Decidir más tarde»: volverá a preguntarse en la próxima sincronización. */
        fun postpone(conflict: MobileSyncConflict) = _conflicts.update { list -> list.filter { it.local.id != conflict.local.id } }

        fun clearConflicts() {
            _conflicts.value = emptyList()
        }
    }

    private class Download(
        val transactions: List<JSONObject>,
        val deletedIds: List<Int>,
        val deletedClientIds: List<String>,
        val categories: List<CategoryEntity>,
        val budgets: List<BudgetEntity>,
        val serverTime: String
    )

    private val db = AppDatabase.getDatabase(context)
    private val transactionDao = db.transactionDao()
    private val categoryDao = db.categoryDao()
    private val budgetDao = db.budgetDao()
    private val prefs = SecurePreferencesManager(context)
    private val api = CloudApi(prefs)

    suspend fun countPendingSync(): Int = withContext(Dispatchers.IO) {
        transactionDao.countPendingSync() + budgetDao.countPending()
    }

    suspend fun performFullSync(): SyncResult = guarded {
        transactionDao.markAllUnsyncedAsPending()
        val errors = mutableListOf<String>()
        val pushed = push(errors)
        val pulled = apply(download(prefs.syncSince), replaceAll = false)

        val pendingDecisions = _conflicts.value.size
        val message = buildString {
            append(
                when {
                    pushed == 0 && pulled == 0 -> if (pendingDecisions + errors.size == 0) "Todo al día." else ""
                    pushed == 0 -> "${movements(pulled)} de la web."
                    pulled == 0 -> "${movements(pushed)} a la web."
                    else -> "$pushed a la web y $pulled de la web."
                }
            )
            if (pendingDecisions > 0) append(" Hay $pendingDecisions que cambió también en la web: elige con cuál te quedas.")
            if (errors.isNotEmpty()) append(" No se han podido subir ${errors.size}: ${errors.first()}")
        }
        SyncResult(success = errors.isEmpty(), pushedCount = pushed, pulledCount = pulled, message = message.trim())
    }

    /** Descarta lo que hay en el móvil y lo sustituye por lo de la web. Si la descarga falla, no se borra nada. */
    suspend fun replaceWithServerData(): SyncResult = guarded {
        val pulled = apply(download(since = ""), replaceAll = true)
        clearConflicts()
        SyncResult(success = true, pulledCount = pulled, message = "Descargados $pulled movimientos de la web.")
    }

    private fun movements(count: Int) = if (count == 1) "1 movimiento" else "$count movimientos"

    private suspend fun guarded(block: suspend () -> SyncResult): SyncResult = withContext(Dispatchers.IO) {
        if (prefs.cloudServerUrl.isBlank()) {
            return@withContext SyncResult(false, message = "Conecta la app con tu servidor en Más › Ajustes.")
        }
        if (prefs.cloudAuthToken.isBlank()) {
            return@withContext SyncResult(false, message = "Inicia sesión en Más › Ajustes.", isSessionExpired = true)
        }
        try {
            mutex.withLock { block() }
        } catch (e: CancellationException) {
            throw e
        } catch (e: CloudException) {
            SyncResult(false, message = e.message ?: "No se ha podido sincronizar.", isSessionExpired = e.isSessionExpired)
        } catch (e: Exception) {
            Log.e(TAG, "Fallo al sincronizar", e)
            SyncResult(false, message = "No se ha podido sincronizar. Tus datos del móvil no han cambiado.")
        }
    }

    // ------------------------------------------------------------------ subida

    private suspend fun push(errors: MutableList<String>): Int {
        val pending = transactionDao.getPendingSyncTransactions()
        val deleted = transactionDao.getPendingDeletedTransactions()
        val budgets = budgetDao.getPending()
        if (pending.isEmpty() && deleted.isEmpty() && budgets.isEmpty()) {
            clearConflicts()
            return 0
        }

        var pushed = 0
        val found = mutableListOf<MobileSyncConflict>()
        val batches = pending.chunked(PUSH_BATCH).ifEmpty { listOf(emptyList()) }
        for ((index, batch) in batches.withIndex()) {
            val body = JSONObject().put(
                "transactions",
                JSONArray(batch.map { SyncMapper.transactionToServer(it, it.categoryServerId ?: categoryDao.findServerIdByName(it.category)) })
            )
            if (index == 0) {
                body.put("deleted_ids", JSONArray(deleted.mapNotNull { it.serverId }))
                body.put("deleted_client_ids", JSONArray(deleted.map { it.id }))
                body.put(
                    "budgets",
                    JSONArray(
                        budgets.map {
                            JSONObject()
                                .put("category_id", it.categoryId)
                                .put("category_name", it.categoryName)
                                .put("amount", it.monthlyLimit)
                        }
                    )
                )
            }

            val response = api.post("/api/sync/push/", body)
            val sent = batch.associateBy { it.id }

            for (item in response.optJSONArray("created")?.objects().orEmpty()) {
                val local = sent[item.stringOrNull("local_id")] ?: continue
                if (item.stringOrNull("status") == "deleted") {
                    transactionDao.purgeTransaction(local.id)
                } else {
                    transactionDao.markAsSynced(local.id, item.getInt("server_id"), item.stringOrNull("updated_at"), local.updatedAt)
                    pushed++
                }
            }
            for (item in response.optJSONArray("conflicts")?.objects().orEmpty()) {
                val local = sent[item.stringOrNull("local_id")] ?: continue
                found += MobileSyncConflict(local, SyncMapper.transactionFromServer(item.getJSONObject("server"), local))
            }
            for (item in response.optJSONArray("errors")?.objects().orEmpty()) {
                errors += item.stringOrNull("error") ?: "error desconocido"
            }
        }

        deleted.forEach { transactionDao.purgeTransaction(it.id) }
        budgets.forEach { budgetDao.markAsSynced(it.categoryId, it.monthlyLimit) }
        _conflicts.value = found
        return pushed + deleted.size + budgets.size
    }

    // ------------------------------------------------------------------ descarga

    private fun download(since: String): Download {
        val transactions = mutableListOf<JSONObject>()
        val deletedIds = mutableListOf<Int>()
        val deletedClientIds = mutableListOf<String>()
        var first: JSONObject? = null
        var cursor: String? = null
        do {
            val page = api.post(
                "/api/sync/pull/",
                JSONObject().put("paginate", true).put("since", since.ifBlank { JSONObject.NULL }).put("cursor", cursor ?: JSONObject.NULL)
            )
            // Los datos generales y la hora son los de la primera página: lo que cambie después se verá la próxima vez.
            if (first == null) first = page
            transactions += page.getJSONArray("transactions").objects()
            page.optJSONArray("deleted_ids")?.let { ids -> repeat(ids.length()) { deletedIds += ids.getInt(it) } }
            page.optJSONArray("deleted_client_ids")?.let { ids -> repeat(ids.length()) { deletedClientIds += ids.getString(it) } }
            cursor = page.stringOrNull("next_cursor")
        } while (page.optBoolean("has_more") && cursor != null)

        val head = checkNotNull(first)
        return Download(
            transactions = transactions.filterNot { it.optBoolean("is_deleted") },
            deletedIds = deletedIds,
            deletedClientIds = deletedClientIds,
            categories = SyncMapper.categories(head.optJSONArray("categories") ?: JSONArray()),
            budgets = SyncMapper.budgets(head.optJSONArray("budgets") ?: JSONArray()),
            serverTime = head.getString("server_time")
        )
    }

    private suspend fun apply(download: Download, replaceAll: Boolean): Int {
        val changed = db.withTransaction {
            if (replaceAll) {
                transactionDao.clearAll()
                budgetDao.clear()
            }
            categoryDao.replaceAll(download.categories)

            // Una lista vacía significa que en la web no hay presupuestos, no que falten datos.
            val mine = budgetDao.getPending().map { it.categoryId }.toSet()
            budgetDao.clearSynced()
            budgetDao.insertAll(download.budgets.filter { it.categoryId !in mine })

            var count = 0
            download.deletedIds.forEach { count += transactionDao.purgeByServerId(it) }
            download.deletedClientIds.forEach { count += transactionDao.purgeTransaction(it) }
            for (item in download.transactions) {
                if (store(item)) count++
            }
            count
        }
        // Un minuto de margen por si algo se estaba guardando en el servidor en ese instante.
        prefs.syncSince = OffsetDateTime.parse(download.serverTime).minusMinutes(1).toString()
        prefs.lastSyncTimestamp = System.currentTimeMillis()
        return changed
    }

    private suspend fun store(item: JSONObject): Boolean {
        val existing = transactionDao.getByServerId(item.getInt("id"))
            ?: item.stringOrNull("client_id")?.let { transactionDao.getRawTransactionById(it) }
        // Lo que está pendiente de subir lo resuelve la subida, no la descarga.
        if (existing?.pendingSync == true) return false

        val incoming = SyncMapper.transactionFromServer(item, existing)
        if (existing == null) return transactionDao.insertTransaction(incoming) != -1L
        if (existing == incoming) return false
        transactionDao.updateTransaction(incoming)
        return existing.serverUpdatedAt != null && !sameMoment(existing.serverUpdatedAt, incoming.serverUpdatedAt)
    }

    /** El servidor escribe la misma hora de dos formas («Z» y «+00:00»). */
    private fun sameMoment(a: String, b: String?): Boolean =
        b != null && OffsetDateTime.parse(a).isEqual(OffsetDateTime.parse(b))

    // ------------------------------------------------------------------ conflictos

    suspend fun resolveConflict(conflict: MobileSyncConflict, keepLocal: Boolean) = withContext(Dispatchers.IO) {
        if (keepLocal) {
            // Editado sobre la versión actual del servidor: la próxima subida la sustituye a propósito.
            transactionDao.getRawTransactionById(conflict.local.id)?.let { current ->
                transactionDao.updateTransaction(
                    current.copy(
                        serverId = conflict.server.serverId,
                        serverUpdatedAt = conflict.server.serverUpdatedAt,
                        pendingSync = true,
                        updatedAt = System.currentTimeMillis()
                    )
                )
            }
        } else {
            transactionDao.updateTransaction(conflict.server)
        }
        postpone(conflict)
    }
}

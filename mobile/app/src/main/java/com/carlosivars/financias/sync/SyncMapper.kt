package com.carlosivars.financias.sync

import com.carlosivars.financias.data.BudgetEntity
import com.carlosivars.financias.data.CategoryEntity
import com.carlosivars.financias.data.TransactionEntity
import com.carlosivars.financias.model.Transaction
import com.carlosivars.financias.model.TransactionSource
import com.carlosivars.financias.model.TransactionType
import com.carlosivars.financias.utils.AppDates
import org.json.JSONArray
import org.json.JSONObject
import kotlin.math.abs

/** `optString` convierte un null de JSON en el texto "null"; esto no. */
fun JSONObject.stringOrNull(key: String): String? =
    if (isNull(key)) null else optString(key).takeIf { it.isNotBlank() }

fun JSONObject.intOrNull(key: String): Int? = if (isNull(key)) null else optInt(key)

fun JSONArray.objects(): List<JSONObject> = List(length()) { getJSONObject(it) }

/** Traducción entre los datos del servidor y los del móvil. */
object SyncMapper {

    fun transactionFromServer(item: JSONObject, existing: TransactionEntity?): TransactionEntity {
        val serverId = item.getInt("id")
        val signed = item.getDouble("amount")
        val type = when (item.stringOrNull("type")) {
            "transfer" -> if (signed >= 0) TransactionType.TRANSFER_IN else TransactionType.TRANSFER_OUT
            else -> if (signed >= 0) TransactionType.INCOME else TransactionType.EXPENSE
        }
        val date = AppDates.normalize(item.stringOrNull("date")) ?: AppDates.today()
        val metadata = item.optJSONObject("metadata") ?: JSONObject()
        if (item.optBoolean("is_pending")) metadata.put(Transaction.NEEDS_REVIEW, "true") else metadata.remove(Transaction.NEEDS_REVIEW)

        return TransactionEntity(
            // La identidad local no cambia aunque el servidor conozca el movimiento por otro nombre.
            id = existing?.id ?: item.stringOrNull("client_id") ?: "srv_$serverId",
            description = item.stringOrNull("description") ?: "Sin concepto",
            amount = abs(signed),
            currency = "EUR",
            type = type.name,
            category = item.stringOrNull("category_name") ?: if (type.isPositive) "Otros ingresos" else "Otros gastos",
            categoryServerId = item.intOrNull("category"),
            subCategory = null,
            parentCategory = item.stringOrNull("parent_category_name"),
            date = date,
            // La hora solo se conoce si el movimiento nació en este móvil.
            timestamp = existing?.timestamp?.takeIf { AppDates.fromMillis(it) == date } ?: AppDates.toMillis(date),
            source = existing?.source ?: TransactionSource.STATEMENT.name,
            notificationHash = existing?.notificationHash ?: "server_sync_$serverId",
            rawText = existing?.rawText ?: item.stringOrNull("raw_data"),
            metadataJson = metadata.toString(),
            pendingSync = false,
            serverId = serverId,
            isDeleted = false,
            updatedAt = existing?.updatedAt ?: 0L,
            serverUpdatedAt = item.stringOrNull("updated_at")
        )
    }

    fun transactionToServer(item: TransactionEntity, categoryId: Int?): JSONObject {
        val type = TransactionType.fromName(item.type)
        val metadata = try {
            JSONObject(item.metadataJson)
        } catch (_: Exception) {
            JSONObject()
        }
        val needsReview = metadata.optString(Transaction.NEEDS_REVIEW) == "true"
        metadata.remove(Transaction.NEEDS_REVIEW)

        return JSONObject().apply {
            put("local_id", item.id)
            put("client_id", item.id)
            item.serverId?.let { put("server_id", it) }
            put("date", AppDates.normalize(item.date) ?: AppDates.fromMillis(item.timestamp))
            put("description", item.description)
            put("amount", if (type.isPositive) item.amount else -item.amount)
            put(
                "type",
                when {
                    type.isTransfer -> "transfer"
                    type == TransactionType.INCOME -> "income"
                    else -> "expense"
                }
            )
            // Sin categoría, la web lo muestra como «por revisar».
            if (categoryId != null && !needsReview) put("category_id", categoryId)
            if (metadata.length() > 0) put("metadata", metadata)
            if (!item.rawText.isNullOrBlank()) put("raw_data", item.rawText)
            item.serverUpdatedAt?.let { put("base_updated_at", it) }
        }
    }

    fun categories(items: JSONArray): List<CategoryEntity> = items.objects().map { item ->
        CategoryEntity(
            serverId = item.getInt("id"),
            name = item.getString("name"),
            parentServerId = item.intOrNull("parent_id"),
            parentName = item.stringOrNull("parent_name"),
            colorHex = item.stringOrNull("color") ?: "#cccccc",
            icon = item.stringOrNull("icon") ?: "credit_card",
            isIncome = item.optBoolean("is_income", false)
        )
    }

    fun budgets(items: JSONArray): List<BudgetEntity> = items.objects().mapNotNull { item ->
        val id = item.stringOrNull("category_id") ?: return@mapNotNull null
        val name = item.stringOrNull("category_name") ?: return@mapNotNull null
        val amount = item.optDouble("amount", 0.0)
        if (amount <= 0) null else BudgetEntity(id, name, amount, item.stringOrNull("color") ?: "#10B981")
    }
}

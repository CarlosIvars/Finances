package com.carlosivars.financias.notification

import com.carlosivars.financias.model.Transaction
import com.carlosivars.financias.model.TransactionSource
import kotlin.math.abs
import kotlin.math.max

sealed class DeduplicationResult {
    object Unique : DeduplicationResult()
    data class DuplicateOf(val existingTransactionId: String, val reason: String) : DeduplicationResult()
}

object TransactionDeduplicator {

    /** Margen para reconocer un reenvío de la misma notificación por la misma app. */
    const val SAME_APP_WINDOW_MS = 60_000L

    /** Margen entre los avisos de un mismo pago enviados por apps distintas (ej. Wallet y banco). */
    const val CROSS_APP_WINDOW_MS = 5 * 60_000L

    /** Paquetes cuyos avisos ya se han fusionado en un movimiento, separados por comas. */
    const val MERGED_PACKAGES_KEY = "merged_packages"

    private const val PACKAGE_KEY = "package"

    /**
     * Decide si la candidata es un aviso repetido de un movimiento ya registrado.
     *
     * - Misma app: solo si el texto es idéntico y llega dentro de [SAME_APP_WINDOW_MS].
     * - Apps distintas: basta importe, tipo y divisa dentro de [CROSS_APP_WINDOW_MS], aunque cada
     *   una escriba el comercio a su manera. Cada movimiento absorbe como máximo un aviso por app,
     *   de modo que dos compras iguales seguidas siguen contando como dos.
     *
     * Entre varios posibles, gana el de comercio parecido y después el más cercano en el tiempo.
     */
    fun checkDuplicate(
        candidate: Transaction,
        recentTransactions: List<Transaction>
    ): DeduplicationResult {
        val candidatePackage = candidate.metadata[PACKAGE_KEY] ?: return DeduplicationResult.Unique

        val samePayment = recentTransactions.filter { existing ->
            existing.source == TransactionSource.NOTIFICATION &&
                candidate.type == existing.type &&
                abs(candidate.amount - existing.amount) < 0.005 &&
                candidate.currency.equals(existing.currency, ignoreCase = true)
        }

        val repost = samePayment.find { existing ->
            existing.metadata[PACKAGE_KEY] == candidatePackage &&
                existing.rawNotificationText == candidate.rawNotificationText &&
                existing.metadata["raw_title"] == candidate.metadata["raw_title"] &&
                abs(candidate.timestamp - existing.timestamp) <= SAME_APP_WINDOW_MS
        }
        if (repost != null) {
            return DeduplicationResult.DuplicateOf(repost.id, "Aviso repetido por la misma app")
        }

        val match = samePayment
            .filter { existing ->
                val existingPackage = existing.metadata[PACKAGE_KEY]
                existingPackage != null &&
                    candidatePackage !in packagesOf(existing) &&
                    abs(candidate.timestamp - existing.timestamp) <= CROSS_APP_WINDOW_MS
            }
            .minWithOrNull(
                compareBy<Transaction> { !isMerchantMatch(candidate.description, it.description) }
                    .thenBy { abs(candidate.timestamp - it.timestamp) }
            )

        return if (match != null) {
            DeduplicationResult.DuplicateOf(
                match.id,
                "Mismo pago avisado por otra app ('${candidate.description}' y '${match.description}')"
            )
        } else {
            DeduplicationResult.Unique
        }
    }

    fun packagesOf(transaction: Transaction): Set<String> {
        val merged = transaction.metadata[MERGED_PACKAGES_KEY]?.split(",").orEmpty()
        return (merged + listOfNotNull(transaction.metadata[PACKAGE_KEY])).filter { it.isNotBlank() }.toSet()
    }

    /**
     * Compara dos descripciones de comercio para determinar si representan el mismo establecimiento.
     * Soporta substrings y distancia de Levenshtein normalizada.
     */
    fun isMerchantMatch(desc1: String, desc2: String): Boolean {
        val clean1 = normalizeMerchant(desc1)
        val clean2 = normalizeMerchant(desc2)

        if (clean1.isEmpty() || clean2.isEmpty()) return false

        // Coincidencia exacta
        if (clean1 == clean2) return true

        // Contención mutua (ej: "MERCADONA" dentro de "COMPRA EN MERCADONA S.A.")
        if (clean1.contains(clean2) || clean2.contains(clean1)) return true

        // Similitud Levenshtein para variaciones menores
        val distance = levenshteinDistance(clean1, clean2)
        val maxLen = max(clean1.length, clean2.length)
        val similarity = 1.0 - (distance.toDouble() / maxLen.toDouble())

        return similarity >= 0.65
    }

    private fun normalizeMerchant(raw: String): String {
        return raw.lowercase()
            .replace(Regex("""\b(pago|compra|tarjeta|tpv|en|de|s\.?a\.?|s\.?l\.?)\b"""), " ")
            .replace(Regex("""[^a-z0-9]"""), "")
            .trim()
    }

    private fun levenshteinDistance(s1: String, s2: String): Int {
        val dp = Array(s1.length + 1) { IntArray(s2.length + 1) }

        for (i in 0..s1.length) dp[i][0] = i
        for (j in 0..s2.length) dp[0][j] = j

        for (i in 1..s1.length) {
            for (j in 1..s2.length) {
                val cost = if (s1[i - 1] == s2[j - 1]) 0 else 1
                dp[i][j] = minOf(
                    dp[i - 1][j] + 1,      // eliminación
                    dp[i][j - 1] + 1,      // inserción
                    dp[i - 1][j - 1] + cost // sustitución
                )
            }
        }

        return dp[s1.length][s2.length]
    }
}


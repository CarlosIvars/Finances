package com.carlosivars.financias.notification

import com.carlosivars.financias.data.SecurePreferencesManager
import java.text.Normalizer
import java.util.Locale

/** Categoría inicial a partir de comercios conocidos. Mismos criterios que backend/api/merchants.py. */
object CategoryClassifier {

    const val OTHER_EXPENSES = "Otros gastos"
    const val OTHER_INCOME = "Otros ingresos"

    // El orden importa: "amazon prime" antes que "amazon", "uber eats" antes que "uber".
    private val EXPENSES: List<Pair<String, List<String>>> = listOf(
        "Supermercado" to listOf(
            "mercadona", "carrefour", "lidl", "dia", "eroski", "alcampo", "consum", "supercor", "aldi", "ahorramas",
            "supermercado", "supermercados", "panaderia", "fruteria", "carniceria", "pescaderia"
        ),
        "Restaurantes" to listOf(
            "glovo", "just eat", "uber eats", "burger king", "mcdonald", "mcdonalds", "mcdonald's", "kfc", "starbucks",
            "vips", "restaurante", "cafeteria", "cafe", "bar", "pizzeria", "cerveceria", "taberna"
        ),
        "Gasolina" to listOf("repsol", "cepsa", "moeve", "bp", "galp", "shell", "gasolinera", "gasolina", "gasoil"),
        "Parking" to listOf("parking", "aparcamiento"),
        "Transporte" to listOf("uber", "cabify", "bolt", "taxi", "renfe", "metro", "emt", "alsa", "peaje"),
        "Suscripciones" to listOf(
            "netflix", "spotify", "hbo", "disney", "amazon prime", "dazn", "youtube", "patreon", "playstation", "xbox"
        ),
        "Ropa" to listOf(
            "zara", "h&m", "mango", "pull&bear", "massimo dutti", "bershka", "stradivarius", "primark", "decathlon"
        ),
        "Hogar" to listOf(
            "ikea", "leroy merlin", "iberdrola", "endesa", "naturgy", "vodafone", "movistar", "orange", "digi",
            "masmovil", "alquiler", "hipoteca", "comunidad", "ferreteria", "bricomart", "obramat"
        ),
        "Salud" to listOf(
            "farmacia", "clinica", "dentista", "dental", "hospital", "optica", "gimnasio", "gym", "crossfit",
            "fisioterapia", "podologia"
        ),
        "Ocio" to listOf("cine", "cines", "cinesa", "yelmo", "teatro", "discoteca", "pub"),
        "Educación" to listOf("universidad", "academia")
    )

    private val SALARY = listOf("nomina", "nominas", "sueldo", "salario")

    fun classify(merchantOrText: String, isIncome: Boolean = false): String {
        val text = normalize(merchantOrText)
        if (isIncome) return if (SALARY.any { containsWord(text, it) }) "Nómina" else OTHER_INCOME

        return EXPENSES
            .flatMap { (category, words) -> words.map { it to category } }
            .filter { (word, _) -> containsWord(text, word) }
            // La coincidencia más larga es la más concreta.
            .maxByOrNull { (word, _) -> word.length }
            ?.second ?: OTHER_EXPENSES
    }

    /** Pregunta a Gemini solo si la persona lo activó y ninguna regla conocida encaja. */
    suspend fun classifyWithAi(
        merchantOrText: String,
        amount: Double,
        isIncome: Boolean,
        prefs: SecurePreferencesManager
    ): String {
        val known = classify(merchantOrText, isIncome)
        if (known != OTHER_EXPENSES && known != OTHER_INCOME) return known
        if (!prefs.isAiCategorizationEnabled || prefs.geminiApiKey.isBlank()) return known

        return AICategorizer.categorizeWithGemini(
            merchantOrConcept = merchantOrText,
            amount = amount,
            isIncome = isIncome,
            apiKey = prefs.geminiApiKey,
            model = prefs.geminiModel
        ) ?: known
    }

    fun normalize(text: String): String =
        Normalizer.normalize(text.lowercase(Locale.ROOT), Normalizer.Form.NFD).replace(Regex("\\p{Mn}+"), "")

    private fun containsWord(text: String, word: String): Boolean =
        Regex("(?<![a-z0-9])" + Regex.escape(word) + "(?![a-z0-9])").containsMatchIn(text)
}

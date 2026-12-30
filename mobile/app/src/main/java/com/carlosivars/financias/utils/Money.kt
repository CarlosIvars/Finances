package com.carlosivars.financias.utils

import java.util.Locale
import kotlin.math.abs

/** Única forma de leer y escribir importes en la app, con formato español. */
object Money {

    private val NUMBER = Regex("""[+-]?\d[\d.,]*""")

    /**
     * "1.234,56", "1234,56", "12.50", "1.234" y "1,234.56" se leen como los leería una persona.
     * Un único separador seguido de exactamente tres cifras son miles: no hay céntimos de tres cifras.
     */
    fun parse(raw: String?): Double? {
        val text = raw?.replace(Regex("""[\s\u00A0\u202F€]|EUR"""), "") ?: return null
        if (!NUMBER.matches(text)) return null
        val negative = text.startsWith("-")
        val digits = text.trimStart('+', '-')

        val lastDot = digits.lastIndexOf('.')
        val lastComma = digits.lastIndexOf(',')
        val decimalAt = when {
            lastDot >= 0 && lastComma >= 0 -> maxOf(lastDot, lastComma)
            lastDot < 0 && lastComma < 0 -> -1
            else -> {
                val at = maxOf(lastDot, lastComma)
                val repeated = digits.count { it == digits[at] } > 1
                val looksLikeThousands = digits.length - at - 1 == 3 && at in 1..3 && digits[0] != '0'
                if (repeated || looksLikeThousands) -1 else at
            }
        }
        val normalized = if (decimalAt < 0) {
            digits.filter(Char::isDigit)
        } else {
            digits.substring(0, decimalAt).filter(Char::isDigit) + "." + digits.substring(decimalAt + 1).filter(Char::isDigit)
        }
        val value = normalized.toDoubleOrNull() ?: return null
        return if (negative) -value else value
    }

    fun format(amount: Double, currency: String = "EUR"): String {
        val symbol = when (currency) {
            "EUR" -> "€"
            "USD" -> "$"
            "GBP" -> "£"
            else -> currency
        }
        // Evita "-0,00 €" al redondear.
        val clean = if (abs(amount) < 0.005) 0.0 else amount
        return String.format(Locale.GERMANY, "%,.2f %s", clean, symbol)
    }

    /** Para rellenar un campo de texto: sin miles y con coma. */
    fun toInput(amount: Double): String =
        if (amount % 1.0 == 0.0) amount.toLong().toString()
        else String.format(Locale.GERMANY, "%.2f", amount)
}

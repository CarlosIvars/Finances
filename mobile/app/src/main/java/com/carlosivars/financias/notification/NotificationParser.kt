package com.carlosivars.financias.notification

import com.carlosivars.financias.model.SupportedBankApp
import com.carlosivars.financias.model.Transaction
import com.carlosivars.financias.model.TransactionSource
import com.carlosivars.financias.model.TransactionType
import com.carlosivars.financias.utils.AppDates
import com.carlosivars.financias.utils.Money
import kotlin.math.abs

/**
 * Convierte la notificación de un banco en un movimiento.
 *
 * 1. Se descartan avisos que no mueven dinero: códigos, pagos rechazados, solicitudes…
 * 2. Las frases conocidas se guardan directamente.
 * 3. Si solo hay un importe y una palabra de pago, se guarda marcado como «por revisar».
 */
object NotificationParser {

    private const val AMOUNT =
        """([+-]?(?:\d{1,3}(?:\.\d{3})+(?:,\d{1,2})?|\d{1,3}(?:,\d{3})+\.\d{2}|\d+(?:[.,]\d{1,2})?))"""
    private const val CURRENCY = """(€|EUR\b|euros?\b|\$|USD\b|£|GBP\b)"""
    private const val MONEY = """(?<![\d.,])$AMOUNT\s*$CURRENCY"""
    private const val WITH_CARD = """(?:\s+con\s+(?:(?:tu|la|su)\s+)?tarjeta(?:\s+(?!en\s)\S+){0,4}?)?"""

    /** El nombre termina donde empieza otra información: tarjeta, fecha, hora o una frase nueva. */
    private const val NAME = """(.+?)(?=\s+con\s+(?:tu|la|su)\s+tarjeta|,\s*realizad[ao]\b|\s+el\s+(?:d[ií]a\s+)?\d|\s+a\s+las\s+\d|\.\s+(?:Saldo|Disponible|Consulta|Entra|Tu|Si|Tarjeta|Ver|Abre|Pulsa)\b|\.?\s*$)"""

    private class Rule(pattern: String, val type: TransactionType, val prefix: String = "", val nameFirst: Boolean = false) {
        val regex = Regex("(?i)$pattern")
    }

    private val EXPENSE_VERB = listOf(
        "has pagado", "has gastado", "has comprado por", "has realizado un pago(?: con tarjeta)? de",
        "has realizado una compra(?: con tarjeta)? de", "pago aprobado:?", "pago (?:realizado|autorizado):? de", "gasto de",
        "compra por", "(?:nueva )?compra(?: realizada)?(?: con(?: tu)? tarjeta(?: \\S+)?)?(?: de)?",
        "pago(?: con(?: tu)? tarjeta(?: \\S+)?)?(?: de)?"
    ).joinToString("|")

    private val RULES = listOf(
        Rule("has recibido un bizum de $MONEY\\s+de\\s+$NAME", TransactionType.INCOME, "Bizum de "),
        Rule("(?:has enviado|env[ií]o de) un bizum de $MONEY\\s+a\\s+$NAME", TransactionType.EXPENSE, "Bizum a "),
        Rule("(?:has recibido una transferencia|transferencia recibida)\\s+(?:de|por)\\s+$MONEY\\s+de\\s+$NAME", TransactionType.INCOME, "Transferencia de "),
        Rule("(?:has enviado una transferencia|transferencia (?:enviada|realizada))\\s+(?:de|por)\\s+$MONEY\\s+a\\s+$NAME", TransactionType.EXPENSE, "Transferencia a "),
        Rule("(?:devoluci[oó]n|reembolso|abono)\\s+(?:de|por)\\s+$MONEY\\s+(?:de|en|por)\\s+$NAME", TransactionType.INCOME, "Devolución de "),
        Rule("(?:cargo|recibo|adeudo)\\s+(?:de|por)?\\s*$MONEY\\s+(?:(?:de|en|a|por)\\s+)?$NAME", TransactionType.EXPENSE),
        Rule("(?:recibo|adeudo) de (.+?) (?:de|por)(?: importe de)? $MONEY", TransactionType.EXPENSE, nameFirst = true),
        Rule("(?:$EXPENSE_VERB)\\s+$MONEY$WITH_CARD\\s+(?:en|a)\\s+$NAME", TransactionType.EXPENSE)
    )

    // «💳 Nueva compra de 1,00 EUR EL SUPER DE LOS PASTOR, ES, realizada el 21/SEP a las 13:16 h.»
    private val SABADELL_PURCHASE = Regex(
        "(?i)(?:$EXPENSE_VERB)\\s+$MONEY\\s+(.+?),\\s*(?:[A-Z]{2},)?\\s*realizada\\s+el\\s+(.+?)\\s+a\\s+las\\s+([\\d:]+)"
    )

    // Google Wallet: título = comercio, texto = «0,60 € con MASTERCARD ••8016»
    private val WALLET_CARD = Regex("(?i)^$MONEY\\s+con\\s+(.+)$")
    private val WALLET_AT = Regex("(?i)^$MONEY\\s+en\\s+$NAME")
    private val WALLET_MERCHANT_FIRST = Regex("(?i)^(?:pago realizado:?\\s*)?(.+?)\\s+$MONEY\\.?$")

    private val SALARY = Regex("(?i)\\bn[oó]mina\\b")
    private val ANY_MONEY = Regex("(?i)$MONEY")
    private val ANY_MONEY_SYMBOL_FIRST = Regex("(?i)(€|\\\$|£)\\s*$AMOUNT")

    /** Nunca mueven dinero, aunque lleven un importe y un comercio. */
    private val NEVER = Regex(
        "(?i)\\b(?:financia|aplaza|fracciona) (?:tu|esta|la) |rechazad[ao]|denegad[ao]|declinad[ao]|declined|fallid[ao]|no se ha podido|no hemos podido|saldo insuficiente|" +
            "fondos insuficientes|cancelad[ao]|(?:tu|un|este) c[oó]digo\\b|c[oó]digo (?:de|es|sms|otp)|clave de|\\botp\\b|" +
            "para (?:autorizar|confirmar)|(?:autoriza|confirma|firma) (?:la|el|tu|esta|este) |" +
            "te (?:ha )?(?:solicita|pide)(?:do)?|solicitud de|se (?:te )?(?:cargar|cobrar|abonar)[aá](?!\\p{L})|pr[oó]xim[oa] (?:recibo|cargo|pago|cuota)"
    )

    /** Con estas palabras un importe suelto no es un movimiento. */
    private val NOT_A_MOVEMENT = Regex(
        "(?i)pr[eé]stamo|cr[eé]dito preconcedido|financia|hipoteca|oferta|promoci[oó]n|descuento|sorteo|consigue|gana |" +
            "ahorra |l[ií]mite|puedes |hasta $MONEY|desde $MONEY|aplaza"
    )
    private val MOVEMENT_INCOME = Regex(
        "(?i)recibid[oa]|\\bingreso\\b|\\babono|n[oó]mina|devoluci[oó]n|reembolso|a tu favor|received|refund"
    )
    private val MOVEMENT_EXPENSE = Regex(
        "(?i)\\bpag(?:o|ado|aste)\\b|\\bcompra|\\bcargo\\b|\\brecibo\\b|adeudo|gastad[oa]|\\bgasto\\b|enviad[oa]|retirad[oa]|" +
            "\\breintegro\\b|transferencia|domiciliaci[oó]n|\\bpaid\\b|purchase|\\bspent\\b"
    )
    private val BALANCE = Regex("(?i)\\bsaldo\\b.*|\\bdisponible:?\\s.*")
    private val LOOSE_NAME = Regex("(?i)\\b(?:en|a|de)\\s+(?!tu\\b|su\\b|la tarjeta)([\\p{L}][\\p{L}\\d .&'’_-]{1,40}?)(?=\\s+(?:con|el|por|ref|tarjeta)\\b|[.,;:]|$)")

    fun parse(packageName: String, title: String, text: String, postTime: Long): Transaction? {
        val body = text.replace(Regex("\\s+"), " ").trim()
        val heading = title.replace(Regex("\\s+"), " ").trim()
        if (body.isEmpty() && heading.isEmpty()) return null
        if (NEVER.containsMatchIn("$heading. $body")) return null

        val builder = Builder(packageName, heading, body, postTime)
        val isWallet = packageName.contains("wallet", ignoreCase = true) || packageName == "com.google.android.gms"

        WALLET_CARD.find(body)?.let { m ->
            builder.metadata["card"] = m.groupValues[3].trim()
            return builder.build(m.groupValues[1], m.groupValues[2], heading.ifBlank { "Compra con Google Wallet" }, TransactionType.EXPENSE)
        }

        SABADELL_PURCHASE.find(body)?.let { m ->
            val (amount, currency, merchant, day, hour) = m.destructured
            builder.metadata["original_date"] = "$day a las $hour h"
            builder.metadata["operation_time"] = "$day $hour"
            return builder.build(amount, currency, merchant, TransactionType.EXPENSE)
        }

        for (rule in RULES) {
            val m = rule.regex.find(body) ?: continue
            val (amount, currency, name) = if (rule.nameFirst) {
                Triple(m.groupValues[2], m.groupValues[3], m.groupValues[1])
            } else {
                Triple(m.groupValues[1], m.groupValues[2], m.groupValues[3])
            }
            return builder.build(amount, currency, name, rule.type, rule.prefix)
        }

        if (SALARY.containsMatchIn("$heading $body")) {
            ANY_MONEY.find(body)?.let { m ->
                return builder.build(m.groupValues[1], m.groupValues[2], "Nómina", TransactionType.INCOME)
            }
        }

        if (isWallet) {
            WALLET_AT.find(body)?.let { m ->
                return builder.build(m.groupValues[1], m.groupValues[2], m.groupValues[3], TransactionType.EXPENSE)
            }
            WALLET_MERCHANT_FIRST.find(body)?.let { m ->
                return builder.build(m.groupValues[2], m.groupValues[3], m.groupValues[1], TransactionType.EXPENSE)
            }
        }

        return parseUncertain(builder, heading, body)
    }

    /** Importe y palabra de pago en una frase desconocida: se guarda, pero se pide confirmarlo. */
    private fun parseUncertain(builder: Builder, heading: String, body: String): Transaction? {
        val withoutBalance = BALANCE.replace(body, "")
        val everything = "$heading. $withoutBalance"
        if (NOT_A_MOVEMENT.containsMatchIn(everything)) return null

        val isIncome = MOVEMENT_INCOME.containsMatchIn(everything)
        if (!isIncome && !MOVEMENT_EXPENSE.containsMatchIn(everything)) return null

        val (amount, currency) = ANY_MONEY.find(withoutBalance)?.let { it.groupValues[1] to it.groupValues[2] }
            ?: ANY_MONEY_SYMBOL_FIRST.find(withoutBalance)?.let { it.groupValues[2] to it.groupValues[1] }
            ?: ANY_MONEY.find(heading)?.let { it.groupValues[1] to it.groupValues[2] }
            ?: return null

        val bank = detectBankName(builder.packageName)
        val name = LOOSE_NAME.find(ANY_MONEY.replace(withoutBalance, " "))?.groupValues?.get(1)?.trim()
            ?: heading.takeIf { it.isNotBlank() && !bank.contains(it, ignoreCase = true) }
            ?: if (isIncome) "Ingreso detectado" else "Gasto detectado"

        builder.metadata["universal_detected"] = "true"
        builder.metadata[Transaction.NEEDS_REVIEW] = "true"
        return builder.build(amount, currency, name, if (isIncome) TransactionType.INCOME else TransactionType.EXPENSE)
    }

    private class Builder(val packageName: String, val heading: String, val body: String, val postTime: Long) {
        val metadata = mutableMapOf(
            "package" to packageName,
            "raw_title" to heading,
            "raw_text" to body,
            "source" to detectBankName(packageName)
        )

        fun build(rawAmount: String, rawCurrency: String, rawName: String, type: TransactionType, prefix: String = ""): Transaction? {
            val amount = Money.parse(rawAmount)?.let { abs(it) }?.takeIf { it > 0 } ?: return null
            val currency = normalizeCurrency(rawCurrency)
            val name = rawName.trim().trimEnd('.', ',', ' ').replace(Regex(",\\s*[A-Z]{2}$"), "").ifBlank { "Movimiento" }
            metadata["merchant"] = name
            if (currency != "EUR") metadata[Transaction.NEEDS_REVIEW] = "true"

            return Transaction(
                id = "tx_${postTime}_${abs((heading + body).hashCode().toLong())}",
                description = prefix + name,
                amount = amount,
                currency = currency,
                type = type,
                category = CategoryClassifier.classify(name, isIncome = type == TransactionType.INCOME),
                date = AppDates.fromMillis(postTime),
                timestamp = postTime,
                source = TransactionSource.NOTIFICATION,
                rawNotificationText = body,
                metadata = metadata.toMap()
            )
        }
    }

    fun detectBankName(pkg: String): String {
        val supported = SupportedBankApp.findByPackage(pkg)
        if (supported != null) return supported.name

        return when {
            pkg.contains("wallet", ignoreCase = true) -> "Google Wallet"
            pkg.contains("sabadell", ignoreCase = true) || pkg.contains("inverline", ignoreCase = true) -> "Banco Sabadell"
            pkg.contains("bbva", ignoreCase = true) -> "BBVA España"
            pkg.contains("santander", ignoreCase = true) -> "Banco Santander"
            pkg.contains("caixabank", ignoreCase = true) || pkg.contains("imagin", ignoreCase = true) -> "CaixaBank & Imagin"
            pkg.contains("revolut", ignoreCase = true) -> "Revolut"
            pkg.contains("n26", ignoreCase = true) || pkg.contains("number26", ignoreCase = true) -> "N26"
            pkg.contains("openbank", ignoreCase = true) -> "Openbank"
            pkg.contains("com.ing.", ignoreCase = true) || pkg.contains("ingdirect", ignoreCase = true) -> "ING España"
            pkg.contains("bankinter", ignoreCase = true) -> "Bankinter"
            pkg.contains("unicaja", ignoreCase = true) -> "Unicaja Banco"
            pkg.contains("kutxa", ignoreCase = true) || pkg.contains("cajasur", ignoreCase = true) -> "Kutxabank"
            pkg.contains("abanca", ignoreCase = true) -> "Abanca"
            pkg.contains("ibercaja", ignoreCase = true) -> "Ibercaja"
            pkg.contains("paypal", ignoreCase = true) -> "PayPal"
            pkg.contains("wise", ignoreCase = true) || pkg.contains("transferwise", ignoreCase = true) -> "Wise"
            pkg.contains("traderepublic", ignoreCase = true) -> "Trade Republic"
            pkg.contains("myinvestor", ignoreCase = true) -> "MyInvestor"
            pkg.contains("cajamar", ignoreCase = true) -> "Cajamar"
            pkg.contains("financias", ignoreCase = true) -> "FinancIAs (pruebas)"
            else -> "Otra aplicación"
        }
    }

    private fun normalizeCurrency(raw: String): String = when (raw.trim().uppercase()) {
        "$", "USD" -> "USD"
        "£", "GBP" -> "GBP"
        else -> "EUR"
    }
}

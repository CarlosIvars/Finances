package com.carlosivars.financias.utils

import java.time.Instant
import java.time.LocalDate
import java.time.LocalTime
import java.time.YearMonth
import java.time.ZoneId
import java.time.ZoneOffset
import java.time.format.DateTimeFormatter
import java.util.Locale

/** Las fechas de los movimientos se guardan siempre como yyyy-MM-dd, igual que en el servidor. */
object AppDates {

    private val SPANISH = Locale("es", "ES")
    private val DAY = DateTimeFormatter.ofPattern("d MMM yyyy", SPANISH)
    private val MONTH = DateTimeFormatter.ofPattern("MMMM yyyy", SPANISH)
    private val OLD_FORMAT = Regex("""^(\d{2})/(\d{2})/(\d{4}).*""")

    fun today(): String = LocalDate.now().toString()

    fun fromMillis(millis: Long): String =
        Instant.ofEpochMilli(millis).atZone(ZoneId.systemDefault()).toLocalDate().toString()

    fun parse(raw: String?): LocalDate? {
        if (raw.isNullOrBlank()) return null
        val iso = OLD_FORMAT.replace(raw.trim(), "$3-$2-$1").take(10)
        return try {
            LocalDate.parse(iso)
        } catch (_: Exception) {
            null
        }
    }

    fun normalize(raw: String?): String? = parse(raw)?.toString()

    /** Mediodía local: el día no cambia al convertirlo a otra zona horaria cercana. */
    fun toMillis(iso: String): Long =
        (parse(iso) ?: LocalDate.now()).atTime(LocalTime.NOON).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()

    /** El selector de fecha de Material trabaja en UTC. */
    fun toPickerMillis(iso: String): Long =
        (parse(iso) ?: LocalDate.now()).atStartOfDay(ZoneOffset.UTC).toInstant().toEpochMilli()

    fun fromPickerMillis(millis: Long): String =
        Instant.ofEpochMilli(millis).atZone(ZoneOffset.UTC).toLocalDate().toString()

    fun display(raw: String): String {
        val day = parse(raw) ?: return raw
        return when (day) {
            LocalDate.now() -> "Hoy"
            LocalDate.now().minusDays(1) -> "Ayer"
            else -> DAY.format(day)
        }
    }

    fun displayMonth(month: YearMonth): String =
        MONTH.format(month).replaceFirstChar { it.titlecase(SPANISH) }

    fun monthOf(raw: String): YearMonth? = parse(raw)?.let { YearMonth.from(it) }
}

package com.carlosivars.financias

import com.carlosivars.financias.utils.AppDates
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.YearMonth

class AppDatesTest {

    @Test
    fun `acepta el formato nuevo y el antiguo`() {
        assertEquals("2026-03-15", AppDates.normalize("2026-03-15"))
        assertEquals("2026-03-15", AppDates.normalize("2026-03-15T10:00:00Z"))
        assertEquals("2026-03-15", AppDates.normalize("15/03/2026 21:40"))
        assertNull(AppDates.normalize("ayer"))
        assertNull(AppDates.normalize(null))
    }

    @Test
    fun `el dia no cambia al ir y volver`() {
        assertEquals("2026-03-29", AppDates.fromMillis(AppDates.toMillis("2026-03-29")))
        assertEquals("2026-10-25", AppDates.fromPickerMillis(AppDates.toPickerMillis("2026-10-25")))
    }

    @Test
    fun `se muestran en español`() {
        assertEquals("Hoy", AppDates.display(AppDates.today()))
        assertEquals("Marzo 2026", AppDates.displayMonth(YearMonth.of(2026, 3)))
    }
}

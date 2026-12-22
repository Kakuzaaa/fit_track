package com.example.fitnesstracker.util

import java.time.LocalDate
import java.time.LocalDateTime
import java.util.Locale
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotNull
import org.junit.Assert.assertNull
import org.junit.Test

class DateFormatsTest {

    @Test
    fun dateTime_roundTripUnderArabicLocaleUsesAsciiDigits() {
        val previous = Locale.getDefault()
        try {
            Locale.setDefault(Locale.forLanguageTag("ar-EG"))
            val dateTime = LocalDateTime.of(2026, 11, 18, 10, 30)
            val formatted = DateFormats.formatDateTime(dateTime)
            assertEquals("2026-11-18 10:30", formatted)
            assertEquals(dateTime, DateFormats.parseDateTimeOrNull(formatted))
        } finally {
            Locale.setDefault(previous)
        }
    }

    @Test
    fun dateTime_roundTripUnderThaiLocale() {
        val previous = Locale.getDefault()
        try {
            Locale.setDefault(Locale.forLanguageTag("th-TH"))
            val dateTime = LocalDateTime.of(2026, 1, 5, 7, 5)
            val formatted = DateFormats.formatDateTime(dateTime)
            assertEquals("2026-01-05 07:05", formatted)
            assertEquals(dateTime, DateFormats.parseDateTimeOrNull(formatted))
        } finally {
            Locale.setDefault(previous)
        }
    }

    @Test
    fun parseDateTime_rejectsInvalidCalendarDates() {
        // 31 февраля не должно молча превращаться в 28 февраля.
        assertNull(DateFormats.parseDateTimeOrNull("2026-02-31 10:00"))
        assertNull(DateFormats.parseDateTimeOrNull("2026-13-01 10:00"))
        assertNull(DateFormats.parseDateTimeOrNull("not a date"))
        assertNull(DateFormats.parseDateTimeOrNull(""))
        assertNotNull(DateFormats.parseDateTimeOrNull("2026-02-28 23:59"))
    }

    @Test
    fun parseDate_isoStrict() {
        assertEquals(LocalDate.of(2026, 11, 18), DateFormats.parseDateOrNull("2026-11-18"))
        assertNull(DateFormats.parseDateOrNull("2026-02-30"))
        assertNull(DateFormats.parseDateOrNull("18.11.2026"))
        assertEquals("2026-11-18", DateFormats.formatDate(LocalDate.of(2026, 11, 18)))
    }
}

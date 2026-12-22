package com.example.fitnesstracker.util

import java.time.Instant
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.time.format.ResolverStyle
import java.util.Locale

/**
 * Локально-независимые форматы для экспорта/импорта.
 * Явно используется Locale.ROOT, чтобы даты не зависели от цифровой системы
 * и календаря локали устройства (ar, fa, th и т.п.).
 */
object DateFormats {

    private val dateTimeFormatter: DateTimeFormatter =
        DateTimeFormatter.ofPattern("uuuu-MM-dd HH:mm", Locale.ROOT)
            .withResolverStyle(ResolverStyle.STRICT)

    private val csvDateFormatter: DateTimeFormatter =
        DateTimeFormatter.ofPattern("dd.MM.yyyy", Locale.ROOT)

    private val csvTimeFormatter: DateTimeFormatter =
        DateTimeFormatter.ofPattern("HH:mm", Locale.ROOT)

    fun formatDateTime(dateTime: LocalDateTime): String = dateTime.format(dateTimeFormatter)

    /** Строгий разбор «yyyy-MM-dd HH:mm»; некорректные даты (например, 31 февраля) дают null. */
    fun parseDateTimeOrNull(text: String): LocalDateTime? {
        val value = text.trim()
        if (value.isEmpty()) return null
        return runCatching { LocalDateTime.parse(value, dateTimeFormatter) }.getOrNull()
    }

    fun formatDate(date: LocalDate): String = date.toString()

    /** Строгий разбор ISO-даты «yyyy-MM-dd». */
    fun parseDateOrNull(text: String): LocalDate? {
        val value = text.trim()
        if (value.isEmpty()) return null
        return runCatching { LocalDate.parse(value, DateTimeFormatter.ISO_LOCAL_DATE) }.getOrNull()
    }

    fun csvDate(date: LocalDate): String = date.format(csvDateFormatter)

    fun csvTime(timestamp: Long, zone: ZoneId): String =
        Instant.ofEpochMilli(timestamp).atZone(zone).format(csvTimeFormatter)
}

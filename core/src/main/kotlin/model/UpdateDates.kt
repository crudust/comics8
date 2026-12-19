package com.comics8.core.model

import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.time.format.DateTimeFormatter
import java.util.concurrent.ConcurrentHashMap

/**
 * Listing pages expose MM.DD while episode pages expose YY.MM.DD.
 * String comparison of those formats is wrong ("26.08.16" < "08.17" is false).
 */
object UpdateDates {
    private val formatterCache = ConcurrentHashMap<String, DateTimeFormatter>()

    fun parseScore(dateStr: String?, today: LocalDate = LocalDate.now()): Long {
        if (dateStr.isNullOrBlank()) return 0L
        var start = 0
        var end = dateStr.length
        while (start < end && dateStr[start].isWhitespace()) start++
        while (end > start && dateStr[end - 1].isWhitespace()) end--
        if (start >= end) return 0L

        val firstDot = dateStr.indexOf('.', start)
        if (firstDot <= start || firstDot >= end - 1) return 0L
        val secondDot = dateStr.indexOf('.', firstDot + 1)

        return if (secondDot < 0 || secondDot >= end) {
            val mm = parsePositiveInt(dateStr, start, firstDot) ?: return 0L
            val dd = parsePositiveInt(dateStr, firstDot + 1, end) ?: return 0L
            val year = inferTwoDigitYear(mm, dd, today)
            (year * 10000L) + (mm * 100L) + dd
        } else {
            // Reject 4+ dot-separated segments.
            if (dateStr.indexOf('.', secondDot + 1) in (secondDot + 1) until end) return 0L
            val yy = parsePositiveInt(dateStr, start, firstDot) ?: return 0L
            val mm = parsePositiveInt(dateStr, firstDot + 1, secondDot) ?: return 0L
            val dd = parsePositiveInt(dateStr, secondDot + 1, end) ?: return 0L
            (yy * 10000L) + (mm * 100L) + dd
        }
    }

    private fun parsePositiveInt(s: String, start: Int, end: Int): Int? {
        if (start >= end) return null
        var value = 0
        var i = start
        val negative = s[i] == '-'
        if (negative) {
            i++
            if (i >= end) return null
        }
        while (i < end) {
            val d = s[i] - '0'
            if (d !in 0..9) return null
            value = value * 10 + d
            i++
        }
        return if (negative) -value else value
    }

    fun shouldReplace(current: String?, incoming: String?, today: LocalDate = LocalDate.now()): Boolean {
        if (incoming.isNullOrBlank()) return false
        if (current.isNullOrBlank()) return true
        return parseScore(incoming, today) >= parseScore(current, today)
    }

    fun toListingDate(dateStr: String?): String? {
        if (dateStr.isNullOrBlank()) return null
        val trimmed = dateStr.trim()
        val firstDot = trimmed.indexOf('.')
        if (firstDot <= 0) return trimmed
        val secondDot = trimmed.indexOf('.', firstDot + 1)
        return if (secondDot < 0) {
            val mm = parsePositiveInt(trimmed, 0, firstDot) ?: return trimmed
            val dd = parsePositiveInt(trimmed, firstDot + 1, trimmed.length) ?: return trimmed
            formatMd(mm, dd)
        } else {
            if (trimmed.indexOf('.', secondDot + 1) >= 0) return trimmed
            val mm = parsePositiveInt(trimmed, firstDot + 1, secondDot) ?: return trimmed
            val dd = parsePositiveInt(trimmed, secondDot + 1, trimmed.length) ?: return trimmed
            formatMd(mm, dd)
        }
    }

    private fun inferTwoDigitYear(month: Int, day: Int, today: LocalDate): Int {
        val thisYear = today.year
        val candidate = runCatching { LocalDate.of(thisYear, month, day) }.getOrNull()
            ?: return thisYear % 100
        val year = if (candidate.isAfter(today.plusDays(1))) thisYear - 1 else thisYear
        return year % 100
    }

    private fun formatMd(month: Int, day: Int): String =
        "%02d.%02d".format(month, day)

    fun formatEpoch(millis: Long, pattern: String = "yy.MM.dd"): String {
        val formatter = formatterCache.computeIfAbsent(pattern) { DateTimeFormatter.ofPattern(it) }
        return Instant.ofEpochMilli(millis).atZone(ZoneId.systemDefault()).format(formatter)
    }
}

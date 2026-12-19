package com.comics8.core.model

import com.comics8.core.source.local.NaturalSort
import java.time.LocalDate

enum class EpisodeSortOrder(val key: String) {
    DEFAULT("default"),
    NAME_ASC("name_asc"),
    NAME_DESC("name_desc"),
    DATE_DESC("date_desc"),
    DATE_ASC("date_asc");

    val isAscending: Boolean
        get() = this == NAME_ASC || this == DATE_ASC

    companion object {
        fun fromKey(key: String?): EpisodeSortOrder =
            entries.firstOrNull { it.key == key } ?: DEFAULT
    }
}

fun List<EpisodeItem>.sortedWithOrder(order: EpisodeSortOrder): List<EpisodeItem> = when (order) {
    EpisodeSortOrder.DEFAULT -> this
    EpisodeSortOrder.NAME_ASC -> sortedWith(compareBy(NaturalSort) { it.title })
    EpisodeSortOrder.NAME_DESC -> sortedWith(compareByDescending(NaturalSort) { it.title })
    EpisodeSortOrder.DATE_DESC -> {
        val today = LocalDate.now()
        map { it to (it.mtime ?: UpdateDates.parseScore(it.date, today).takeIf { s -> s > 0L } ?: 0L) }
            .sortedWith(
                compareByDescending<Pair<EpisodeItem, Long>> { it.second }
                    .thenByDescending(NaturalSort) { it.first.title },
            )
            .map { it.first }
    }
    EpisodeSortOrder.DATE_ASC -> {
        val today = LocalDate.now()
        map { it to (it.mtime ?: UpdateDates.parseScore(it.date, today).takeIf { s -> s > 0L } ?: Long.MAX_VALUE) }
            .sortedWith(
                compareBy<Pair<EpisodeItem, Long>> { it.second }
                    .thenBy(NaturalSort) { it.first.title },
            )
            .map { it.first }
    }
}

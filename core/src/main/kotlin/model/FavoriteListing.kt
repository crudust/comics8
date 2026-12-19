package com.comics8.core.model

import java.time.LocalDate

object FavoriteListing {
    /**
     * Orders favorites by update date score descending,
     * maintaining stable local order (savedAt DESC) for identical dates.
     */
    fun assemble(localFavorites: List<ToonItem>): List<ToonItem> {
        if (localFavorites.isEmpty()) return emptyList()
        val today = LocalDate.now()
        return localFavorites
            .map { it to UpdateDates.parseScore(it.updatedAt, today) }
            .sortedByDescending { it.second }
            .map { it.first.copy(isFavorite = true) }
    }
}

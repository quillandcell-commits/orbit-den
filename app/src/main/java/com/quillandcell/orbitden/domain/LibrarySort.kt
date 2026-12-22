package com.quillandcell.orbitden.domain

/** How the library is ordered. Names are stored: keep them stable. */
enum class LibrarySort(val label: String) {
    TITLE("A–Z"), RECENTLY_PLAYED("Recently played"), MOST_PLAYED("Most played"), RECENTLY_ADDED("Recently added");

    data class Facts(val title: String, val favorite: Boolean, val lastPlayedAt: Long?, val playTimeSec: Long, val addedAt: Long)

    /** A–Z shows favourites first; the other orders follow their numbers only. Ties are A–Z. */
    fun comparator(): Comparator<Facts> {
        val az = compareBy(String.CASE_INSENSITIVE_ORDER, Facts::title)
        return when (this) {
            TITLE -> compareByDescending(Facts::favorite).then(az)
            RECENTLY_PLAYED -> compareByDescending<Facts> { it.lastPlayedAt ?: 0L }.then(az)
            MOST_PLAYED -> compareByDescending(Facts::playTimeSec).then(az)
            RECENTLY_ADDED -> compareByDescending(Facts::addedAt).then(az)
        }
    }

    companion object {
        fun of(name: String?) = entries.firstOrNull { it.name == name } ?: TITLE

        /** Every typed word must be in the title, in any order; accents and capitals don't matter. */
        fun matches(title: String, query: String): Boolean {
            val t = fold(title)
            return fold(query).split(' ').filter { it.isNotEmpty() }.all { it in t }
        }

        private fun fold(s: String) = java.text.Normalizer.normalize(s.lowercase(), java.text.Normalizer.Form.NFD)
            .filter { Character.getType(it) != Character.NON_SPACING_MARK.toInt() }
    }
}

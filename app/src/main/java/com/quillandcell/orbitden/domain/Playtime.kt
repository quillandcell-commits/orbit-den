package com.quillandcell.orbitden.domain

object Playtime {
    /** "3 h 05 m", "12 m", "< 1 m", or "" for never played. */
    fun format(seconds: Long): String = when {
        seconds <= 0 -> ""
        seconds < 60 -> "< 1 m"
        seconds < 3600 -> "${seconds / 60} m"
        else -> "${seconds / 3600} h %02d m".format((seconds % 3600) / 60)
    }
}

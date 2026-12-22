package com.quillandcell.orbitden.domain

/** Which disc has to be in the drive before a save state is loaded. */
object StateDisc {
    /**
     * @param saved the state's disc (1-based), [current] the disc in the drive (0-based)
     * @return the disc to insert (0-based), or null when nothing needs to change: it is already in, or
     *         the game no longer has that many discs (then the state is loaded with what is there).
     */
    fun toInsert(saved: Int, current: Int, count: Int): Int? = (saved - 1).takeIf { it in 0 until count && it != current }
}

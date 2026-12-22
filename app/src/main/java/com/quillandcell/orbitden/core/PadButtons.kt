package com.quillandcell.orbitden.core

/**
 * The console's six-button pad. Bit positions are libretro's RETRO_DEVICE_ID_JOYPAD_* as the
 * core maps them (B=A, A=B, L=C, Y=X, X=Y, R=Z, L2=L, R2=R). SELECT doesn't exist on the
 * console: it is only our hotkey button and never reaches a game.
 */
object PadButtons {
    const val A = 1 shl 0
    const val X = 1 shl 1
    const val SELECT = 1 shl 2
    const val START = 1 shl 3
    const val UP = 1 shl 4
    const val DOWN = 1 shl 5
    const val LEFT = 1 shl 6
    const val RIGHT = 1 shl 7
    const val B = 1 shl 8
    const val Y = 1 shl 9
    const val C = 1 shl 10
    const val Z = 1 shl 11
    const val L = 1 shl 12
    const val R = 1 shl 13
    const val DPAD = UP or DOWN or LEFT or RIGHT
}

package com.quillandcell.orbitden.core

import android.content.Context
import java.io.File

/** App-private directories the core reads/writes. Nothing here is user-visible storage. */
class CorePaths(context: Context) {
    val system: File = File(context.filesDir, "system").apply { mkdirs() }     // imported BIOS
    val saves: File = File(context.filesDir, "saves").apply { mkdirs() }       // backup memory (in-game saves)
    /** The core maps this file into memory: in-game saves are on disk the moment a game writes them. */
    val backupMemory: File get() = File(saves, "yabasanshiro/backup.bin")
    /** The player's own ROM cartridge dump, for the two games that need one. */
    val romCart: File get() = File(system, "cart_rom.bin")
    val states: File = File(context.filesDir, "states").apply { mkdirs() }     // save states + thumbs
    val cache: File = File(context.cacheDir, "core").apply { mkdirs() }
    val playlists: File = File(context.cacheDir, "playlists").apply { mkdirs() }  // generated multi-disc .m3u
}

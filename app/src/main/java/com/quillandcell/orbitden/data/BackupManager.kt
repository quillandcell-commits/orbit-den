package com.quillandcell.orbitden.data

import android.content.Context
import android.net.Uri
import com.quillandcell.orbitden.core.CorePaths
import com.quillandcell.orbitden.domain.BackupFormat
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.io.File
import java.util.zip.Deflater
import java.util.zip.ZipEntry
import java.util.zip.ZipOutputStream

/**
 * Whole-app backup of the player's progress: in-game saves and every save state (with
 * thumbnails), in one .zip they keep wherever they like (SAF). Restore merges the in-game saves
 * and replaces matching states, keeping the previous memory as .bak. Settings are included; library folders and the BIOS are not
 *: folders are device-specific grants, and the BIOS is the user's own file.
 */
class BackupManager(
    context: Context,
    private val paths: CorePaths,
    private val saveStates: SaveStateRepository,
    private val library: LibraryRepository,
    private val cheats: CheatRepository,
    private val inGameSaves: InGameSaves,
    private val settings: SettingsBackup,
) {
    private val app = context.applicationContext
    private val resolver = app.contentResolver

    data class Summary(val cards: Int, val states: Int, val skipped: Int = 0, val waitingForGames: Int = 0, val cheats: Int = 0)

    fun backupName(): String =
        "Orbit Den backup " + java.text.SimpleDateFormat("yyyy-MM-dd", java.util.Locale.US).format(java.util.Date()) + ".zip"

    suspend fun backup(dest: Uri): Result<Summary> = withContext(Dispatchers.IO) {
        runCatching {
            val cards = File(paths.saves, "yabasanshiro").listFiles { f -> f.isFile && f.length() > 0 }
                .orEmpty().filter { BackupFormat.classify("saves/${it.name}") != null }.sortedBy { it.name }
            val rows = saveStates.all().associateBy { File(it.statePath).absolutePath }
            val stateDirs = paths.states.listFiles { f -> f.isDirectory }.orEmpty().sortedBy { it.name }
            val stateFiles = stateDirs.flatMap { d ->
                d.listFiles { f -> f.isFile && BackupFormat.classify("states/${d.name}/${f.name}") != null }.orEmpty()
                    .sortedBy { it.name }.map { d to it }
            }
            val stateCount = stateFiles.count { it.second.name.endsWith(".state") }
            val cheatTsv = cheats.exportTsv()
            val cheatCount = cheatTsv.lineSequence().count { it.isNotBlank() }
            require(cards.isNotEmpty() || stateCount > 0 || cheatCount > 0) { "Nothing to back up yet — play a game and save first." }

            val version = runCatching { app.packageManager.getPackageInfo(app.packageName, 0).versionName }.getOrNull() ?: ""
            resolver.openOutputStream(dest, "wt")?.use { raw ->
                ZipOutputStream(raw.buffered()).use { zip ->
                    zip.setLevel(Deflater.BEST_SPEED)   // states are big; speed beats a few % of size
                    fun put(name: String, file: File) {
                        zip.putNextEntry(ZipEntry(name).apply { time = file.lastModified() })
                        file.inputStream().use { it.copyTo(zip) }
                        zip.closeEntry()
                    }
                    zip.putNextEntry(ZipEntry(BackupFormat.MANIFEST))
                    zip.write(BackupFormat.manifestText(version, System.currentTimeMillis(), cards.size, stateCount).toByteArray())
                    zip.closeEntry()
                    for (c in cards) put("saves/${c.name}", c)
                    val tsv = settings.export(library.allGames().map { it.id to it.groupKey })
                    zip.putNextEntry(ZipEntry(BackupFormat.SETTINGS))
                    zip.write(tsv.toByteArray())
                    zip.closeEntry()
                    if (cheatCount > 0) {
                        zip.putNextEntry(ZipEntry(BackupFormat.CHEATS))
                        zip.write(cheatTsv.toByteArray())
                        zip.closeEntry()
                    }
                    for ((d, f) in stateFiles) {
                        put("states/${d.name}/${f.name}", f)
                        // States saved before .meta files existed: describe them from Room.
                        if (f.name.endsWith(".state") && !File(d, f.name.removeSuffix(".state") + ".meta").exists()) {
                            rows[f.absolutePath]?.let { r ->
                                zip.putNextEntry(ZipEntry("states/${d.name}/${f.name.removeSuffix(".state")}.meta"))
                                zip.write(StateMeta(r.discNumber, r.coreVersion, r.createdAt).toText().toByteArray())
                                zip.closeEntry()
                            }
                        }
                    }
                }
            } ?: error("Couldn't write there.")
            Summary(cards.size, stateCount, cheats = cheatCount)
        }
    }

    suspend fun restore(src: Uri): Result<Summary> = withContext(Dispatchers.IO) {
        val staging = File(app.cacheDir, "restore-${System.currentTimeMillis()}")
        try {
            runCatching {
                val x = resolver.openInputStream(src)?.use { BackupFormat.extract(it, staging) }
                    ?: error("Couldn't read that file.")
                require(paths.saves.usableSpace > x.bytes + 16L * 1024 * 1024) { "Not enough free space to restore this backup." }

                var cards = 0
                var states = 0
                var cheatCount = 0
                var skipped = x.skipped
                val touchedDirs = HashSet<String>()
                for ((name, file) in x.files) {
                    when (BackupFormat.classify(name)) {
                        BackupFormat.Kind.CARD -> {
                            if (file.name == "backup.bin") {
                                // merged save by save: newer games on this phone keep their own saves
                                if (runCatching { inGameSaves.restore(file) }.isFailure) { skipped++; continue }
                            } else {
                                val target = File(File(paths.saves, "yabasanshiro").apply { mkdirs() }, file.name)
                                if (target.exists()) target.copyTo(File(target.path + ".bak"), overwrite = true)
                                writeAtomically(target) { file.copyTo(it, overwrite = true) }
                            }
                            cards++
                        }
                        BackupFormat.Kind.STATE, BackupFormat.Kind.THUMB, BackupFormat.Kind.META -> {
                            val dirName = name.split('/')[1]
                            val target = File(File(paths.states, dirName).apply { mkdirs() }, file.name)
                            writeAtomically(target) { file.copyTo(it, overwrite = true) }
                            if (file.name.endsWith(".state")) states++
                            touchedDirs += dirName
                        }
                        BackupFormat.Kind.SETTINGS -> settings.import(file.readText(), library.allGames().map { it.id to it.groupKey })
                        BackupFormat.Kind.CHEATS -> cheatCount += cheats.importTsv(file.readText())
                        else -> skipped++
                    }
                }
                // Rebuild Room rows for the restored states of games that are in the library now;
                // the rest get rows automatically when those games are added (syncFromDisk on scan).
                val games = library.allGames().map { it.id to it.groupKey }
                saveStates.syncFromDisk(games, refresh = touchedDirs)
                val known = games.map { SaveStateRepository.stateDirName(it.second) }.toSet()
                val waiting = touchedDirs.count { it !in known }
                Summary(cards, states, skipped, waiting, cheatCount)
            }
        } finally {
            staging.deleteRecursively()
        }
    }

    private inline fun writeAtomically(target: File, write: (File) -> Unit) {
        val tmp = File(target.path + ".tmp")
        write(tmp)
        if (!tmp.renameTo(target)) { tmp.copyTo(target, overwrite = true); tmp.delete() }
    }
}

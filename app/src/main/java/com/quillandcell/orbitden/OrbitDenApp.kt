package com.quillandcell.orbitden

import com.quillandcell.orbitden.data.ZipCache
import com.quillandcell.orbitden.data.AutoBackup
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.flow.distinctUntilChanged
import com.quillandcell.orbitden.data.BackupManager
import com.quillandcell.orbitden.data.CheatRepository
import android.app.Application
import com.quillandcell.orbitden.core.CorePaths
import com.quillandcell.orbitden.core.SafVfs
import com.quillandcell.orbitden.data.BiosManager
import com.quillandcell.orbitden.data.LibraryRepository
import com.quillandcell.orbitden.data.InGameSaves
import com.quillandcell.orbitden.data.SaveStateRepository
import com.quillandcell.orbitden.data.db.AppDatabase
import com.quillandcell.orbitden.input.ControlsSettings
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

/** Tiny manual service locator — no DI framework needed at this size. */
class OrbitDenApp : Application() {
    val appScope = CoroutineScope(SupervisorJob() + Dispatchers.Default)
    val paths by lazy { CorePaths(this) }
    val db by lazy { AppDatabase.get(this) }
    val zips by lazy { ZipCache(this) }
    val library by lazy { LibraryRepository(this, db, paths, zips) }
    val bios by lazy { BiosManager(this, db, paths) }
    val controls by lazy { ControlsSettings(this) }
    val saveStates by lazy { SaveStateRepository(db, paths) }
    val inGameSaves by lazy { InGameSaves(this, paths) }
    val cheats by lazy { CheatRepository(this, db) }
    val backups by lazy { BackupManager(this, paths, saveStates, library, cheats, inGameSaves, settingsBackup) }
    val settingsBackup by lazy { com.quillandcell.orbitden.data.SettingsBackup(db, controls, java.io.File(filesDir, "pending_settings.tsv")) }
    /** The only part of the app that uses the network, and only if the player agreed. */
    val covers by lazy { com.quillandcell.orbitden.data.CoverDownloads(this, library, appScope) }
    val autoBackup by lazy { AutoBackup(this, backups, appScope) }

    override fun onCreate() {
        super.onCreate()
        SafVfs.init(this)
        appScope.launch { library.registerFoldersWithVfs() }
        autoBackup.onAppStart()
        // State files are the source of truth: whenever the library changes (scan, folder
        // re-added, backup restored), give any states on disk without a Room row their row back.
        appScope.launch {
            library.games.map { l -> l.map { it.game.id to it.game.groupKey } }
                .distinctUntilChanged()
                .collect { runCatching { saveStates.syncFromDisk(it); settingsBackup.applyPending(it) }; covers.start() }
        }
    }
}

val android.content.Context.orbitDen: OrbitDenApp get() = applicationContext as OrbitDenApp

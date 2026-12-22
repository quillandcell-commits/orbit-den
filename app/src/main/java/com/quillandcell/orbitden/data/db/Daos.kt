package com.quillandcell.orbitden.data.db

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import androidx.room.Upsert
import kotlinx.coroutines.flow.Flow

@Dao
interface LibraryDao {
    @Query("SELECT * FROM library_folders ORDER BY display_name")
    fun observeFolders(): Flow<List<LibraryFolderEntity>>

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertFolder(folder: LibraryFolderEntity): Long

    @Query("DELETE FROM library_folders WHERE id = :id")
    suspend fun deleteFolder(id: Long)

    @Query("UPDATE library_folders SET last_scan_at = :at WHERE id = :id")
    suspend fun markScanned(id: Long, at: Long)

    @Transaction
    @Query("SELECT * FROM games ORDER BY favorite DESC, title COLLATE NOCASE")
    fun observeGames(): Flow<List<GameWithDiscs>>

    @Transaction
    @Query("SELECT * FROM games WHERE last_played_at IS NOT NULL ORDER BY last_played_at DESC LIMIT :limit")
    fun observeRecent(limit: Int = 10): Flow<List<GameWithDiscs>>

    @Transaction
    @Query("SELECT * FROM games ORDER BY title COLLATE NOCASE")
    suspend fun allGames(): List<GameWithDiscs>

    @Transaction
    @Query("SELECT * FROM games WHERE id = :id")
    suspend fun game(id: Long): GameWithDiscs?

    @Query("SELECT * FROM games WHERE folder_id = :folderId AND group_key = :groupKey")
    suspend fun findGame(folderId: Long, groupKey: String): GameEntity?

    @Upsert suspend fun upsertGame(game: GameEntity): Long
    @Upsert suspend fun upsertDiscs(discs: List<DiscEntity>)

    @Query("DELETE FROM discs WHERE game_id = :gameId")
    suspend fun deleteDiscs(gameId: Long)

    /** Rescan result for one group: replaces its disc list atomically. */
    @Transaction
    suspend fun replaceGame(game: GameEntity, discs: List<DiscEntity>): Long {
        val existing = findGame(game.folderId, game.groupKey)
        val id = if (existing != null) {
            upsertGame(game.copy(id = existing.id, lastPlayedAt = existing.lastPlayedAt,
                playTimeSec = existing.playTimeSec, favorite = existing.favorite,
                coverPath = existing.coverPath ?: game.coverPath, addedAt = existing.addedAt))
            existing.id
        } else upsertGame(game)
        deleteDiscs(id)
        upsertDiscs(discs.map { it.copy(id = 0, gameId = id) })
        return id
    }

    @Query("DELETE FROM discs WHERE game_id IN (SELECT id FROM games WHERE folder_id = :folderId)")
    suspend fun deleteDiscsInFolder(folderId: Long)

    /**
     * Applies one folder scan atomically: clears that folder's disc rows first (a disc may
     * have moved between groups, and document_uri is unique), upserts every game while
     * keeping play history/favourites, then removes games that no longer exist.
     */
    @Transaction
    suspend fun applyScan(folderId: Long, games: List<Pair<GameEntity, List<DiscEntity>>>, scannedAt: Long) {
        deleteDiscsInFolder(folderId)
        games.forEach { (g, d) -> replaceGame(g, d) }
        pruneGames(folderId, games.map { it.first.groupKey })
        markScanned(folderId, scannedAt)
    }

    @Query("SELECT * FROM library_folders WHERE id = :id")
    suspend fun folder(id: Long): LibraryFolderEntity?

    @Query("SELECT * FROM library_folders")
    suspend fun allFolders(): List<LibraryFolderEntity>

    @Query("SELECT id, group_key FROM games WHERE folder_id = :folderId")
    suspend fun gameKeys(folderId: Long): List<GameKey>

    @Query("SELECT id, group_key FROM games")
    suspend fun allGameKeys(): List<GameKey>

    /** Every launchable file (discs + users' own .m3u playlists) for matching a frontend's launch. */
    @Query("SELECT game_id AS gameId, document_uri AS uri, file_name AS fileName FROM discs " +
        "UNION ALL SELECT id AS gameId, playlist_uri AS uri, playlist_path AS fileName FROM games WHERE playlist_uri IS NOT NULL")
    suspend fun launchFiles(): List<LaunchFile>

    @Query("DELETE FROM games WHERE id IN (:ids)")
    suspend fun deleteGames(ids: List<Long>)

    /**
     * Removes games whose files vanished from a folder during a rescan. Works for an
     * emptied folder (empty keepKeys) and for huge libraries (no 999-variable SQL IN list).
     */
    @Transaction
    suspend fun pruneGames(folderId: Long, keepKeys: Collection<String>) {
        val keep = keepKeys.toHashSet()
        gameKeys(folderId).filter { it.groupKey !in keep }.map { it.id }
            .chunked(500).forEach { deleteGames(it) }
    }

    @Query("UPDATE games SET last_played_at = :at, play_time_sec = play_time_sec + :addSec WHERE id = :id")
    suspend fun recordPlay(id: Long, at: Long, addSec: Long)

    @Query("UPDATE games SET favorite = :fav WHERE id = :id")
    suspend fun setFavorite(id: Long, fav: Boolean)

    @Query("UPDATE games SET cover_path = :path WHERE id = :id")
    suspend fun setCover(id: Long, path: String?)
}

data class LaunchFile(val gameId: Long, val uri: String, val fileName: String?)

data class GameKey(
    val id: Long,
    @androidx.room.ColumnInfo(name = "group_key") val groupKey: String,
)

@Dao
interface SaveStateDao {
    @Query("SELECT * FROM save_states WHERE game_id = :gameId ORDER BY slot")
    fun observe(gameId: Long): Flow<List<SaveStateEntity>>

    @Query("SELECT COUNT(*) FROM save_states WHERE game_id = :gameId AND slot >= 1")
    suspend fun manualSlotCount(gameId: Long): Int

    @Query("SELECT * FROM save_states WHERE game_id = :gameId AND slot = :slot")
    suspend fun get(gameId: Long, slot: Int): SaveStateEntity?

    @Query("SELECT MAX(slot) FROM save_states WHERE game_id = :gameId")
    suspend fun maxSlot(gameId: Long): Int?

    @Query("SELECT * FROM save_states")
    suspend fun all(): List<SaveStateEntity>

    @Upsert suspend fun upsert(state: SaveStateEntity)

    @Query("DELETE FROM save_states WHERE id = :id")
    suspend fun delete(id: Long)
}

@Dao
interface SettingsDao {
    @Query("SELECT * FROM game_settings WHERE game_id = :gameId")
    fun observe(gameId: Long): Flow<GameSettingsEntity?>

    @Query("SELECT * FROM game_settings WHERE game_id = :gameId")
    suspend fun get(gameId: Long): GameSettingsEntity?

    @Query("SELECT * FROM game_settings")
    suspend fun all(): List<GameSettingsEntity>

    @Upsert suspend fun upsert(settings: GameSettingsEntity)
}

@Dao
interface BiosDao {
    @Query("SELECT * FROM bios_files ORDER BY imported_at DESC")
    fun observeAll(): Flow<List<BiosEntity>>

    @Upsert suspend fun upsert(bios: BiosEntity)

    @Query("DELETE FROM bios_files WHERE md5 = :md5")
    suspend fun delete(md5: String)

    @Query("DELETE FROM bios_files WHERE file_name = :fileName")
    suspend fun deleteByFileName(fileName: String)

    /** One row per file on disk: importing a second dump with the same canonical name replaces the first. */
    @androidx.room.Transaction
    suspend fun replaceForFile(bios: BiosEntity) {
        deleteByFileName(bios.fileName)
        upsert(bios)
    }
}

@Dao
interface CheatDao {
    @Query("SELECT * FROM cheats WHERE group_key = :groupKey ORDER BY sort_order, id")
    fun observe(groupKey: String): Flow<List<CheatEntity>>

    @Query("SELECT * FROM cheats WHERE group_key = :groupKey ORDER BY sort_order, id")
    suspend fun forGame(groupKey: String): List<CheatEntity>

    @Query("SELECT * FROM cheats ORDER BY group_key, sort_order, id")
    suspend fun all(): List<CheatEntity>

    @Query("SELECT COALESCE(MAX(sort_order), -1) + 1 FROM cheats WHERE group_key = :groupKey")
    suspend fun nextOrder(groupKey: String): Int

    @Upsert suspend fun upsert(cheat: CheatEntity): Long
    @Insert suspend fun insertAll(cheats: List<CheatEntity>)

    @Query("UPDATE cheats SET enabled = :enabled WHERE id = :id")
    suspend fun setEnabled(id: Long, enabled: Boolean)

    @Query("UPDATE cheats SET enabled = 0 WHERE group_key = :groupKey")
    suspend fun disableAll(groupKey: String)

    @Query("DELETE FROM cheats WHERE id = :id")
    suspend fun delete(id: Long)
}

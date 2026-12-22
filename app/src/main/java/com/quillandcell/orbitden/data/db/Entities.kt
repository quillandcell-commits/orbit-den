package com.quillandcell.orbitden.data.db

import androidx.room.ColumnInfo
import androidx.room.Embedded
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey
import androidx.room.Relation

/** A SAF tree the user granted (OpenDocumentTree). We hold a persistable URI permission for it. */
@Entity(tableName = "library_folders", indices = [Index(value = ["tree_uri"], unique = true)])
data class LibraryFolderEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    @ColumnInfo(name = "tree_uri") val treeUri: String,
    @ColumnInfo(name = "display_name") val displayName: String,
    @ColumnInfo(name = "added_at") val addedAt: Long,
    @ColumnInfo(name = "last_scan_at") val lastScanAt: Long? = null,
)

/** One library tile. Multi-disc sets are ONE game with several [DiscEntity] rows. */
@Entity(
    tableName = "games",
    foreignKeys = [ForeignKey(entity = LibraryFolderEntity::class, parentColumns = ["id"],
        childColumns = ["folder_id"], onDelete = ForeignKey.CASCADE)],
    indices = [Index(value = ["folder_id", "group_key"], unique = true), Index("last_played_at")],
)
data class GameEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    @ColumnInfo(name = "folder_id") val folderId: Long,
    @ColumnInfo(name = "group_key") val groupKey: String,       // DiscGrouping.groupKey
    val title: String,
    val serial: String? = null,                                  // e.g. SLUS-00594, read from disc (Phase 2)
    val region: String? = null,                                  // NTSC-U / PAL / NTSC-J
    @ColumnInfo(name = "disc_count") val discCount: Int,
    @ColumnInfo(name = "playlist_uri") val playlistUri: String? = null,   // user's own .m3u, if any (SAF URI)
    @ColumnInfo(name = "playlist_path") val playlistPath: String? = null, // ...and its path inside the folder (v2)
    @ColumnInfo(name = "cover_path") val coverPath: String? = null,       // picked, found, downloaded or gameplay picture; null = drawn tile
    @ColumnInfo(name = "last_played_at") val lastPlayedAt: Long? = null,
    @ColumnInfo(name = "play_time_sec") val playTimeSec: Long = 0,
    val favorite: Boolean = false,
    @ColumnInfo(name = "added_at") val addedAt: Long,
)

@Entity(
    tableName = "discs",
    foreignKeys = [ForeignKey(entity = GameEntity::class, parentColumns = ["id"],
        childColumns = ["game_id"], onDelete = ForeignKey.CASCADE)],
    indices = [Index(value = ["game_id", "disc_number"], unique = true), Index(value = ["document_uri"], unique = true)],
)
data class DiscEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    @ColumnInfo(name = "game_id") val gameId: Long,
    @ColumnInfo(name = "disc_number") val discNumber: Int,      // 1-based
    @ColumnInfo(name = "document_uri") val documentUri: String, // SAF document URI of the .chd/.cue/...
    @ColumnInfo(name = "file_name") val fileName: String,
    @ColumnInfo(name = "relative_path", defaultValue = "") val relativePath: String = "", // inside the folder (v2)
    val format: String,                                          // GameFormat.name
    @ColumnInfo(name = "size_bytes") val sizeBytes: Long,
    @ColumnInfo(name = "last_modified") val lastModified: Long,
)

/** slot >= 1: manual slots (Free tier = 1 slot, Pro = unlimited); slot 0 = auto-save on exit. */
@Entity(
    tableName = "save_states",
    foreignKeys = [ForeignKey(entity = GameEntity::class, parentColumns = ["id"],
        childColumns = ["game_id"], onDelete = ForeignKey.CASCADE)],
    indices = [Index(value = ["game_id", "slot"], unique = true)],
)
data class SaveStateEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    @ColumnInfo(name = "game_id") val gameId: Long,
    val slot: Int,
    @ColumnInfo(name = "state_path") val statePath: String,         // app-private file
    @ColumnInfo(name = "thumbnail_path") val thumbnailPath: String?, // PNG screenshot
    @ColumnInfo(name = "disc_number") val discNumber: Int,
    @ColumnInfo(name = "core_version") val coreVersion: String,     // states are core-version sensitive
    @ColumnInfo(name = "created_at") val createdAt: Long,
)

/** Per-game overrides; null column = use the global default. */
@Entity(
    tableName = "game_settings",
    foreignKeys = [ForeignKey(entity = GameEntity::class, parentColumns = ["id"],
        childColumns = ["game_id"], onDelete = ForeignKey.CASCADE)],
)
data class GameSettingsEntity(
    @PrimaryKey @ColumnInfo(name = "game_id") val gameId: Long,
    @ColumnInfo(name = "controller_type") val controllerType: String? = null,  // PadType name
    val resolution: String? = null,                                            // Resolution name
    val shader: String? = null,                                                // NONE / SCANLINES / CRT
    @ColumnInfo(name = "frame_skip") val frameSkip: Boolean? = null,
    val multitap: Boolean? = null,                                             // six-player adaptor on port 1
    val cartridge: String? = null,                                             // Cartridge name
    val region: String? = null,                                                // ConsoleRegion name
    val rotation: Int? = null,                                                 // quarter turns clockwise
    @ColumnInfo(name = "rbg_compute") val rbgCompute: Boolean? = null,         // rotating backgrounds on the GPU's compute units
)

/**
 * An Action Replay code (v3). Keyed by the game's group key rather than its row id,
 * so cheats survive a folder being removed and re-added (game rows are recreated then).
 */
@Entity(tableName = "cheats", indices = [Index(value = ["group_key"])])
data class CheatEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    @ColumnInfo(name = "group_key") val groupKey: String,
    val description: String,
    val code: String,                     // normalized: "AAAAAAAA VVVV+AAAAAAAA VVVV"
    val enabled: Boolean = false,
    @ColumnInfo(name = "sort_order") val sortOrder: Int = 0,
)

/** A BIOS the user imported (copied into the core's system dir after MD5 check). */
@Entity(tableName = "bios_files")
data class BiosEntity(
    @PrimaryKey val md5: String,
    @ColumnInfo(name = "file_name") val fileName: String,   // canonical name the core looks for
    val model: String?,
    val region: String?,
    val recognized: Boolean,
    @ColumnInfo(name = "imported_at") val importedAt: Long,
)

data class GameWithDiscs(
    @Embedded val game: GameEntity,
    @Relation(parentColumn = "id", entityColumn = "game_id") val discs: List<DiscEntity>,
) {
    val orderedDiscs get() = discs.sortedBy { it.discNumber }
}

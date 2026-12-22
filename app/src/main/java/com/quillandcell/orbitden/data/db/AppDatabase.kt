package com.quillandcell.orbitden.data.db

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase

@Database(
    entities = [LibraryFolderEntity::class, GameEntity::class, DiscEntity::class,
        SaveStateEntity::class, GameSettingsEntity::class, BiosEntity::class, CheatEntity::class],
    version = 1,
    exportSchema = true,   // JSON in app/schemas/ — migrations are generated/tested against it
)
abstract class AppDatabase : RoomDatabase() {
    abstract fun library(): LibraryDao
    abstract fun saveStates(): SaveStateDao
    abstract fun settings(): SettingsDao
    abstract fun bios(): BiosDao
    abstract fun cheats(): CheatDao

    companion object {
        @Volatile private var instance: AppDatabase? = null
        fun get(context: Context): AppDatabase = instance ?: synchronized(this) {
            instance ?: Room.databaseBuilder(context.applicationContext, AppDatabase::class.java, "library.db")
                .build().also { instance = it }
        }
    }
}

package com.quillandcell.portableden.data

import android.content.Context
import androidx.room.AutoMigration
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase

@Database(
    entities = [
        LibraryFolder::class, Game::class, GameSettings::class, SaveStateSlot::class, ControllerProfile::class,
        Cheat::class,
    ],
    version = 3,
    exportSchema = true,
    autoMigrations = [
        AutoMigration(from = 1, to = 2), // box_art_uri
        AutoMigration(from = 2, to = 3), // game_settings.overrides (Game settings…)
    ],
)
abstract class AppDatabase : RoomDatabase() {
    abstract fun folders(): LibraryFolderDao
    abstract fun games(): GameDao
    abstract fun gameSettings(): GameSettingsDao
    abstract fun saveStates(): SaveStateDao
    abstract fun controllerProfiles(): ControllerProfileDao
    abstract fun cheats(): CheatDao

    companion object {
        fun build(context: Context): AppDatabase =
            Room.databaseBuilder(context, AppDatabase::class.java, "portableden.db")
                // The library UI and the :emu process both open the database.
                .enableMultiInstanceInvalidation()
                .build()
    }
}

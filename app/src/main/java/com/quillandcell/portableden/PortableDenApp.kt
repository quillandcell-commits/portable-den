package com.quillandcell.portableden

import android.app.Application
import com.quillandcell.portableden.data.AppDatabase

class PortableDenApp : Application() {
    /** Single Room instance per process (the :emu process gets its own, kept in sync). */
    val database: AppDatabase by lazy { AppDatabase.build(this) }

    override fun onCreate() {
        super.onCreate()
        // A restore cut short last time (app closed, phone off): put the original saves back before
        // anything (the library, or a game in the :emu process) can read or write them.
        runCatching { com.quillandcell.portableden.saves.BackupArchive.recover(filesDir) }
    }
}

package com.quillandcell.portableden

import android.app.Application
import com.quillandcell.portableden.data.AppDatabase

class PortableDenApp : Application() {
    /** Single Room instance per process (the :emu process gets its own, kept in sync). */
    val database: AppDatabase by lazy { AppDatabase.build(this) }
}

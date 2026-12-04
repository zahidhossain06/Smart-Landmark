package com.cse489.landmarks

import android.app.Application
import com.cse489.landmarks.data.AppDatabase
import com.cse489.landmarks.data.Repository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import org.osmdroid.config.Configuration
import java.io.File

/** Runs once per process: builds the single Repository and configures the map library. */
class App : Application() {
    lateinit var repository: Repository
        private set

    override fun onCreate() {
        super.onCreate()
        repository = Repository(this, AppDatabase.create(this))

        // osmdroid needs a user-agent and a writable cache folder for map tiles.
        Configuration.getInstance().apply {
            userAgentValue = packageName
            osmdroidBasePath = File(cacheDir, "osmdroid")
            osmdroidTileCache = File(cacheDir, "osmdroid/tiles")
        }

        // After a reboot / app kill, resume any visit that was still queued or waiting for a result.
        CoroutineScope(Dispatchers.IO).launch {
            if (repository.hasQueued() || repository.hasPending()) repository.scheduleSync()
        }
    }
}

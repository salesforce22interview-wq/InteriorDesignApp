package com.vk.interiornotes

import android.app.Application
import com.vk.interiornotes.data.AppDatabase
import com.vk.interiornotes.data.Repository
import com.vk.interiornotes.util.PdfExporter
import com.vk.interiornotes.util.PhotoStore
import com.vk.interiornotes.util.Prefs
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob

class InteriorApp : Application() {
    lateinit var container: AppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        container = AppContainer(this)
    }
}

class AppContainer(app: Application) {
    /** Outlives screens so the last edit is still written after the user navigates back. */
    val appScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    val repository = Repository(AppDatabase.create(app))
    val photos = PhotoStore(app)
    val prefs = Prefs(app)
    val pdf = PdfExporter(app, repository)
}

package com.vk.interiornotes

import android.app.Application
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import com.vk.interiornotes.data.AppDatabase
import com.vk.interiornotes.data.Repository
import com.vk.interiornotes.util.BackupManager
import com.vk.interiornotes.util.GeminiClient
import com.vk.interiornotes.util.MapLinks
import com.vk.interiornotes.util.PdfExporter
import com.vk.interiornotes.util.PhotoStore
import com.vk.interiornotes.util.Prefs
import com.vk.interiornotes.util.SharedPlace
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.launch

class InteriorApp : Application() {
    lateinit var container: AppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        container = AppContainer(this)
        container.runAutoBackup()
    }
}

class AppContainer(app: Application) {
    /** Outlives screens so the last edit is still written after the user navigates back. */
    val appScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)
    val repository = Repository(AppDatabase.create(app))
    val photos = PhotoStore(app)
    val prefs = Prefs(app)
    val pdf = PdfExporter(app, repository, prefs)
    val backup = BackupManager(app, repository, prefs)
    val gemini = GeminiClient(prefs)

    /** A place shared from a maps app, waiting to be attached to a project. */
    var sharedPlace by mutableStateOf<SharedPlace?>(null)
    var resolvingSharedPlace by mutableStateOf(false)
        private set

    /** True while a project form is open; it takes shared places directly instead of the global picker. */
    var projectFormOpen by mutableStateOf(false)

    /** Daily copy into the user's chosen folder; failures are remembered and shown in the backup dialog. */
    fun runAutoBackup(force: Boolean = false, onDone: (Boolean, String?) -> Unit = { _, _ -> }) {
        appScope.launch {
            val result = runCatching { backup.autoBackupIfDue(force) }
            result.exceptionOrNull()?.let { prefs.lastAutoBackupError = it.message ?: "Backup failed" }
            launch(Dispatchers.Main) { onDone(result.getOrDefault(false), result.exceptionOrNull()?.message) }
        }
    }

    fun onSharedText(text: String) {
        resolvingSharedPlace = true
        appScope.launch {
            val place = runCatching { MapLinks.fromSharedText(text) }.getOrNull()
            launch(Dispatchers.Main) {
                resolvingSharedPlace = false
                sharedPlace = place ?: SharedPlace(name = text.take(80), link = null, point = null)
            }
        }
    }
}

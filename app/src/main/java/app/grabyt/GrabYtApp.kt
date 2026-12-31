package app.grabyt

import android.app.Application
import android.content.Context
import app.grabyt.data.DownloadRepository
import app.grabyt.data.GrabYtDatabase
import app.grabyt.data.SettingsStore
import app.grabyt.engine.DownloaderEngine
import app.grabyt.engine.YoutubeDlEngine
import app.grabyt.storage.MediaStorage
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob

/**
 * Manual dependency container (no Hilt). One instance per process, created by
 * [GrabYtApp]. UI, service and engine share these singletons; none holds an Activity.
 */
class AppContainer(context: Context) {
    private val appContext: Context = context.applicationContext

    /** Long-lived scope for app-level work; cancelled when the process dies. */
    val appScope: CoroutineScope = CoroutineScope(SupervisorJob() + Dispatchers.IO)

    val database: GrabYtDatabase by lazy { GrabYtDatabase.get(appContext) }
    val repository: DownloadRepository by lazy { DownloadRepository(database.downloadItemDao()) }
    val settingsStore: SettingsStore by lazy { SettingsStore(appContext) }
    val mediaStorage: MediaStorage by lazy { MediaStorage(appContext) }

    /** The only YouTube-facing component; UI must use this interface, never yt-dlp types. */
    val engine: DownloaderEngine by lazy { YoutubeDlEngine(appContext) }
}

class GrabYtApp : Application() {
    lateinit var container: AppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        container = AppContainer(this)
    }
}

/** Convenience accessor for Activities/Services. */
val Context.appContainer: AppContainer
    get() = (applicationContext as GrabYtApp).container

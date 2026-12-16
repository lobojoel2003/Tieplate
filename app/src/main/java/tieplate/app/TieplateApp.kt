package tieplate.app

import android.app.Application
import android.content.Context
import tieplate.app.data.AndroidKeyVault
import tieplate.app.data.ApiClient
import tieplate.app.data.KeyVault
import tieplate.app.data.Repository
import tieplate.app.data.Settings
import tieplate.app.data.TieplateDatabase
import tieplate.app.sync.SyncEngine
import tieplate.app.sync.SyncWorker
import java.io.File
import java.time.Clock

/** Wires the app together by hand; there are few enough parts that a DI framework would add more than it saves. */
class AppContainer(
    val context: Context,
    val settings: Settings,
    val keys: KeyVault,
    val db: TieplateDatabase,
    val clock: Clock = Clock.systemUTC(),
) {
    val versionLabel: String = "${BuildConfig.VERSION_NAME} (build ${BuildConfig.BUILD_NUMBER}, ${BuildConfig.COMMIT})"
    val repo = Repository(db, keys, settings, File(context.filesDir, "photos"), clock, versionLabel)
    val sync = SyncEngine(repo, settings, { keys.signingKey() }) { s -> ApiClient(s.serverUrl, { settings.session.value?.token }) }

    fun requestSync() = runCatching { SyncWorker.now(context) }
}

class TieplateApp : Application() {
    lateinit var container: AppContainer
        private set

    override fun onCreate() {
        super.onCreate()
        val prefs = getSharedPreferences("tieplate", MODE_PRIVATE)
        container = AppContainer(this, Settings(prefs), AndroidKeyVault(getSharedPreferences("tieplate.keys", MODE_PRIVATE)), TieplateDatabase.open(this))
        runCatching { SyncWorker.schedule(this) }
    }
}

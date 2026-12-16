package tieplate.app.sync

import android.content.Context
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import tieplate.app.TieplateApp
import tieplate.app.data.ApiClient
import tieplate.app.data.ApiException
import tieplate.app.data.Repository
import tieplate.app.data.Session
import tieplate.app.data.Settings
import tieplate.core.ledger.SigningKey
import java.io.File
import java.util.concurrent.TimeUnit

/** Uploads sealed records in device order, then pulls everyone else's. */
class SyncEngine(
    private val repo: Repository,
    private val settings: Settings,
    private val key: () -> SigningKey,
    private val api: (Session) -> ApiClient,
) {
    data class Outcome(
        val uploaded: Int,
        val pulled: Int,
        val error: String?,
    )

    suspend fun sync(): Outcome {
        val s = settings.session.value ?: return Outcome(0, 0, "Not signed in")
        if (s.mode != Session.Mode.SERVER) return Outcome(0, 0, null)
        val client = api(s)
        return try {
            if (!s.keyRegistered) {
                client.registerKey(settings.deviceId, key().publicKey)
                settings.save(s.copy(keyRegistered = true))
            }
            repo.saveReference(client.reference())
            for (p in repo.photosToUpload()) {
                val f = File(p.path)
                if (f.exists()) client.uploadPhoto(p.sha256, f, p.mimeType)
                repo.markPhotoUploaded(p.sha256)
            }
            var uploaded = 0
            val pending = repo.pendingUploads()
            var error: String? = null
            if (pending.isNotEmpty()) {
                val result = client.push(pending)
                result.receipts.forEach { repo.saveReceipt(it) }
                uploaded = result.receipts.size
                error = result.error
            }
            var pulled = 0
            var after = settings.lastPulledSeq
            do {
                val page = client.pull(after)
                repo.storeFromServer(page.records)
                pulled += page.records.size
                after = page.lastSeq
                settings.lastPulledSeq = after
            } while (page.more)
            settings.lastSyncAt = System.currentTimeMillis()
            settings.lastSyncError = error
            Outcome(uploaded, pulled, error)
        } catch (e: ApiException) {
            if (e.status == 401) settings.lastSyncError = "Session expired. Sign in again to upload." else settings.lastSyncError = e.message
            Outcome(0, 0, e.message)
        } catch (e: Exception) {
            settings.lastSyncError = "Offline: ${e.message ?: e.javaClass.simpleName}"
            Outcome(0, 0, e.message)
        }
    }
}

class SyncWorker(
    context: Context,
    params: WorkerParameters,
) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        val container = (applicationContext as TieplateApp).container
        val outcome = container.sync.sync()
        return if (outcome.error != null && outcome.error.startsWith("Offline")) Result.retry() else Result.success()
    }

    companion object {
        private val network = Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build()

        fun schedule(context: Context) {
            val wm = WorkManager.getInstance(context)
            wm.enqueueUniquePeriodicWork(
                "tieplate-sync",
                ExistingPeriodicWorkPolicy.KEEP,
                PeriodicWorkRequestBuilder<SyncWorker>(15, TimeUnit.MINUTES).setConstraints(network).build(),
            )
        }

        fun now(context: Context) {
            WorkManager.getInstance(context).enqueueUniqueWork(
                "tieplate-sync-now",
                ExistingWorkPolicy.REPLACE,
                OneTimeWorkRequestBuilder<SyncWorker>().setConstraints(network).build(),
            )
        }
    }
}

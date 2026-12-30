package app.favuno.player.work

import android.content.Context
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import app.favuno.player.FavunoApp
import app.favuno.player.data.db.SourceType
import app.favuno.player.data.net.ErrorKind
import app.favuno.player.data.net.SourceException
import app.favuno.player.data.prefs.Settings
import java.util.concurrent.TimeUnit

/** Aktualisiert die aktive Liste und ihren Programmfuehrer im Hintergrund. */
class RefreshWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        val container = (applicationContext as FavunoApp).container
        val id = inputData.getLong(SOURCE, -1).takeIf { it > 0 } ?: container.settings.current().activeSource ?: return Result.success()
        val source = container.db.sources().get(id)?.takeIf { it.type != SourceType.DEMO } ?: return Result.success()
        return try {
            if (inputData.getBoolean(EPG_ONLY, false)) { if (container.sources.hasEpgSource(source)) container.sources.importEpg(id) } else container.sources.refresh(id)
            Result.success()
        } catch (e: SourceException) {
            // Nur voruebergehende Ursachen wiederholen, hoechstens dreimal.
            val temporary = e.kind in setOf(ErrorKind.OFFLINE, ErrorKind.DNS, ErrorKind.TIMEOUT, ErrorKind.CONNECT, ErrorKind.HTTP)
            if (temporary && runAttemptCount < 3) Result.retry() else Result.failure()
        }
    }

    companion object {
        private const val SOURCE = "source"
        private const val EPG_ONLY = "epg"
        private const val PERIODIC = "refresh"

        fun schedule(context: Context, settings: Settings) {
            val manager = WorkManager.getInstance(context)
            if (settings.refreshHours <= 0) { manager.cancelUniqueWork(PERIODIC); return }
            val network = Constraints.Builder().setRequiredNetworkType(if (settings.refreshWifiOnly) NetworkType.UNMETERED else NetworkType.CONNECTED).build()
            manager.enqueueUniquePeriodicWork(
                PERIODIC, ExistingPeriodicWorkPolicy.UPDATE,
                PeriodicWorkRequestBuilder<RefreshWorker>(settings.refreshHours.toLong(), TimeUnit.HOURS).setConstraints(network)
                    .setInitialDelay(settings.refreshHours.toLong(), TimeUnit.HOURS).setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 5, TimeUnit.MINUTES).build(),
            )
        }

        fun epgNow(context: Context, sourceId: Long) {
            WorkManager.getInstance(context).enqueueUniqueWork(
                "epg-$sourceId", ExistingWorkPolicy.REPLACE,
                OneTimeWorkRequestBuilder<RefreshWorker>().setInputData(workDataOf(SOURCE to sourceId, EPG_ONLY to true))
                    .setConstraints(Constraints.Builder().setRequiredNetworkType(NetworkType.CONNECTED).build()).setBackoffCriteria(BackoffPolicy.EXPONENTIAL, 2, TimeUnit.MINUTES).build(),
            )
        }
    }
}

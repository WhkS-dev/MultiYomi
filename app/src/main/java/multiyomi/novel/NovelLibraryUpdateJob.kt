package multiyomi.novel

import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.net.NetworkCapabilities
import android.net.NetworkRequest
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.work.BackoffPolicy
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.ExistingWorkPolicy
import androidx.work.ForegroundInfo
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkerParameters
import eu.kanade.tachiyomi.R
import eu.kanade.tachiyomi.core.Constants
import eu.kanade.tachiyomi.data.notification.Notifications
import eu.kanade.tachiyomi.ui.main.MainActivity
import eu.kanade.tachiyomi.util.system.cancelNotification
import eu.kanade.tachiyomi.util.system.isConnectedToWifi
import eu.kanade.tachiyomi.util.system.isRunning
import eu.kanade.tachiyomi.util.system.notificationBuilder
import eu.kanade.tachiyomi.util.system.notify
import eu.kanade.tachiyomi.util.system.workManager
import kotlinx.coroutines.CancellationException
import logcat.LogPriority
import tachiyomi.core.common.util.lang.withIOContext
import tachiyomi.core.common.util.system.logcat
import tachiyomi.domain.library.service.LibraryPreferences
import tachiyomi.domain.library.service.LibraryPreferences.Companion.DEVICE_CHARGING
import tachiyomi.domain.library.service.LibraryPreferences.Companion.DEVICE_NETWORK_NOT_METERED
import tachiyomi.domain.library.service.LibraryPreferences.Companion.DEVICE_ONLY_ON_WIFI
import uy.kohesive.injekt.Injekt
import uy.kohesive.injekt.api.get
import java.util.concurrent.TimeUnit

/**
 * Checks the novel library for new chapters in the background, like Aniyomi's manga and anime
 * library update jobs. Uses the same interval and device restrictions (Settings → Library).
 */
class NovelLibraryUpdateJob(private val context: Context, workerParams: WorkerParameters) :
    CoroutineWorker(context, workerParams) {

    override suspend fun doWork(): Result {
        if (tags.contains(WORK_NAME_AUTO)) {
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.P) {
                val restrictions = Injekt.get<LibraryPreferences>().autoUpdateDeviceRestrictions().get()
                if (DEVICE_ONLY_ON_WIFI in restrictions && !context.isConnectedToWifi()) return Result.retry()
            }
            if (context.workManager.isRunning(WORK_NAME_MANUAL)) return Result.retry()
        }

        try {
            setForeground(getForegroundInfo())
        } catch (e: IllegalStateException) {
            logcat(LogPriority.ERROR, e) { "Not allowed to set foreground job" }
        }

        return withIOContext {
            try {
                val summary = NovelLibraryUpdater.run { done, total, title ->
                    context.notify(ID_PROGRESS, progressNotification(done, total, title))
                }
                if (summary.updated.isNotEmpty()) showNewChapters(summary)
                Result.success()
            } catch (e: Exception) {
                if (e is CancellationException) {
                    Result.success()
                } else {
                    logcat(LogPriority.ERROR, e)
                    Result.failure()
                }
            } finally {
                context.cancelNotification(ID_PROGRESS)
            }
        }
    }

    override suspend fun getForegroundInfo(): ForegroundInfo = ForegroundInfo(
        ID_PROGRESS,
        progressNotification(0, 0, null),
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC else 0,
    )

    private fun progressNotification(done: Int, total: Int, title: String?) =
        context.notificationBuilder(Notifications.CHANNEL_LIBRARY_PROGRESS) {
            setSmallIcon(R.drawable.ic_refresh_24dp)
            setContentTitle(if (total > 0) "Checking novels ($done/$total)" else "Checking novels")
            if (title != null) setContentText(title)
            setProgress(total, done, total == 0)
            setOngoing(true)
            setOnlyAlertOnce(true)
            setContentIntent(openUpdates())
        }.build()

    private fun showNewChapters(summary: NovelLibraryUpdateSummary) {
        val count = summary.newChapters
        val lines = summary.updated.map { "${it.title}: ${it.newChapters} new chapter${if (it.newChapters == 1) "" else "s"}" }
        val notification = context.notificationBuilder(Notifications.CHANNEL_NEW_CHAPTERS_EPISODES) {
            setSmallIcon(R.drawable.ic_ani)
            setContentTitle("$count new novel chapter${if (count == 1) "" else "s"}")
            setContentText(lines.joinToString(", ") { it.substringBefore(':') })
            setStyle(
                NotificationCompat.InboxStyle().also { style ->
                    lines.take(MAX_LINES).forEach(style::addLine)
                    if (lines.size > MAX_LINES) style.setSummaryText("+${lines.size - MAX_LINES} more")
                },
            )
            setAutoCancel(true)
            setContentIntent(openUpdates())
        }.build()
        context.notify(ID_NEW_CHAPTERS, notification)
    }

    /** Opens the app on the Updates tab. */
    private fun openUpdates(): PendingIntent {
        val intent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_SINGLE_TOP
            action = Constants.SHORTCUT_UPDATES
        }
        return PendingIntent.getActivity(
            context,
            REQUEST_OPEN_UPDATES,
            intent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
        )
    }

    companion object {
        private const val TAG = "NovelLibraryUpdate"
        private const val WORK_NAME_AUTO = "NovelLibraryUpdate-auto"
        private const val WORK_NAME_MANUAL = "NovelLibraryUpdate-manual"

        // Separate from Aniyomi's ids so manga, anime and novel checks can show at the same time.
        private const val ID_PROGRESS = -1101
        private const val ID_NEW_CHAPTERS = -1301
        private const val REQUEST_OPEN_UPDATES = 1301
        private const val MAX_LINES = 5

        /** (Re)schedules the periodic check from the library update settings; interval 0 cancels it. */
        fun setupTask(context: Context, prefInterval: Int? = null) {
            val preferences = Injekt.get<LibraryPreferences>()
            val interval = prefInterval ?: preferences.autoUpdateInterval().get()
            if (interval <= 0) {
                context.workManager.cancelUniqueWork(WORK_NAME_AUTO)
                return
            }
            val restrictions = preferences.autoUpdateDeviceRestrictions().get()
            val networkType = if (DEVICE_NETWORK_NOT_METERED in restrictions) NetworkType.UNMETERED else NetworkType.CONNECTED
            val networkRequest = NetworkRequest.Builder().apply {
                if (DEVICE_ONLY_ON_WIFI in restrictions) addTransportType(NetworkCapabilities.TRANSPORT_WIFI)
                if (DEVICE_NETWORK_NOT_METERED in restrictions) addCapability(NetworkCapabilities.NET_CAPABILITY_NOT_METERED)
            }.build()
            val constraints = Constraints.Builder()
                .setRequiredNetworkRequest(networkRequest, networkType)
                .setRequiresCharging(DEVICE_CHARGING in restrictions)
                .setRequiresBatteryNotLow(true)
                .build()
            val request = PeriodicWorkRequestBuilder<NovelLibraryUpdateJob>(interval.toLong(), TimeUnit.HOURS, 10, TimeUnit.MINUTES)
                .addTag(TAG)
                .addTag(WORK_NAME_AUTO)
                .setConstraints(constraints)
                .setBackoffCriteria(BackoffPolicy.LINEAR, 10, TimeUnit.MINUTES)
                .build()
            context.workManager.enqueueUniquePeriodicWork(WORK_NAME_AUTO, ExistingPeriodicWorkPolicy.UPDATE, request)
        }

        /** Runs a check now. Returns false if one is already running. */
        fun startNow(context: Context): Boolean {
            val wm = context.workManager
            if (wm.isRunning(TAG)) return false
            val request = OneTimeWorkRequestBuilder<NovelLibraryUpdateJob>()
                .addTag(TAG)
                .addTag(WORK_NAME_MANUAL)
                .build()
            wm.enqueueUniqueWork(WORK_NAME_MANUAL, ExistingWorkPolicy.KEEP, request)
            return true
        }
    }
}

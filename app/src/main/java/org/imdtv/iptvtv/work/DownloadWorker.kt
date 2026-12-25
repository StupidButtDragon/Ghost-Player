package org.imdtv.iptvtv.work

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.Build
import androidx.work.Constraints
import androidx.work.CoroutineWorker
import androidx.work.ExistingWorkPolicy
import androidx.work.ForegroundInfo
import androidx.work.NetworkType
import androidx.work.OneTimeWorkRequestBuilder
import androidx.work.WorkManager
import androidx.work.WorkerParameters
import org.imdtv.iptvtv.IptvApp
import org.imdtv.iptvtv.MainActivity
import org.imdtv.iptvtv.R
import org.imdtv.iptvtv.data.downloads.DownloadEntity
import org.imdtv.iptvtv.home.WatchNext

/** Saves the waiting downloads, with a notification while it does; Android stops it without a network and starts it again. */
class DownloadWorker(context: Context, params: WorkerParameters) : CoroutineWorker(context, params) {
    override suspend fun doWork(): Result {
        show(null)
        (applicationContext as IptvApp).container.downloads.run { show(it) }
        return Result.success()
    }

    /** Refused when started from the background on Android 12+: it runs all the same, for ten minutes at a time. */
    private suspend fun show(d: DownloadEntity?) { runCatching { setForeground(info(d)) }.onFailure { if (it is kotlinx.coroutines.CancellationException) throw it } }
    override suspend fun getForegroundInfo(): ForegroundInfo = info(null)

    private fun info(d: DownloadEntity?): ForegroundInfo {
        val c = applicationContext
        val nm = c.getSystemService(NotificationManager::class.java)
        if (Build.VERSION.SDK_INT >= 26) nm.createNotificationChannel(NotificationChannel(CHANNEL, c.getString(R.string.dl_title), NotificationManager.IMPORTANCE_LOW))
        val open = Intent(c, MainActivity::class.java).setAction(WatchNext.ACTION).putExtra(WatchNext.EXTRA, WatchNext.DOWNLOADS).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
        @Suppress("DEPRECATION") val n = (if (Build.VERSION.SDK_INT >= 26) Notification.Builder(c, CHANNEL) else Notification.Builder(c)).setSmallIcon(R.drawable.ic_download).setOngoing(true).setOnlyAlertOnce(true)
            .setContentTitle(c.getString(R.string.dl_title)).setContentIntent(PendingIntent.getActivity(c, ID, open, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE))
            .apply { if (d != null) { setContentText(if (d.season != null) c.getString(R.string.vod_episode_title, d.name, d.season, d.number) else d.name); setProgress(100, d.percent ?: 0, d.percent == null) } }.build()
        return if (Build.VERSION.SDK_INT >= 29) ForegroundInfo(ID, n, ServiceInfo.FOREGROUND_SERVICE_TYPE_DATA_SYNC) else ForegroundInfo(ID, n)
    }

    companion object {
        private const val CHANNEL = "downloads"
        private const val ID = 4 // RecordingService uses 1, the playlist update 2, new episodes 3
        private const val NAME = "downloads"

        /** One added while others are saved is found by the run there is; the next in line starts one if that was just ending. */
        fun start(context: Context, wifiOnly: Boolean, /** Wi-Fi Only was switched: the run there is starts again under the new rule. */ again: Boolean = false) {
            WorkManager.getInstance(context).enqueueUniqueWork(NAME, if (again) ExistingWorkPolicy.REPLACE else ExistingWorkPolicy.APPEND_OR_REPLACE,
                OneTimeWorkRequestBuilder<DownloadWorker>().setConstraints(Constraints.Builder().setRequiredNetworkType(if (wifiOnly) NetworkType.UNMETERED else NetworkType.CONNECTED).build()).build())
        }
    }
}

package org.imdtv.iptvtv.data.series

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.os.Build
import org.imdtv.iptvtv.MainActivity
import org.imdtv.iptvtv.R
import org.imdtv.iptvtv.home.WatchNext

/** "S2 E5 is here", or how many there are. */
fun NewEpisode.text(context: Context): String =
    if (count > 1) context.getString(R.string.newep_many, count, season, number) else context.getString(R.string.newep_one, season, number)

/** New Episode Alerts while the app isn't on screen: one notification, which opens the series. */
object EpisodeNotice {
    private const val CHANNEL = "new-episodes"
    private const val ID = 3 // RecordingService uses 1, the playlist update 2

    fun post(context: Context, list: List<NewEpisode>) {
        val nm = context.getSystemService(NotificationManager::class.java) ?: return
        if (Build.VERSION.SDK_INT >= 26) nm.createNotificationChannel(NotificationChannel(CHANNEL, context.getString(R.string.newep_row), NotificationManager.IMPORTANCE_DEFAULT))
        val first = list.first()
        val open = Intent(context, MainActivity::class.java).setAction(WatchNext.ACTION).putExtra(WatchNext.EXTRA, "SERIES:${first.seriesId}")
            .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TASK)
        @Suppress("DEPRECATION") val b = if (Build.VERSION.SDK_INT >= 26) Notification.Builder(context, CHANNEL) else Notification.Builder(context)
        b.setSmallIcon(R.drawable.ic_tab_series).setAutoCancel(true)
            .setContentIntent(PendingIntent.getActivity(context, ID, open, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE))
        if (list.size == 1) b.setContentTitle(first.name).setContentText(first.text(context))
        else b.setContentTitle(context.getString(R.string.newep_row)).setContentText(list.joinToString { it.name })
            .setStyle(Notification.InboxStyle().also { st -> list.take(6).forEach { st.addLine(it.name + " · " + it.text(context)) } })
        // Not allowed on this phone (Android 13+): nothing shows, the row in the app still does.
        runCatching { nm.notify(ID, b.build()) }
    }
}

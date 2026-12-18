package dev.dotsuite.ghostboard

import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import dev.dotsuite.ghostboard.core.data.CaptureCenter
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.launch

/**
 * Shows a waiting password offer when the keyboard can't, for example after a login screen
 * closes it. This is a local notification. It never contains the secret, and it's hidden
 * on the lock screen.
 */
internal class OfferNotifier(private val context: Context, private val capture: CaptureCenter) {
    private val manager = context.getSystemService(NotificationManager::class.java)

    fun start(scope: CoroutineScope) {
        manager.createNotificationChannel(
            NotificationChannel(CHANNEL, context.getString(R.string.offer_channel), NotificationManager.IMPORTANCE_HIGH).apply {
                lockscreenVisibility = Notification.VISIBILITY_SECRET
                setShowBadge(false)
            },
        )
        scope.launch {
            combine(capture.offer, capture.keyboardVisible) { offer, visible -> offer?.takeUnless { visible }?.title }
                .collect { title -> if (title == null) manager.cancel(NOTIFICATION_ID) else show(title) }
        }
    }

    private fun show(title: String) {
        val notification = Notification.Builder(context, CHANNEL)
            .setSmallIcon(R.drawable.ic_stat_ghost)
            .setContentTitle(context.getString(R.string.offer_notification_title, title))
            .setContentText(context.getString(R.string.offer_notification_body))
            .setVisibility(Notification.VISIBILITY_SECRET)
            .setCategory(Notification.CATEGORY_RECOMMENDATION)
            .setOnlyAlertOnce(true)
            .setAutoCancel(true)
            .setTimeoutAfter(TIMEOUT_MS)
            .setDeleteIntent(action(ACTION_DECLINE))
            .addAction(Notification.Action.Builder(null, context.getString(R.string.offer_save), action(ACTION_ACCEPT)).build())
            .addAction(Notification.Action.Builder(null, context.getString(R.string.offer_decline), action(ACTION_DECLINE)).build())
            .build()
        manager.notify(NOTIFICATION_ID, notification)
    }

    private fun action(name: String): PendingIntent = PendingIntent.getBroadcast(
        context,
        name.hashCode(),
        Intent(context, OfferActionReceiver::class.java).setAction(name),
        PendingIntent.FLAG_IMMUTABLE or PendingIntent.FLAG_UPDATE_CURRENT,
    )

    companion object {
        const val NOTIFICATION_ID = 1
        const val ACTION_ACCEPT = "dev.dotsuite.ghostboard.action.OFFER_ACCEPT"
        const val ACTION_DECLINE = "dev.dotsuite.ghostboard.action.OFFER_DECLINE"
        private const val CHANNEL = "password_offers"
        private const val TIMEOUT_MS = 5 * 60_000L
    }
}

/** Not exported, so only this app's own notification can answer an offer. */
class OfferActionReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val capture = (context.applicationContext as GhostApplication).capture
        when (intent.action) {
            OfferNotifier.ACTION_ACCEPT -> capture.accept()
            OfferNotifier.ACTION_DECLINE -> capture.decline()
        }
        context.getSystemService(NotificationManager::class.java).cancel(OfferNotifier.NOTIFICATION_ID)
    }
}

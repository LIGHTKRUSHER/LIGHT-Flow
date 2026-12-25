package com.lightkrusher.flow

import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import com.google.firebase.messaging.FirebaseMessaging
import com.google.firebase.messaging.FirebaseMessagingService
import com.google.firebase.messaging.RemoteMessage

/** FCM push notifications for new releases / announcements. */
class FlowMessagingService : FirebaseMessagingService() {

    override fun onNewToken(token: String) {
        super.onNewToken(token)
        try {
            Prefs(this).fcmToken = token
        } catch (_: Throwable) {
        }
        try {
            FirebaseMessaging.getInstance().unsubscribeFromTopic(LEGACY_TOPIC)
            FirebaseMessaging.getInstance().subscribeToTopic(TOPIC_UPDATES)
        } catch (_: Throwable) {
        }
    }

    override fun onMessageReceived(message: RemoteMessage) {
        super.onMessageReceived(message)
        val data = message.data
        val title = message.notification?.title?.takeIf { it.isNotBlank() }
            ?: L.t(
                data["title_id"] ?: data["title"] ?: "Update LIGHT-Flow tersedia",
                data["title_en"] ?: data["title"] ?: "LIGHT-Flow update available"
            )
        val body = message.notification?.body?.takeIf { it.isNotBlank() }
            ?: L.t(
                data["body_id"] ?: data["body"] ?: data["message"] ?: "",
                data["body_en"] ?: data["body"] ?: data["message"] ?: ""
            )
        if (body.isBlank()) return
        val tag = data["tag"] ?: "flow_push"
        showNotification(this, title, body, tag)
    }

    companion object {
        const val CHANNEL_ID = "flow_updates"
        const val TOPIC_UPDATES = "flow_updates"
        const val LEGACY_TOPIC = "updates"

        fun ensureChannel(context: Context) {
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
            val nm = context.getSystemService(Context.NOTIFICATION_SERVICE) as NotificationManager
            if (nm.getNotificationChannel(CHANNEL_ID) != null) return
            val channel = NotificationChannel(
                CHANNEL_ID,
                L.t("Notifikasi LIGHT-Flow", "LIGHT-Flow notifications"),
                NotificationManager.IMPORTANCE_HIGH
            ).apply {
                description = L.t(
                    "Update rilis, pengumuman, dan info unduhan",
                    "Release updates, announcements and download alerts"
                )
                enableLights(true)
                lightColor = context.color(R.color.flow_cyan)
                enableVibration(true)
            }
            nm.createNotificationChannel(channel)
        }

        fun showNotification(context: Context, title: String, body: String, tag: String) {
            ensureChannel(context)
            if (Build.VERSION.SDK_INT >= 33 &&
                context.checkSelfPermission(android.Manifest.permission.POST_NOTIFICATIONS) != PackageManager.PERMISSION_GRANTED
            ) {
                return
            }
            val launch = Intent(context, MainActivity::class.java).apply {
                flags = Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP
            }
            var flags = PendingIntent.FLAG_UPDATE_CURRENT
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                flags = flags or PendingIntent.FLAG_IMMUTABLE
            }
            val pending = PendingIntent.getActivity(context, tag.hashCode(), launch, flags)
            val notification = NotificationCompat.Builder(context, CHANNEL_ID)
                .setSmallIcon(R.drawable.ic_stat)
                .setColor(context.color(R.color.flow_cyan))
                .setContentTitle(title)
                .setContentText(body)
                .setStyle(NotificationCompat.BigTextStyle().bigText(body))
                .setAutoCancel(true)
                .setContentIntent(pending)
                .setPriority(NotificationCompat.PRIORITY_HIGH)
                .build()
            try {
                NotificationManagerCompat.from(context).notify(tag, 2001, notification)
            } catch (_: Throwable) {
            }
        }
    }
}

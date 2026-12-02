package com.example.notifications

import android.Manifest
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.os.Build
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.example.MainActivity
import com.example.R
import com.example.data.model.TurnMilestone

object TurnAlertNotifier {
    const val CHANNEL_ID = "queue_turn_alerts"
    private const val CHANNEL_NAME = "Queue Turn Alerts"
    private const val CHANNEL_DESCRIPTION =
        "Notifies you locally when you are next in line or being called to the counter."

    fun ensureChannel(context: Context) {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.O) {
            val manager = context.getSystemService(Context.NOTIFICATION_SERVICE) as? NotificationManager
                ?: return
            val existing = manager.getNotificationChannel(CHANNEL_ID)
            if (existing == null) {
                val channel = NotificationChannel(
                    CHANNEL_ID,
                    CHANNEL_NAME,
                    NotificationManager.IMPORTANCE_HIGH
                ).apply {
                    description = CHANNEL_DESCRIPTION
                    enableVibration(true)
                }
                manager.createNotificationChannel(channel)
            }
        }
    }

    fun hasNotificationPermission(context: Context): Boolean {
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.POST_NOTIFICATIONS
            ) == PackageManager.PERMISSION_GRANTED
        } else {
            true
        }
    }

    fun notifyTurnStatus(
        context: Context,
        ticketId: String,
        shopName: String,
        formattedToken: String,
        milestone: TurnMilestone,
        peopleAhead: Int
    ) {
        if (milestone == TurnMilestone.NONE) return
        if (!hasNotificationPermission(context)) return

        ensureChannel(context)

        val safeShop = shopName.ifBlank { "the shop" }
        val (title, body) = when (milestone) {
            TurnMilestone.NEXT_IN_LINE -> {
                val aheadLabel = if (peopleAhead == 1) "1 person ahead" else "$peopleAhead people ahead"
                "You're almost up at $safeShop!" to
                    "Token $formattedToken is next in line ($aheadLabel). Please head near the counter."
            }
            TurnMilestone.NOW_SERVING -> {
                "It's your turn at $safeShop!" to
                    "Token $formattedToken is now serving. Please proceed to the counter."
            }
            TurnMilestone.NONE -> return
        }

        val launchIntent = Intent(context, MainActivity::class.java).apply {
            flags = Intent.FLAG_ACTIVITY_SINGLE_TOP or Intent.FLAG_ACTIVITY_CLEAR_TOP
        }
        val pendingIntent = PendingIntent.getActivity(
            context,
            ticketId.hashCode(),
            launchIntent,
            PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE
        )

        val notification = NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(R.mipmap.ic_launcher)
            .setContentTitle(title)
            .setContentText(body)
            .setStyle(NotificationCompat.BigTextStyle().bigText(body))
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setCategory(NotificationCompat.CATEGORY_STATUS)
            .setAutoCancel(true)
            .setContentIntent(pendingIntent)
            .build()

        runCatching {
            NotificationManagerCompat.from(context)
                .notify(ticketId.hashCode(), notification)
        }
    }
}

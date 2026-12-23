package com.example.notification

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.util.Log
import androidx.core.app.NotificationManagerCompat

private const val ACTION_TAG = "NotificationAction"

class NotificationActionReceiver : BroadcastReceiver() {
    override fun onReceive(context: Context, intent: Intent) {
        val notificationId = intent.getIntExtra(EXTRA_NOTIFICATION_ID, -1)
        when (intent.action) {
            ACTION_DISMISS -> {
                if (notificationId >= 0) {
                    NotificationManagerCompat.from(context).cancel(notificationId)
                    Log.d(ACTION_TAG, "Dismissed notification id=$notificationId via action button.")
                }
            }
            ACTION_DISMISSED_SWIPE -> {
                Log.d(ACTION_TAG, "Notification id=$notificationId dismissed by user swipe.")
            }
        }
    }

    companion object {
        const val ACTION_DISMISS = "com.example.smartclass.ACTION_DISMISS_NOTIFICATION"
        const val ACTION_DISMISSED_SWIPE = "com.example.smartclass.ACTION_NOTIFICATION_SWIPED"
        const val EXTRA_NOTIFICATION_ID = "extra_notification_id"
    }
}

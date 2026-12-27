package com.driverprofitcalculator.app.capture

import android.Manifest
import android.annotation.SuppressLint
import android.app.Notification
import android.app.NotificationChannel
import android.app.NotificationManager
import android.app.PendingIntent
import android.content.Context
import android.content.pm.PackageManager
import android.os.Build
import android.util.Log
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import java.util.Locale

/**
 * Heads-up alert for the instant decision. Recommendation only: no action buttons, and it never
 * accepts or rejects a trip. It never requests permission; without POST_NOTIFICATIONS it posts nothing.
 * Sound and vibration follow the channel, which the driver can change in system settings.
 */
object InstantDecisionNotifier {
    const val CHANNEL_ID = "instant_offer_decisions"
    private const val TAG = "InstantDecision"

    @SuppressLint("MissingPermission")
    fun show(context: Context, payload: NormalizedNotificationPayload) {
        val decision = payload.instant ?: return
        val app = context.applicationContext
        if (!canPost(app)) {
            Log.i(TAG, "skipped: notifications not permitted state=${decision.state.wire}")
            return
        }
        ensureChannel(app)
        val startNanos = System.nanoTime()
        NotificationManagerCompat.from(app).notify(payload.notificationId.hashCode(), buildNotification(app, payload))
        val postMs = (System.nanoTime() - startNanos) / 1_000_000.0
        // Numbers and the state only. Never the notification text or any passenger data.
        Log.i(TAG, "state=${decision.state.wire} sincePostedMs=${decision.sincePostedMs} " +
            "decideMs=${decision.decideMs} postMs=$postMs")
    }

    private fun canPost(context: Context): Boolean {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU &&
            ContextCompat.checkSelfPermission(context, Manifest.permission.POST_NOTIFICATIONS) !=
            PackageManager.PERMISSION_GRANTED
        ) return false
        return NotificationManagerCompat.from(context).areNotificationsEnabled()
    }

    private fun ensureChannel(context: Context) {
        if (Build.VERSION.SDK_INT < Build.VERSION_CODES.O) return
        val manager = context.getSystemService(NotificationManager::class.java) ?: return
        if (manager.getNotificationChannel(CHANNEL_ID) != null) return
        manager.createNotificationChannel(
            NotificationChannel(CHANNEL_ID, "قرار العروض الفوري", NotificationManager.IMPORTANCE_HIGH).apply {
                description = "توصية فورية للعرض. القرار النهائي لك دائمًا."
                enableVibration(true)
            },
        )
    }

    private fun buildNotification(context: Context, payload: NormalizedNotificationPayload): Notification {
        val decision = payload.instant!!
        // Unknown values are shown as unknown, never as zero.
        val fare = payload.offer.fare.value?.let { formatMoney(it) } ?: "غير متوفر"
        val net = decision.netProfit?.let { formatMoney(it) } ?: "غير متوفر"
        val summary = "السعر: $fare ج.م · صافي الربح: $net ج.م"
        val launch = context.packageManager.getLaunchIntentForPackage(context.packageName)
        val contentIntent = launch?.let {
            PendingIntent.getActivity(
                context, 0, it, PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )
        }
        return NotificationCompat.Builder(context, CHANNEL_ID)
            .setSmallIcon(android.R.drawable.ic_dialog_info)
            .setContentTitle(decision.state.label)
            .setContentText(summary)
            .setStyle(NotificationCompat.BigTextStyle().bigText("$summary\n${decision.reason}"))
            .setPriority(NotificationCompat.PRIORITY_HIGH)
            .setCategory(NotificationCompat.CATEGORY_RECOMMENDATION)
            .setAutoCancel(true)
            .setContentIntent(contentIntent)
            .build()
    }

    private fun formatMoney(value: Double): String =
        String.format(Locale.US, "%.2f", value).replace('.', ',')
}

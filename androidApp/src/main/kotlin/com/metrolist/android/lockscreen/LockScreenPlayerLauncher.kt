/**
 * Metrolist Project (C) 2026
 * Licensed under GPL-3.0 | See git history for contributors
 */

package com.metrolist.android.lockscreen

import android.app.KeyguardManager
import android.app.PendingIntent
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.Build
import androidx.core.app.NotificationChannelCompat
import androidx.core.app.NotificationCompat
import androidx.core.app.NotificationManagerCompat
import androidx.core.content.ContextCompat
import com.metrolist.android.R
import com.metrolist.shared.settings.Settings
import timber.log.Timber

/**
 * Opens [LockScreenPlayerActivity] over the keyguard when the screen turns on while music is playing.
 *
 * Android blocks activity starts from the background, so the launch goes through a full-screen-intent
 * notification, which the system exempts. If that is not allowed, a direct start is attempted as a fallback.
 */
class LockScreenPlayerLauncher(
    private val context: Context,
    private val isPlaying: () -> Boolean,
) {
    private var registered = false

    private val receiver =
        object : BroadcastReceiver() {
            override fun onReceive(
                context: Context,
                intent: Intent,
            ) {
                if (intent.action == Intent.ACTION_SCREEN_ON) launchIfNeeded()
            }
        }

    fun register() {
        if (registered) return
        ContextCompat.registerReceiver(
            context,
            receiver,
            IntentFilter(Intent.ACTION_SCREEN_ON),
            ContextCompat.RECEIVER_NOT_EXPORTED,
        )
        registered = true
    }

    fun unregister() {
        if (!registered) return
        registered = false
        runCatching { context.unregisterReceiver(receiver) }
    }

    private fun launchIfNeeded() {
        if (!Settings.shared.lockScreenPlayer) return
        if (LockScreenPlayerActivity.isShowing) return
        if (!isPlaying()) return
        val keyguard = context.getSystemService(KeyguardManager::class.java) ?: return
        if (!keyguard.isKeyguardLocked) return

        val activityIntent =
            Intent(context, LockScreenPlayerActivity::class.java)
                .addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP or Intent.FLAG_ACTIVITY_NO_ANIMATION)

        // "Display over other apps" exempts the app from background activity start limits, so try it first.
        if (android.provider.Settings.canDrawOverlays(context) && startDirect(activityIntent)) return
        if (!postFullScreenNotification(activityIntent)) startDirect(activityIntent)
    }

    private fun startDirect(activityIntent: Intent): Boolean =
        runCatching { context.startActivity(activityIntent) }
            .onFailure { Timber.tag(TAG).d(it, "Direct lock screen player start was blocked") }
            .isSuccess

    private fun postFullScreenNotification(activityIntent: Intent): Boolean {
        val manager = NotificationManagerCompat.from(context)
        if (!manager.areNotificationsEnabled()) return false
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE && !manager.canUseFullScreenIntent()) return false

        manager.createNotificationChannel(
            NotificationChannelCompat
                .Builder(CHANNEL_ID, NotificationManagerCompat.IMPORTANCE_HIGH)
                .setName(context.getString(R.string.lock_screen_player_channel_name))
                .setSound(null, null)
                .setVibrationEnabled(false)
                .setShowBadge(false)
                .build(),
        )

        val pendingIntent =
            PendingIntent.getActivity(
                context,
                0,
                activityIntent,
                PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE,
            )
        val notification =
            NotificationCompat
                .Builder(context, CHANNEL_ID)
                .setSmallIcon(R.drawable.ic_notification)
                .setContentTitle(context.getString(R.string.lock_screen_player_channel_name))
                .setCategory(NotificationCompat.CATEGORY_TRANSPORT)
                .setPriority(NotificationCompat.PRIORITY_HIGH)
                .setVisibility(NotificationCompat.VISIBILITY_PUBLIC)
                .setSilent(true)
                .setAutoCancel(true)
                .setTimeoutAfter(NOTIFICATION_TIMEOUT_MS)
                .setContentIntent(pendingIntent)
                .setFullScreenIntent(pendingIntent, true)
                .build()

        return try {
            manager.notify(NOTIFICATION_ID, notification)
            true
        } catch (e: SecurityException) {
            Timber.tag(TAG).d(e, "Notification permission missing for the lock screen player")
            false
        }
    }

    companion object {
        private const val TAG = "LockScreenPlayer"
        private const val CHANNEL_ID = "lock_screen_player"
        const val NOTIFICATION_ID = 4711
        private const val NOTIFICATION_TIMEOUT_MS = 10_000L
    }
}

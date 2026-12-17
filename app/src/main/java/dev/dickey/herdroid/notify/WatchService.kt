package dev.dickey.herdroid.notify

import android.app.Notification
import android.app.PendingIntent
import android.app.Service
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.IBinder
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import dev.dickey.herdroid.HerdroidApp
import dev.dickey.herdroid.MainActivity
import dev.dickey.herdroid.R
import dev.dickey.herdroid.data.Machine
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.launch

/**
 * Keeps the process, and so the SSH connections, alive while a machine is saved and alerts are on. It owns nothing itself: the
 * connections and the [AlertEngine] live in the app container; this is the foreground-service handle that stops Android from
 * freeing them, plus the one quiet "Watching N machines" notification Android requires.
 *
 * Type `remoteMessaging`: the service holds a long-lived link to other machines and relays messages (agent status in, key
 * presses out). Unlike `dataSync` it has no daily time limit on Android 15, and unlike `specialUse` it needs no store declaration.
 */
class WatchService : Service() {
    private var job: Job? = null

    override fun onBind(intent: Intent?): IBinder? = null

    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        val c = (application as HerdroidApp).container
        AlertIds.channels(this)
        // Android 12+ refuses this when the system restarts the service from the background: give up quietly, the app keeps running and MainActivity asks again.
        try {
            ServiceCompat.startForeground(this, AlertIds.WATCH_NOTIFICATION, notification(c.connections.machines.value.count { !it.demo }), type())
        } catch (e: Exception) {
            stopSelf()
            return START_NOT_STICKY
        }
        if (job == null) job = c.scope.launch {
            c.connections.machines.map { ms -> ms.count { !it.demo } }.collect { n ->
                getSystemService(android.app.NotificationManager::class.java).notify(AlertIds.WATCH_NOTIFICATION, notification(n))
            }
        }
        return START_STICKY
    }

    private fun type(): Int = ServiceInfo.FOREGROUND_SERVICE_TYPE_REMOTE_MESSAGING

    private fun notification(n: Int): Notification =
        NotificationCompat.Builder(this, AlertIds.CHANNEL_WATCH)
            .setSmallIcon(R.drawable.ic_notify)
            .setContentTitle(AlertText.watching(n))
            .setOngoing(true)
            .setSilent(true)
            .setShowWhen(false)
            .setCategory(NotificationCompat.CATEGORY_SERVICE)
            .setForegroundServiceBehavior(NotificationCompat.FOREGROUND_SERVICE_IMMEDIATE)
            .setContentIntent(PendingIntent.getActivity(this, 0, Intent(this, MainActivity::class.java).addFlags(Intent.FLAG_ACTIVITY_NEW_TASK or Intent.FLAG_ACTIVITY_CLEAR_TOP), PendingIntent.FLAG_UPDATE_CURRENT or PendingIntent.FLAG_IMMUTABLE))
            .build()

    override fun onDestroy() {
        job?.cancel(); job = null
        // After the job: a collector that was mid-notify must not put the ongoing notification back.
        runCatching { getSystemService(android.app.NotificationManager::class.java).cancel(AlertIds.WATCH_NOTIFICATION) }
        super.onDestroy()
    }

    companion object {
        /** Whether there is anything to watch for: alerts are on and a real machine is not switched off ([off], by id). */
        fun wanted(machines: List<Machine>, alerts: Boolean, off: Set<String>): Boolean = alerts && machines.any { !it.demo && it.id !in off }

        /** Starts or stops the service. Android refuses to start a foreground service from the background: that is not an error here, the app just keeps running as before. */
        fun set(context: Context, on: Boolean) {
            val i = Intent(context, WatchService::class.java)
            if (on) runCatching { context.startForegroundService(i) } else context.stopService(i)
        }
    }
}

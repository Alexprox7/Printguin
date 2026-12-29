// SPDX-License-Identifier: AGPL-3.0-or-later
package io.github.alexprox7.printguin.service

import io.github.alexprox7.printguin.plural
import io.github.alexprox7.printguin.str
import android.app.*
import android.content.Context
import android.content.Intent
import android.content.pm.ServiceInfo
import android.os.IBinder
import androidx.core.app.NotificationCompat
import androidx.core.app.ServiceCompat
import io.github.alexprox7.printguin.App
import io.github.alexprox7.printguin.R
import io.github.alexprox7.printguin.print.JobState
import io.github.alexprox7.printguin.ui.MainActivity
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.collectLatest
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.flatMapLatest
import kotlinx.coroutines.flow.flowOf

const val CHANNEL = "stampa"

fun ensureChannel(c: Context) = c.getSystemService(NotificationManager::class.java)
    .createNotificationChannel(NotificationChannel(CHANNEL, str(R.string.print), NotificationManager.IMPORTANCE_DEFAULT).apply { setSound(null, null) })

private fun open(c: Context) = PendingIntent.getActivity(c, 0, Intent(c, MainActivity::class.java), PendingIntent.FLAG_IMMUTABLE)

/** L'esito di un documento stampato da solo, quando magari l'app non è davanti. */
fun announce(c: Context, text: String) {
    ensureChannel(c)
    c.getSystemService(NotificationManager::class.java).notify(text.hashCode(), NotificationCompat.Builder(c, CHANNEL).setSmallIcon(R.drawable.ic_print).setContentTitle(str(R.string.app_name)).setContentText(text)
        .setStyle(NotificationCompat.BigTextStyle().bigText(text)).setAutoCancel(true).setContentIntent(open(c)).build())
}

/** Tiene in vita la stampa a schermo spento, e l'attesa dei documenti in coda. Il lavoro sta in [App]. */
class JobService : Service() {
    private val scope = MainScope()
    private var watching = false
    override fun onBind(intent: Intent?): IBinder? = null
    override fun onDestroy() = scope.cancel()

    @OptIn(ExperimentalCoroutinesApi::class)
    override fun onStartCommand(intent: Intent?, flags: Int, startId: Int): Int {
        ensureChannel(this)
        val started = runCatching {
            ServiceCompat.startForeground(this, 1, note(str(R.string.preparing)), ServiceInfo.FOREGROUND_SERVICE_TYPE_CONNECTED_DEVICE)
        }.isSuccess
        if (!started) { stopSelf(); return START_NOT_STICKY }
        if (watching) return START_NOT_STICKY
        watching = true
        scope.launch {
            val app = application as App
            combine(app.job.flatMapLatest { it?.print?.state ?: flowOf(null) }, app.queue) { j, q -> j to q.size }.collectLatest { (j, waiting) ->
                val text = if (j is JobState.Running) j.waiting ?: str(R.string.sheet_of, j.sheet + 1, j.of) else if (waiting > 0) plural(R.plurals.queued, waiting) else null
                if (text == null) { stop(); return@collectLatest }
                getSystemService(NotificationManager::class.java).notify(1, note(text, j is JobState.Running))
                // Una stampante accesa in silenzio non si annuncia sempre: ogni tanto si va a vedere.
                while (j == null) { delay(45_000); app.printers.refresh() }
            }
        }
        return START_NOT_STICKY
    }

    private fun stop() { ServiceCompat.stopForeground(this, ServiceCompat.STOP_FOREGROUND_REMOVE); stopSelf() }

    private fun note(text: String, printing: Boolean = true): Notification = NotificationCompat.Builder(this, CHANNEL).setSmallIcon(R.drawable.ic_print)
        .setContentTitle(str(if (printing) R.string.printing_now else R.string.app_name)).setContentText(text).setOngoing(true).setOnlyAlertOnce(true)
        .setContentIntent(open(this)).build()
}

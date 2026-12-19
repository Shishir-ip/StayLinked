package com.shishir.staylinked.reminder

import android.content.Context
import android.os.Handler
import android.os.Looper
import com.shishir.staylinked.data.Repo
import com.shishir.staylinked.fcm.Notifier
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch
import java.util.concurrent.ConcurrentHashMap

/** In-process re-ask scheduler (companion foreground service keeps process alive). */
object ReminderScheduler {
    private val handler = Handler(Looper.getMainLooper())
    private val pending = ConcurrentHashMap<String, Runnable>()
    private val scope = CoroutineScope(Dispatchers.IO)

    fun schedule(ctx: Context, eventId: String, title: String, items: List<String>, minutes: Int, notifId: Int) {
        cancel(eventId)
        val appCtx = ctx.applicationContext
        val r = Runnable {
            pending.remove(eventId)
            val uid = Repo.uid
            if (uid == null) {
                Notifier.showReminder(appCtx, eventId, title, items, minutes, notifId)
                return@Runnable
            }
            scope.launch {
                val acked = runCatching {
                    Repo.events(uid).document(eventId).get().result
                        ?.getBoolean("ack") ?: false
                }.getOrDefault(false)
                if (!acked) {
                    Notifier.showReminder(appCtx, eventId, title, items, minutes, notifId)
                    schedule(appCtx, eventId, title, items, minutes, notifId)
                }
            }
        }
        pending[eventId] = r
        handler.postDelayed(r, minutes * 60_000L)
    }

    fun cancel(eventId: String) {
        pending.remove(eventId)?.let { handler.removeCallbacks(it) }
    }

    fun cancelAll() {
        pending.values.forEach { handler.removeCallbacks(it) }
        pending.clear()
    }
}
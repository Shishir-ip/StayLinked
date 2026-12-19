package com.shishir.staylinked.reminder

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.shishir.staylinked.data.Repo
import com.shishir.staylinked.fcm.Notifier
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

class ReminderReceiver : BroadcastReceiver() {
    override fun onReceive(ctx: Context, intent: Intent) {
        val eventId = intent.getStringExtra("eventId") ?: return
        val notifId = intent.getIntExtra("notifId", 0)
        when (intent.action) {
            ACTION_YES -> {
                Notifier.cancel(ctx, notifId)
                val uid = Repo.uid ?: return
                CoroutineScope(Dispatchers.IO).launch { runCatching { Repo.ackEvent(uid, eventId) } }
            }
            ACTION_SNOOZE -> {
                Notifier.cancel(ctx, notifId)
                val minutes = intent.getIntExtra("minutes", 10)
                val title = intent.getStringExtra("title") ?: "Did you take your things?"
                val items = intent.getStringArrayExtra("items")?.toList() ?: emptyList()
                ReminderScheduler.schedule(ctx, eventId, title, items, minutes, notifId)
            }
        }
    }

    companion object {
        const val ACTION_YES = "com.shishir.staylinked.YES"
        const val ACTION_SNOOZE = "com.shishir.staylinked.SNOOZE"
    }
}
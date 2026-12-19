package com.shishir.staylinked.fcm

import com.google.firebase.messaging.FirebaseMessagingService
import com.google.firebase.messaging.RemoteMessage
import com.shishir.staylinked.StayLinkedApp
import com.shishir.staylinked.core.Utils
import com.shishir.staylinked.data.Repo
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.launch

class FcmService : FirebaseMessagingService() {

    override fun onNewToken(token: String) {
        val uid = Repo.uid ?: return
        CoroutineScope(Dispatchers.IO).launch {
            runCatching {
                Repo.updateDevice(uid, Utils.deviceId(this@FcmService), mapOf("fcmToken" to token))
            }
        }
    }

    override fun onMessageReceived(message: RemoteMessage) {
        val data = message.data
        val title = data["title"] ?: message.notification?.title ?: "StayLinked"
        val body = data["body"] ?: message.notification?.body ?: ""
        when (data["type"]) {
            "broadcast" -> Notifier.showSimple(this, Notifier.CH_GENERAL, title, body)
            "update" -> Notifier.showSimple(this, Notifier.CH_UPDATES, title, body, open = "update")
            "clip" -> Notifier.showClip(this, data["hubName"] ?: "Home", data["clipId"] ?: "")
            "motion" -> Notifier.showMotion(this, data["hubName"] ?: "Home")
            else -> if (title.isNotBlank() && body.isNotBlank())
                Notifier.showSimple(this, Notifier.CH_GENERAL, title, body)
        }
    }
}
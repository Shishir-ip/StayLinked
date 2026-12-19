package com.shishir.staylinked

import android.app.Application
import android.app.NotificationChannel
import android.app.NotificationManager
import android.content.Context
import androidx.work.ExistingPeriodicWorkPolicy
import androidx.work.PeriodicWorkRequestBuilder
import androidx.work.WorkManager
import com.google.firebase.FirebaseApp
import com.shishir.staylinked.fcm.Notifier
import com.shishir.staylinked.work.CleanupWorker
import com.shishir.staylinked.work.UpdateWorker
import java.util.concurrent.TimeUnit

class StayLinkedApp : Application() {

    override fun onCreate() {
        super.onCreate()
        instance = this
        FirebaseApp.initializeApp(this)
        com.shishir.staylinked.core.CrashReporter.install()
        Notifier.createChannels(this)
        WorkManager.getInstance(this).enqueueUniquePeriodicWork(
            "clip-cleanup", ExistingPeriodicWorkPolicy.KEEP,
            PeriodicWorkRequestBuilder<CleanupWorker>(12, TimeUnit.HOURS).build()
        )
        WorkManager.getInstance(this).enqueueUniquePeriodicWork(
            "update-check", ExistingPeriodicWorkPolicy.KEEP,
            PeriodicWorkRequestBuilder<UpdateWorker>(24, TimeUnit.HOURS).build()
        )
    }

    companion object {
        lateinit var instance: StayLinkedApp
            private set
        val role: String get() = com.shishir.staylinked.core.DeviceRole.get(instance)
        val isHub: Boolean get() = role == com.shishir.staylinked.core.DeviceRole.HOST
        fun ctx(): Context = instance.applicationContext
    }
}
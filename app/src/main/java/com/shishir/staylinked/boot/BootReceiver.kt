package com.shishir.staylinked.boot

import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import com.shishir.staylinked.StayLinkedApp
import com.shishir.staylinked.data.Repo
import com.shishir.staylinked.service.CompanionService
import com.shishir.staylinked.service.HubService

class BootReceiver : BroadcastReceiver() {
    override fun onReceive(ctx: Context, intent: Intent) {
        if (intent.action != Intent.ACTION_BOOT_COMPLETED &&
            intent.action != Intent.ACTION_MY_PACKAGE_REPLACED) return
        if (Repo.uid == null) return
        if (StayLinkedApp.role.isEmpty()) return
        runCatching {
            if (StayLinkedApp.isHub) HubService.start(ctx) else CompanionService.start(ctx)
        }
    }
}
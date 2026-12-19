package com.shishir.staylinked

import android.content.Intent
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import com.shishir.staylinked.ui.AppViewModel
import com.shishir.staylinked.ui.MainScaffold
import com.shishir.staylinked.ui.auth.AuthScreen
import com.shishir.staylinked.ui.theme.StayLinkedTheme

class MainActivity : ComponentActivity() {
    private val vm: AppViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        handleOpen(intent)
        setContent {
            val settings by vm.settings.collectAsState()
            StayLinkedTheme(settings.theme) {
                val user by vm.user.collectAsState()
                val role by vm.role.collectAsState()
                when {
                    user == null -> AuthScreen(vm)
                    role.isEmpty() -> com.shishir.staylinked.ui.ModeSelectScreen(vm)
                    else -> MainScaffold(vm)
                }
            }
        }
    }

    override fun onNewIntent(intent: Intent) {
        super.onNewIntent(intent)
        handleOpen(intent)
    }

    private fun handleOpen(intent: Intent?) {
        when (intent?.getStringExtra("open")) {
            "clips" -> vm.requestNav("clips")
            "live" -> vm.requestNav("live")
            "reminders" -> vm.requestNav("reminders")
            "update" -> vm.checkUpdate(true)
        }
    }
}
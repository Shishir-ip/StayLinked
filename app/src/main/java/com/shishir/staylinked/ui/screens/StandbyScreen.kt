package com.shishir.staylinked.ui.screens

import android.app.Activity
import android.view.WindowManager
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.*
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.navigation.NavController
import com.shishir.staylinked.ui.AppViewModel
import com.shishir.staylinked.ui.components.LinkMark
import kotlinx.coroutines.delay
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Pure-black standby face. Services keep running; display can also be switched off with the power key. */
@Composable
fun StandbyScreen(vm: AppViewModel, nav: NavController) {
    val ctx = LocalContext.current
    var now by remember { mutableStateOf(Date()) }
    LaunchedEffect(Unit) {
        while (true) { now = Date(); delay(1000) }
    }
    DisposableEffect(Unit) {
        val window = (ctx as Activity).window
        window.addFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
        val prevBrightness = window.attributes.screenBrightness
        window.attributes = window.attributes.apply { screenBrightness = 0.02f }
        onDispose {
            window.clearFlags(WindowManager.LayoutParams.FLAG_KEEP_SCREEN_ON)
            window.attributes = window.attributes.apply { screenBrightness = prevBrightness }
        }
    }
    Box(
        Modifier.fillMaxSize().background(Color.Black).clickable { nav.popBackStack() },
        contentAlignment = Alignment.Center
    ) {
        Column(horizontalAlignment = Alignment.CenterHorizontally) {
            Text(
                SimpleDateFormat("hh:mm", Locale.getDefault()).format(now),
                color = Color.White.copy(alpha = 0.85f),
                fontSize = 84.sp,
                fontWeight = androidx.compose.ui.text.font.FontWeight.Thin
            )
            Text(
                SimpleDateFormat("EEEE, d MMMM", Locale.getDefault()).format(now),
                color = Color.White.copy(alpha = 0.4f),
                style = MaterialTheme.typography.bodyLarge
            )
            Spacer(Modifier.height(28.dp))
            LinkMark(Modifier.size(26.dp), color = Color.White.copy(alpha = 0.25f))
            Spacer(Modifier.height(10.dp))
            Text("Watching home · tap to exit", color = Color.White.copy(alpha = 0.25f),
                style = MaterialTheme.typography.labelSmall)
        }
    }
}
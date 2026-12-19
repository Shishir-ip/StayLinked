package com.shishir.staylinked.core

import android.util.Log
import com.shishir.staylinked.BuildConfig
import com.shishir.staylinked.data.Repo
import java.io.PrintWriter
import java.io.StringWriter
import java.util.Date

/**
 * Best-effort crash reporting to Firestore (users/{uid}/crashes) so failures
 * on real devices can be diagnosed without a USB cable.
 */
object CrashReporter {
    fun report(e: Throwable) {
        Log.e("SL-Crash", "Reporting error", e)
        try {
            val uid = Repo.uid ?: return
            val sw = StringWriter()
            e.printStackTrace(PrintWriter(sw))
            Repo.db.collection("users").document(uid).collection("crashes")
                .add(
                    mapOf(
                        "stack" to sw.toString().take(8000),
                        "version" to BuildConfig.VERSION_NAME,
                        "device" to android.os.Build.MODEL,
                        "android" to android.os.Build.VERSION.SDK_INT,
                        "at" to Date()
                    )
                )
        } catch (_: Throwable) {
        }
    }

    /** Install as the default uncaught handler; chains to the previous one. */
    fun install() {
        val prev = Thread.getDefaultUncaughtExceptionHandler()
        Thread.setDefaultUncaughtExceptionHandler { t, e ->
            Log.e("SL-Crash", "Uncaught exception on ${t.name}", e)
            runCatching {
                report(e)
                // Give Firestore a moment to flush the write before the process dies.
                Thread.sleep(1500)
            }
            prev?.uncaughtException(t, e)
        }
    }
}
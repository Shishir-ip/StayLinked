package com.shishir.staylinked.core

import android.content.Context

/**
 * Runtime device role for the single-app build.
 * "main" = Host (spare home phone), "companion" = carried phone, "" = not chosen yet.
 * Backed by SharedPreferences so services/receivers/workers can read it synchronously.
 */
object DeviceRole {
    const val HOST = "main"
    const val COMPANION = "companion"

    private const val FILE = "staylinked_role"
    private const val KEY = "role"

    @Volatile private var cached: String? = null

    fun get(ctx: Context): String =
        cached ?: ctx.getSharedPreferences(FILE, Context.MODE_PRIVATE)
            .getString(KEY, "")!!.also { cached = it }

    fun set(ctx: Context, role: String) {
        ctx.getSharedPreferences(FILE, Context.MODE_PRIVATE).edit().putString(KEY, role).apply()
        cached = role
    }

    fun isHub(ctx: Context): Boolean = get(ctx) == HOST
}

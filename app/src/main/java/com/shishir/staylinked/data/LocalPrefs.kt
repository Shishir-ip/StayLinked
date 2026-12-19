package com.shishir.staylinked.data

import android.content.Context
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.map

private val Context.dataStore by preferencesDataStore("staylinked_local")

/** Device-local preferences (not synced). */
class LocalPrefs(private val ctx: Context) {
    private val onboardingDone = booleanPreferencesKey("onboarding_done")
    private val deviceName = stringPreferencesKey("device_name")
    private val serviceEnabled = booleanPreferencesKey("service_enabled")
    private val standby = booleanPreferencesKey("standby")
    private val lastUpdateCheck = stringPreferencesKey("last_update_check")

    val onboardingDoneFlow: Flow<Boolean> = ctx.dataStore.data.map { it[onboardingDone] ?: false }
    val deviceNameFlow: Flow<String> = ctx.dataStore.data.map { it[deviceName] ?: "" }
    val serviceEnabledFlow: Flow<Boolean> = ctx.dataStore.data.map { it[serviceEnabled] ?: true }
    val standbyFlow: Flow<Boolean> = ctx.dataStore.data.map { it[standby] ?: false }

    suspend fun setOnboardingDone(v: Boolean) = ctx.dataStore.edit { it[onboardingDone] = v }.let {}
    suspend fun setDeviceName(v: String) = ctx.dataStore.edit { it[deviceName] = v }.let {}
    suspend fun setServiceEnabled(v: Boolean) = ctx.dataStore.edit { it[serviceEnabled] = v }.let {}
    suspend fun setStandby(v: Boolean) = ctx.dataStore.edit { it[standby] = v }.let {}
    suspend fun setLastUpdateCheck(v: String) = ctx.dataStore.edit { it[lastUpdateCheck] = v }.let {}
    suspend fun getLastUpdateCheck(): String? =
        ctx.dataStore.data.first()[lastUpdateCheck]
}
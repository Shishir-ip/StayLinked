package com.shishir.staylinked.ui

import android.app.Application
import android.bluetooth.BluetoothManager
import android.content.Context
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.auth.FirebaseUser
import com.google.firebase.messaging.FirebaseMessaging
import com.shishir.staylinked.BuildConfig
import com.shishir.staylinked.StayLinkedApp
import com.shishir.staylinked.auth.AuthManager
import com.shishir.staylinked.core.Utils
import com.shishir.staylinked.data.LocalPrefs
import com.shishir.staylinked.data.Repo
import com.shishir.staylinked.data.model.*
import com.shishir.staylinked.service.CompanionService
import com.shishir.staylinked.service.HubService
import com.shishir.staylinked.update.UpdateChecker
import kotlinx.coroutines.ExperimentalCoroutinesApi
import kotlinx.coroutines.flow.*
import kotlinx.coroutines.launch
import kotlinx.coroutines.tasks.await
import java.util.Date

@OptIn(ExperimentalCoroutinesApi::class)
class AppViewModel(app: Application) : AndroidViewModel(app) {
    val auth = AuthManager(app)
    val prefs = LocalPrefs(app)
    val isHub = StayLinkedApp.isHub

    private val _user = MutableStateFlow(FirebaseAuth.getInstance().currentUser)
    val user: StateFlow<FirebaseUser?> = _user.asStateFlow()

    private val uidFlow = _user.map { it?.uid }.distinctUntilChanged()

    val devices: StateFlow<List<DeviceInfo>> = uidFlow.flatMapLatest { uid ->
        if (uid == null) flowOf(emptyList()) else Repo.devicesFlow(uid)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val settings: StateFlow<SettingsDoc> = uidFlow.flatMapLatest { uid ->
        if (uid == null) flowOf(SettingsDoc()) else Repo.settingsFlow(uid)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), SettingsDoc())

    val reminders: StateFlow<List<Reminder>> = uidFlow.flatMapLatest { uid ->
        if (uid == null) flowOf(emptyList()) else Repo.remindersFlow(uid)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val clips: StateFlow<List<ClipMeta>> = uidFlow.flatMapLatest { uid ->
        if (uid == null) flowOf(emptyList()) else Repo.clipsFlow(uid)
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val events: StateFlow<List<EventDoc>> = uidFlow.flatMapLatest { uid ->
        if (uid == null) flowOf(emptyList())
        else Repo.eventsFlow(uid, Date(System.currentTimeMillis() - 24 * 3600 * 1000L))
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    private val _navRequest = MutableStateFlow<String?>(null)
    val navRequest: StateFlow<String?> = _navRequest.asStateFlow()

    private val _updateInfo = MutableStateFlow<UpdateChecker.UpdateInfo?>(null)
    val updateInfo: StateFlow<UpdateChecker.UpdateInfo?> = _updateInfo.asStateFlow()
    private val _showUpdateDialog = MutableStateFlow(false)
    val showUpdateDialog: StateFlow<Boolean> = _showUpdateDialog.asStateFlow()

    private val _toast = MutableStateFlow<String?>(null)
    val toast: StateFlow<String?> = _toast.asStateFlow()

    init {
        FirebaseAuth.getInstance().addAuthStateListener { fa ->
            val u = fa.currentUser
            _user.value = u
            if (u != null) onLoggedIn(u)
        }
        FirebaseAuth.getInstance().currentUser?.let { onLoggedIn(it) }
    }

    private var registeredFor: String? = null
    private fun onLoggedIn(u: FirebaseUser) {
        if (registeredFor == u.uid) return
        registeredFor = u.uid
        viewModelScope.launch {
            runCatching { Repo.ensureUser(u.uid, u.email, u.displayName) }
            val name = prefs.deviceNameFlow.first().ifBlank { Utils.deviceName() }
            val bleMac = runCatching {
                (getApplication<Application>().getSystemService(Context.BLUETOOTH_SERVICE) as BluetoothManager)
                    .adapter?.address ?: ""
            }.getOrDefault("")
            val token = runCatching { FirebaseMessaging.getInstance().token.await() }.getOrDefault("")
            runCatching {
                Repo.registerDevice(u.uid, DeviceInfo(
                    id = Utils.deviceId(getApplication()), uid = u.uid,
                    role = BuildConfig.ROLE, name = name, model = Utils.deviceName(),
                    appVersion = BuildConfig.VERSION_NAME, online = true, lastSeen = Date(),
                    fcmToken = token, battery = Utils.batteryPct(getApplication())
                ))
                Repo.devices(u.uid).document(Utils.deviceId(getApplication()))
                    .update("bleMac", bleMac)
            }
            runCatching { FirebaseMessaging.getInstance().subscribeToTopic("all_users") }
            if (prefs.serviceEnabledFlow.first()) startService()
            maybeAutoCheckUpdate()
        }
    }

    fun startService() {
        val ctx = getApplication<Application>()
        runCatching { if (isHub) HubService.start(ctx) else CompanionService.start(ctx) }
    }

    fun stopService() {
        val ctx = getApplication<Application>()
        runCatching { if (isHub) HubService.stop(ctx) else CompanionService.stop(ctx) }
    }

    fun saveSettings(transform: (SettingsDoc) -> SettingsDoc) {
        val uid = _user.value?.uid ?: return
        val next = transform(settings.value)
        viewModelScope.launch { runCatching { Repo.saveSettings(uid, next) } }
    }

    fun sendCommand(to: String, type: String, payload: Map<String, String> = emptyMap()) {
        val uid = _user.value?.uid ?: return
        viewModelScope.launch {
            runCatching { Repo.sendCommand(uid, Utils.deviceId(getApplication()), to, type, payload) }
        }
    }

    fun setCameraEnabled(hubId: String, on: Boolean) {
        val uid = _user.value?.uid ?: return
        viewModelScope.launch { runCatching { Repo.updateDevice(uid, hubId, mapOf("cameraEnabled" to on)) } }
    }

    fun saveReminder(r: Reminder) {
        val uid = _user.value?.uid ?: return
        viewModelScope.launch { runCatching { Repo.saveReminder(uid, r) } }
    }

    fun deleteReminder(id: String) {
        val uid = _user.value?.uid ?: return
        viewModelScope.launch { runCatching { Repo.deleteReminder(uid, id) } }
    }

    fun renameDevice(id: String, name: String) {
        val uid = _user.value?.uid ?: return
        viewModelScope.launch {
            runCatching { Repo.updateDevice(uid, id, mapOf("name" to name)) }
            if (id == Utils.deviceId(getApplication())) prefs.setDeviceName(name)
        }
    }

    fun setGrants(deviceId: String, allowAll: Boolean, allowed: List<String>) {
        val uid = _user.value?.uid ?: return
        viewModelScope.launch {
            runCatching { Repo.updateDevice(uid, deviceId, mapOf("allowAll" to allowAll, "allowed" to allowed)) }
        }
    }

    fun toast(msg: String) { _toast.value = msg }
    fun clearToast() { _toast.value = null }
    fun requestNav(route: String?) { _navRequest.value = route }

    fun checkUpdate(manual: Boolean) {
        viewModelScope.launch {
            val info = UpdateChecker.check()
            if (info != null) {
                _updateInfo.value = info
                _showUpdateDialog.value = true
            } else if (manual) {
                toast("You're on the latest version (${BuildConfig.VERSION_NAME})")
            }
            prefs.setLastUpdateCheck(System.currentTimeMillis().toString())
        }
    }

    private fun maybeAutoCheckUpdate() {
        if (!settings.value.autoUpdateCheck) return
        viewModelScope.launch {
            val last = prefs.getLastUpdateCheck()?.toLongOrNull() ?: 0L
            if (System.currentTimeMillis() - last > 12 * 3600 * 1000L) checkUpdate(false)
        }
    }

    fun dismissUpdateDialog() { _showUpdateDialog.value = false }

    fun signOut() {
        val uid = _user.value?.uid
        val ctx = getApplication<Application>()
        viewModelScope.launch {
            runCatching { if (uid != null) Repo.setOnline(uid, Utils.deviceId(ctx), false) }
            stopService()
            runCatching { FirebaseMessaging.getInstance().unsubscribeFromTopic("all_users") }
            auth.signOut()
            registeredFor = null
        }
    }
}
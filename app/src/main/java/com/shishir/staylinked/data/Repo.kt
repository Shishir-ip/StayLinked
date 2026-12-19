package com.shishir.staylinked.data

import com.google.firebase.auth.FirebaseAuth
import com.google.firebase.firestore.DocumentSnapshot
import com.google.firebase.firestore.FieldValue
import com.google.firebase.firestore.FirebaseFirestore
import com.google.firebase.firestore.Query
import com.google.firebase.firestore.SetOptions
import com.shishir.staylinked.data.model.*
import kotlinx.coroutines.channels.awaitClose
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.callbackFlow
import kotlinx.coroutines.tasks.await
import java.util.Date

object Repo {
    val db: FirebaseFirestore get() = FirebaseFirestore.getInstance()
    val auth: FirebaseAuth get() = FirebaseAuth.getInstance()
    val uid: String? get() = auth.currentUser?.uid

    private fun userDoc(uid: String) = db.collection("users").document(uid)
    fun devices(uid: String) = userDoc(uid).collection("devices")
    fun reminders(uid: String) = userDoc(uid).collection("reminders")
    fun clips(uid: String) = userDoc(uid).collection("clips")
    fun events(uid: String) = userDoc(uid).collection("events")
    fun commands(uid: String) = userDoc(uid).collection("commands")
    fun sessions(uid: String) = userDoc(uid).collection("sessions")
    fun settingsDoc(uid: String) = userDoc(uid).collection("settings").document("prefs")

    // ---------- settings ----------
    fun settingsFlow(uid: String): Flow<SettingsDoc> = callbackFlow {
        val reg = settingsDoc(uid).addSnapshotListener { snap, _ ->
            trySend(snap?.toObject(SettingsDoc::class.java) ?: SettingsDoc())
        }
        awaitClose { reg.remove() }
    }

    suspend fun saveSettings(uid: String, s: SettingsDoc) {
        settingsDoc(uid).set(s.copy(updatedAt = Date()), SetOptions.merge()).await()
    }

    suspend fun ensureUser(uid: String, email: String?, name: String?) {
        userDoc(uid).set(
            mapOf(
                "email" to (email ?: ""), "name" to (name ?: ""),
                "createdAt" to FieldValue.serverTimestamp(), "app" to "staylinked"
            ), SetOptions.merge()
        ).await()
    }

    // ---------- devices ----------
    fun devicesFlow(uid: String): Flow<List<DeviceInfo>> = callbackFlow {
        val reg = devices(uid).addSnapshotListener { snap, _ ->
            trySend(snap?.documents?.mapNotNull { it.toObject(DeviceInfo::class.java) } ?: emptyList())
        }
        awaitClose { reg.remove() }
    }

    suspend fun registerDevice(uid: String, d: DeviceInfo) {
        // Write identity/status fields ONLY. A full-POJO merge would reset
        // user-controlled fields (cameraEnabled, allowAll, allowed) on every launch.
        val fields = mapOf<String, Any?>(
            "id" to d.id, "uid" to d.uid, "role" to d.role, "name" to d.name,
            "model" to d.model, "appVersion" to d.appVersion, "online" to d.online,
            "lastSeen" to d.lastSeen, "fcmToken" to d.fcmToken, "battery" to d.battery
        )
        devices(uid).document(d.id).set(fields, SetOptions.merge()).await()
    }

    suspend fun heartbeat(uid: String, id: String, battery: Int) {
        devices(uid).document(id).update(
            mapOf("online" to true, "lastSeen" to Date(), "battery" to battery,
                "appVersion" to com.shishir.staylinked.BuildConfig.VERSION_NAME)
        ).await()
    }

    suspend fun setOnline(uid: String, id: String, online: Boolean) {
        devices(uid).document(id).update("online", online, "lastSeen", Date()).await()
    }

    suspend fun updateDevice(uid: String, id: String, fields: Map<String, Any?>) {
        devices(uid).document(id).update(fields).await()
    }

    // ---------- reminders ----------
    fun remindersFlow(uid: String): Flow<List<Reminder>> = callbackFlow {
        val reg = reminders(uid).addSnapshotListener { snap, _ ->
            trySend(snap?.documents?.mapNotNull { it.toObject(Reminder::class.java) } ?: emptyList())
        }
        awaitClose { reg.remove() }
    }

    suspend fun saveReminder(uid: String, r: Reminder): String {
        val id = r.id.ifEmpty { com.shishir.staylinked.core.Utils.newId() }
        reminders(uid).document(id).set(r.copy(id = id)).await()
        return id
    }

    suspend fun deleteReminder(uid: String, id: String) {
        reminders(uid).document(id).delete().await()
    }

    // ---------- events ----------
    suspend fun addEvent(uid: String, e: EventDoc): String {
        val id = e.id.ifEmpty { com.shishir.staylinked.core.Utils.newId() }
        events(uid).document(id).set(e.copy(id = id, createdAt = Date())).await()
        return id
    }

    fun eventsFlow(uid: String, since: Date): Flow<List<EventDoc>> = callbackFlow {
        val reg = events(uid).whereGreaterThan("createdAt", since)
            .orderBy("createdAt", Query.Direction.DESCENDING).limit(60)
            .addSnapshotListener { snap, _ ->
                trySend(snap?.documents?.mapNotNull { it.toObject(EventDoc::class.java) } ?: emptyList())
            }
        awaitClose { reg.remove() }
    }

    suspend fun ackEvent(uid: String, id: String) {
        events(uid).document(id).update("ack", true).await()
    }

    // ---------- commands ----------
    suspend fun sendCommand(uid: String, from: String, to: String, type: String, payload: Map<String, String> = emptyMap()): String {
        val id = com.shishir.staylinked.core.Utils.newId()
        commands(uid).document(id).set(
            CommandEvent(id = id, from = from, to = to, type = type, payload = payload, createdAt = Date())
        ).await()
        return id
    }

    fun commandsFlow(uid: String, myId: String): Flow<List<CommandEvent>> = callbackFlow {
        // No "since" filter: pending commands must still be processed after a
        // service restart (otherwise they stay pending forever).
        val reg = commands(uid).orderBy("createdAt", Query.Direction.DESCENDING).limit(50)
            .addSnapshotListener { snap, _ ->
                val list = snap?.documents?.mapNotNull { it.toObject(CommandEvent::class.java) }
                    ?.filter { (it.to == myId || it.to == "all") && it.status == "pending" } ?: emptyList()
                trySend(list)
            }
        awaitClose { reg.remove() }
    }

    suspend fun completeCommand(uid: String, id: String, result: String = "ok") {
        commands(uid).document(id).update("status", "done", "result", result).await()
    }

    // ---------- clips ----------
    fun clipsFlow(uid: String): Flow<List<ClipMeta>> = callbackFlow {
        val reg = clips(uid).orderBy("createdAt", Query.Direction.DESCENDING).limit(120)
            .addSnapshotListener { snap, _ ->
                trySend(snap?.documents?.mapNotNull { it.toObject(ClipMeta::class.java) } ?: emptyList())
            }
        awaitClose { reg.remove() }
    }

    suspend fun addClip(uid: String, c: ClipMeta) {
        clips(uid).document(c.id).set(c).await()
    }

    suspend fun expiredClips(uid: String): List<ClipMeta> =
        clips(uid).whereLessThan("expiresAt", Date()).get().await()
            .documents.mapNotNull { it.toObject(ClipMeta::class.java) }

    suspend fun deleteClip(uid: String, c: ClipMeta) {
        ClipStore.delete(uid, c)
    }

    // ---------- live sessions ----------
    suspend fun createSession(uid: String, s: SessionDoc) {
        sessions(uid).document(s.id).set(s).await()
    }

    fun sessionFlow(uid: String, id: String): Flow<SessionDoc?> = callbackFlow {
        val reg = sessions(uid).document(id).addSnapshotListener { snap, _ ->
            trySend(snap?.toObject(SessionDoc::class.java))
        }
        awaitClose { reg.remove() }
    }

    fun incomingSessionsFlow(uid: String, hubId: String): Flow<List<SessionDoc>> = callbackFlow {
        val reg = sessions(uid).whereEqualTo("hubId", hubId)
            .whereIn("status", listOf("offering", "active"))
            .addSnapshotListener { snap, _ ->
                trySend(snap?.documents?.mapNotNull { it.toObject(SessionDoc::class.java) } ?: emptyList())
            }
        awaitClose { reg.remove() }
    }

    suspend fun updateSession(uid: String, id: String, fields: Map<String, Any?>) {
        sessions(uid).document(id).update(fields).await()
    }

    suspend fun addCandidate(uid: String, sessionId: String, side: String, c: IceCandidateDoc) {
        sessions(uid).document(sessionId).collection(side).add(c).await()
    }

    fun candidatesFlow(uid: String, sessionId: String, side: String): Flow<List<IceCandidateDoc>> = callbackFlow {
        val reg = sessions(uid).document(sessionId).collection(side)
            .addSnapshotListener { snap, _ ->
                trySend(snap?.documents?.mapNotNull { it.toObject(IceCandidateDoc::class.java) } ?: emptyList())
            }
        awaitClose { reg.remove() }
    }

    suspend fun endSession(uid: String, id: String) {
        runCatching { sessions(uid).document(id).update("status", "ended").await() }
    }

    /** After a hub restart, sessions older than 2 min can never connect — end them. */
    suspend fun endStaleSessions(uid: String, hubId: String) {
        val cutoff = Date(System.currentTimeMillis() - 120_000)
        sessions(uid).whereEqualTo("hubId", hubId)
            .whereIn("status", listOf("offering", "active"))
            .get().await().documents.forEach { doc ->
                val s = doc.toObject(SessionDoc::class.java) ?: return@forEach
                if (s.createdAt.before(cutoff)) {
                    runCatching { doc.reference.update("status", "ended").await() }
                }
            }
    }
}
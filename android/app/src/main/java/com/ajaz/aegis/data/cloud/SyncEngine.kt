package com.ajaz.aegis.data.cloud

import android.content.Context
import android.content.SharedPreferences
import android.net.ConnectivityManager
import android.net.Network
import com.ajaz.aegis.data.auth.AuthRepository
import com.ajaz.aegis.data.local.ChatDao
import com.ajaz.aegis.data.local.ConversationEntity
import com.ajaz.aegis.data.local.MessageEntity
import com.ajaz.aegis.data.local.PendingOpEntity
import com.ajaz.aegis.data.prefs.SettingsStore
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Job
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.isActive
import kotlinx.coroutines.launch
import kotlinx.coroutines.sync.Mutex
import kotlinx.coroutines.sync.withLock
import kotlinx.coroutines.withTimeoutOrNull
import kotlinx.serialization.json.JsonArray
import kotlinx.serialization.json.JsonElement
import kotlinx.serialization.json.JsonNull
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlinx.serialization.json.contentOrNull
import kotlinx.serialization.json.put
import java.io.IOException
import java.time.Instant
import java.time.OffsetDateTime

enum class SyncState { Idle, Syncing, Offline, Error }
data class SyncStatus(val state: SyncState = SyncState.Idle, val pending: Int = 0, val lastSync: Long = 0)

/**
 * Offline-first sync between Room (local cache) and Supabase.
 *
 *  - Every local change is written to Room first, then queued in `pending_ops` (coalesced) and pushed in the background.
 *  - Pulls ask the server "what changed since my last look" using a SERVER timestamp, so edits uploaded late are still found.
 *  - Ids are stable uuids and uploads are upserts, so retries and restarts can never create duplicates.
 *  - Title/pin conflicts: the newest edit wins (enforced again in Postgres). Last activity only moves forward.
 *  - Only conversation titles and plain text messages are uploaded. Error bubbles, "thinking" steps, voice flags,
 *    model labels, attachments and temporary chats are never sent.
 */
class SyncEngine(
    context: Context,
    private val dao: ChatDao,
    private val rest: SupabaseRest,
    private val auth: AuthRepository,
    private val settings: SettingsStore,
    private val memory: MemoryRepository,
    private val scope: CoroutineScope
) {
    private val appContext = context.applicationContext
    val prefs: SharedPreferences = appContext.getSharedPreferences("aegis_sync", Context.MODE_PRIVATE)
    private val lock = Mutex()
    private val _status = MutableStateFlow(SyncStatus())
    val status: StateFlow<SyncStatus> = _status

    @Volatile var userId: String? = null
        private set
    @Volatile private var foreground = false
    private var retryDelay = 2_000L
    private var loop: Job? = null
    private var kickJob: Job? = null
    private var netCallback: ConnectivityManager.NetworkCallback? = null
    private val reconciled = HashMap<String, Long>()

    // ------------------------------------------------------------------ lifecycle

    /** Called once a verified session exists for [uid]. Prepares the cache for this user and starts syncing. */
    suspend fun start(uid: String) {
        if (userId == uid) { kick(); return }
        val owner = prefs.getString(K_OWNER, null)
        val legacy = owner == null
        if (owner != null && owner != uid) wipeLocal()             // never mix two accounts' data on one device
        prefs.edit().putString(K_OWNER, uid).apply()
        userId = uid

        // chats created before sign-in are claimed by this account and queued for upload
        val unowned = dao.unownedConversationIds()
        dao.claimUnowned(uid)
        unowned.forEach { enqueueConv(it, kickNow = false) }

        registerNetwork()
        loop?.cancel()
        loop = scope.launch { while (isActive) { delay(60_000); if (foreground) pull() } }
        scope.launch { syncNow(force = true, legacyProfile = legacy) }
    }

    fun stop() {
        userId = null
        loop?.cancel(); kickJob?.cancel()
        netCallback?.let { runCatching { (appContext.getSystemService(Context.CONNECTIVITY_SERVICE) as ConnectivityManager).unregisterNetworkCallback(it) } }
        netCallback = null
        _status.value = SyncStatus()
    }

    fun setForeground(on: Boolean) { foreground = on; if (on) kick() }

    /** Debounced flush + pull. Safe to call as often as needed. */
    fun kick(delayMs: Long = 300) {
        if (userId == null) return
        kickJob?.cancel()
        kickJob = scope.launch { delay(delayMs); syncNow() }
    }

    private fun registerNetwork() {
        if (netCallback != null) return
        val cm = appContext.getSystemService(Context.CONNECTIVITY_SERVICE) as? ConnectivityManager ?: return
        val cb = object : ConnectivityManager.NetworkCallback() {
            override fun onAvailable(network: Network) { retryDelay = 2_000L; kick(500) }
        }
        runCatching { cm.registerDefaultNetworkCallback(cb); netCallback = cb }
    }

    /** Explicit sign-out on this device: push what we can first. Returns true when nothing is left unsynced. */
    suspend fun flushForLogout(timeoutMs: Long = 4_000): Boolean {
        withTimeoutOrNull(timeoutMs) { lock.withLock { flushLocked() } }
        return dao.pendingCountOnce() == 0
    }

    /** Forget this user's cached data on the device (after sign-out or when another account signs in). */
    suspend fun wipeLocal() {
        dao.clearOps(); dao.deleteAll()
        prefs.edit().clear().apply()
        settings.clearProfile()
        memory.applyCloudEnabled(true)
        reconciled.clear()
    }

    // ------------------------------------------------------------------ queueing (called by ChatRepository)

    suspend fun enqueueConv(convId: Long, kickNow: Boolean = true) {
        val c = dao.conversationById(convId) ?: return
        if (c.temporary) return
        dao.putOp(PendingOpEntity(type = "conv", targetId = c.uuid, at = System.currentTimeMillis()))
        if (kickNow) kick()
    }

    suspend fun enqueueClear(conv: ConversationEntity, at: Long) {
        if (conv.temporary) return
        dao.deleteConvOp(conv.uuid)
        dao.putOp(PendingOpEntity(type = "clear", targetId = conv.uuid, at = at)); kick()
    }

    suspend fun enqueueDelete(conv: ConversationEntity) {
        if (conv.temporary) return
        dao.deleteOpsFor(conv.uuid)
        dao.putOp(PendingOpEntity(type = "convdel", targetId = conv.uuid, at = System.currentTimeMillis())); kick()
    }

    suspend fun enqueueMessageDelete(msg: MessageEntity, conv: ConversationEntity?) {
        if (conv?.temporary == true || msg.isError) return
        dao.putOp(PendingOpEntity(type = "msgdel", targetId = msg.uuid, convId = conv?.uuid, at = System.currentTimeMillis())); kick()
    }

    fun markProfileDirty() { prefs.edit().putBoolean(K_PROFILE_DIRTY, true).apply(); kick() }

    // ------------------------------------------------------------------ run

    suspend fun syncNow(force: Boolean = false, legacyProfile: Boolean = false) {
        if (userId == null) return
        lock.withLock {
            flushLocked()
            pullLocked(force)
            pullProfile(legacyProfile)
        }
    }

    suspend fun pull() { if (userId != null) lock.withLock { pullLocked(false) } }

    private suspend fun setState(state: SyncState, lastSync: Long = _status.value.lastSync) {
        _status.value = SyncStatus(state, dao.pendingCountOnce(), lastSync)
    }

    private suspend fun flushLocked() {
        val uid = userId ?: return
        try {
            if (dao.pendingCountOnce() > 0 || prefs.getBoolean(K_PROFILE_DIRTY, false)) setState(SyncState.Syncing)
            if (prefs.getBoolean(K_PROFILE_DIRTY, false)) pushProfile(uid)
            var failed = 0
            while (true) {
                val op = dao.ops().firstOrNull() ?: break
                try { runOp(uid, op); dao.deleteOp(op.id) }
                catch (e: CloudHttpException) { if (e.permanent) { dao.deleteOp(op.id); failed++ } else throw e }
            }
            retryDelay = 2_000L
            setState(if (failed > 0) SyncState.Error else SyncState.Idle, System.currentTimeMillis())
        } catch (e: AuthLostException) {
            setState(SyncState.Error)                                 // already signed out locally by the REST layer
        } catch (e: IOException) {
            setState(SyncState.Offline); scheduleRetry()
        } catch (e: CloudHttpException) {
            setState(SyncState.Error); scheduleRetry()
        }
    }

    private fun scheduleRetry() {
        retryDelay = (retryDelay * 2).coerceAtMost(60_000L)
        kick(retryDelay)
    }

    private suspend fun runOp(uid: String, op: PendingOpEntity) {
        when (op.type) {
            "conv" -> {
                val c = dao.conversationByUuid(op.targetId) ?: return
                if (c.temporary) return
                rest.upsert("conversations", JsonArray(listOf(convRow(uid, c))))
                while (true) {
                    val batch = dao.unsyncedMessages(c.id).take(BATCH)
                    if (batch.isEmpty()) break
                    rest.upsert("messages", JsonArray(batch.map { msgRow(uid, c, it) }))
                    batch.forEach { dao.markSyncedIfText(it.id, it.text) }
                    if (batch.size < BATCH) break
                }
            }
            "clear" -> {
                val c = dao.conversationByUuid(op.targetId) ?: return
                rest.upsert("conversations", JsonArray(listOf(convRow(uid, c, clearedAt = op.at))))
                rest.delete("messages", listOf("conversation_id" to "eq.${op.targetId}", "created_at" to "lte.${iso(op.at)}"))
            }
            "convdel" -> {
                rest.upsert("conversations", JsonArray(listOf(buildJsonObject {
                    put("id", op.targetId); put("user_id", uid); put("title", "Deleted")
                    put("deleted_at", iso(op.at)); put("meta_updated_at", iso(op.at)); put("updated_at", iso(op.at))
                })))
                rest.delete("messages", listOf("conversation_id" to "eq.${op.targetId}"))
            }
            "msgdel" -> rest.delete("messages", listOf("id" to "eq.${op.targetId}"))
        }
    }

    private fun convRow(uid: String, c: ConversationEntity, clearedAt: Long? = null) = buildJsonObject {
        put("id", c.uuid); put("user_id", uid); put("title", c.title.take(200)); put("pinned", c.pinned)
        put("created_at", iso(c.createdAt)); put("updated_at", iso(c.updatedAt)); put("meta_updated_at", iso(c.metaAt.takeIf { it > 0 } ?: c.updatedAt))
        if (clearedAt != null) put("cleared_at", iso(clearedAt))
    }

    /** The ONLY message fields ever uploaded: id, conversation, owner, role, text, time. */
    private fun msgRow(uid: String, c: ConversationEntity, m: MessageEntity) = buildJsonObject {
        put("id", m.uuid); put("conversation_id", c.uuid); put("user_id", uid)
        put("role", if (m.role == "user") "user" else "model"); put("content", m.text.take(MAX_TEXT)); put("created_at", iso(m.createdAt))
    }

    // ------------------------------------------------------------------ pull

    private suspend fun pullLocked(force: Boolean) {
        val uid = userId ?: return
        try {
            pagedPull("conversations", K_CUR_C, "*") { applyConversation(uid, it) }
            pagedPull("messages", K_CUR_M, "id,conversation_id,role,content,created_at,server_updated_at") { applyMessage(it) }
            setState(if (_status.value.state == SyncState.Error && dao.pendingCountOnce() > 0) SyncState.Error else SyncState.Idle, System.currentTimeMillis())
        } catch (e: AuthLostException) {
            setState(SyncState.Error)
        } catch (e: IOException) {
            setState(SyncState.Offline)
        } catch (e: CloudHttpException) {
            setState(SyncState.Error)
        }
    }

    private suspend fun pagedPull(table: String, cursorKey: String, select: String, apply: suspend (JsonObject) -> Unit) {
        var since: String? = prefs.getString(cursorKey, null)?.let { minus(it, 5) }
        var maxSeen: String? = prefs.getString(cursorKey, null)
        while (true) {
            val params = mutableListOf("select" to select, "order" to "server_updated_at.asc", "limit" to PAGE.toString())
            since?.let { params += "server_updated_at" to "gt.$it" }
            val rows = rest.select(table, params)
            if (rows.isEmpty()) break
            rows.forEach { (it as? JsonObject)?.let { o -> apply(o) } }
            val last = (rows.last() as? JsonObject)?.str("server_updated_at") ?: break
            if (maxSeen == null || parse(last) > parse(maxSeen)) maxSeen = last
            since = last
            if (rows.size < PAGE) break
        }
        maxSeen?.let { prefs.edit().putString(cursorKey, it).apply() }
    }

    private suspend fun applyConversation(uid: String, o: JsonObject) {
        val uuid = o.str("id") ?: return
        val local = dao.conversationByUuid(uuid)
        if (o.str("deleted_at") != null) {
            if (local != null) { dao.deleteOpsFor(uuid); dao.deleteConversation(local.id) }
            return
        }
        val meta = parse(o.str("meta_updated_at")); val upd = parse(o.str("updated_at"))
        val clr = o.str("cleared_at")?.let(::parse) ?: 0L
        if (local == null) {
            dao.insertConversation(
                ConversationEntity(
                    title = o.str("title") ?: "New conversation", createdAt = parse(o.str("created_at")).takeIf { it > 0 } ?: upd,
                    updatedAt = upd, pinned = (o["pinned"] as? JsonPrimitive)?.contentOrNull == "true", uuid = uuid,
                    ownerId = uid, metaAt = meta, clearedAt = clr
                )
            )
            return
        }
        if (meta > local.metaAt) dao.applyCloudMeta(local.id, o.str("title") ?: local.title, (o["pinned"] as? JsonPrimitive)?.contentOrNull == "true", meta)
        dao.bumpUpdatedAt(local.id, upd)
        if (clr > local.clearedAt) { dao.deleteMessagesUpTo(local.id, clr); dao.setClearedAt(local.id, clr) }
    }

    private suspend fun applyMessage(o: JsonObject) {
        val uuid = o.str("id") ?: return
        val conv = dao.conversationByUuid(o.str("conversation_id") ?: return) ?: return
        if (conv.temporary) return
        val created = parse(o.str("created_at"))
        if (conv.clearedAt > 0 && created <= conv.clearedAt) return
        val text = o.str("content").orEmpty()
        val have = dao.messageByUuid(uuid)
        if (have == null) {
            dao.insertMessage(
                MessageEntity(
                    conversationId = conv.id, role = if (o.str("role") == "user") "user" else "model", text = text,
                    createdAt = created, uuid = uuid, synced = true
                )
            )
        } else if (have.synced && have.text != text) dao.applyCloudText(have.id, text)   // unsynced local edits win
    }

    /** Aligns one conversation with the cloud when it is opened (picks up deletions/regenerations from other devices). */
    suspend fun openConversation(convId: Long) {
        if (userId == null) return
        val c = dao.conversationById(convId) ?: return
        if (c.temporary) return
        val now = System.currentTimeMillis()
        if (now - (reconciled[c.uuid] ?: 0L) < 20_000) return
        reconciled[c.uuid] = now
        try {
            lock.withLock {
                val rows = rest.select("messages", listOf("select" to "id,conversation_id,role,content,created_at", "conversation_id" to "eq.${c.uuid}", "order" to "created_at.asc", "limit" to "3000"))
                val cloudIds = rows.mapNotNull { (it as? JsonObject)?.str("id") }.toSet()
                dao.syncedMessages(c.id).filter { it.uuid !in cloudIds }.forEach { dao.deleteMessage(it.id) }
                rows.forEach { (it as? JsonObject)?.let { o -> applyMessage(o) } }
            }
        } catch (_: Exception) { /* offline: the cached copy is shown */ }
    }

    // ------------------------------------------------------------------ profile

    private suspend fun pullProfile(legacy: Boolean) {
        val uid = userId ?: return
        try {
            val rows = rest.select("profiles", listOf("select" to "display_name,profession,about,memory_enabled", "id" to "eq.$uid", "limit" to "1"))
            val o = rows.firstOrNull() as? JsonObject ?: return
            val name = o.str("display_name"); val prof = o.str("profession"); val about = o.str("about")
            val hasCloud = !name.isNullOrEmpty() || !prof.isNullOrEmpty() || !about.isNullOrEmpty()
            val dirty = prefs.getBoolean(K_PROFILE_DIRTY, false)
            if (hasCloud && !dirty) settings.applyCloudProfile(name.orEmpty(), prof.orEmpty(), about.orEmpty())
            else if (!hasCloud && legacy && settings.hasEditedProfile()) markProfileDirty()   // first sign-in: upload the local-only profile once
            memory.applyCloudEnabled((o["memory_enabled"] as? JsonPrimitive)?.contentOrNull != "false")
        } catch (_: Exception) { /* best effort */ }
    }

    private suspend fun pushProfile(uid: String) {
        val s = settings.current()
        val body = buildJsonObject {
            put("display_name", s.profileName.take(60)); put("profession", s.profession.take(100)); put("about", s.about.take(1500))
        }
        val updated = rest.patch("profiles", listOf("id" to "eq.$uid"), body)
        if (updated.isEmpty()) rest.upsert("profiles", JsonArray(listOf(buildJsonObject {
            put("id", uid); put("display_name", s.profileName.take(60)); put("profession", s.profession.take(100)); put("about", s.about.take(1500))
        })))
        prefs.edit().putBoolean(K_PROFILE_DIRTY, false).apply()
    }

    // ------------------------------------------------------------------ helpers

    private fun JsonObject.str(k: String): String? = (this[k] as? JsonPrimitive)?.takeIf { it !is JsonNull }?.contentOrNull
    private fun parse(s: String?): Long = s?.let { runCatching { OffsetDateTime.parse(it).toInstant().toEpochMilli() }.getOrNull() } ?: 0L
    private fun iso(ms: Long): String = Instant.ofEpochMilli(ms).toString()
    private fun minus(ts: String, seconds: Long): String = runCatching { OffsetDateTime.parse(ts).minusSeconds(seconds).toInstant().toString() }.getOrDefault(ts)

    private companion object {
        const val K_OWNER = "owner"; const val K_CUR_C = "cursor_c"; const val K_CUR_M = "cursor_m"; const val K_PROFILE_DIRTY = "profile_dirty"
        const val PAGE = 500; const val BATCH = 50; const val MAX_TEXT = 20_000
    }
}

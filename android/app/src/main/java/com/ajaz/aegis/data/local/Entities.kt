package com.ajaz.aegis.data.local

import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey
import java.util.UUID

@Entity(tableName = "conversations", indices = [Index(value = ["uuid"], unique = true)])
data class ConversationEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val title: String,
    val createdAt: Long,
    val updatedAt: Long,
    /** Pinned chats are listed first in the drawer. */
    val pinned: Boolean = false,
    /** Temporary chats are never listed, never synced, and are deleted on the next app start. */
    val temporary: Boolean = false,
    /** Stable cloud id (the same id the web app and Supabase use). */
    val uuid: String = UUID.randomUUID().toString(),
    /** Supabase user this cached conversation belongs to (null = created before sign-in, claimed on first login). */
    val ownerId: String? = null,
    /** Last time title/pinned changed (conflict resolution: newest edit wins). */
    val metaAt: Long = 0,
    /** Messages created at or before this time were cleared. */
    val clearedAt: Long = 0
)

@Entity(
    tableName = "messages",
    foreignKeys = [
        ForeignKey(
            entity = ConversationEntity::class,
            parentColumns = ["id"],
            childColumns = ["conversationId"],
            onDelete = ForeignKey.CASCADE
        )
    ],
    indices = [Index("conversationId"), Index(value = ["uuid"], unique = true)]
)
data class MessageEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val conversationId: Long,
    /** "user" or "model" (same role names the backend uses). */
    val role: String,
    val text: String,
    val modelLabel: String? = null,
    /** JSON list of ActivityEvent, exactly as returned by the backend. Local only, never synced. */
    val activityJson: String? = null,
    val isError: Boolean = false,
    val viaVoice: Boolean = false,
    val createdAt: Long,
    /** Legacy column. Always 0 now: attachment metadata is no longer stored anywhere. */
    val imageCount: Int = 0,
    val uuid: String = UUID.randomUUID().toString(),
    /** true once this exact text is known to be in the cloud. */
    val synced: Boolean = false
)

/** A change waiting to be pushed. (type, targetId) is unique, so repeated edits coalesce into one row. */
@Entity(tableName = "pending_ops", indices = [Index(value = ["type", "targetId"], unique = true)])
data class PendingOpEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    /** "conv" (metadata + any unsynced messages), "convdel", "clear", "msgdel" */
    val type: String,
    /** conversation uuid (or message uuid for "msgdel") */
    val targetId: String,
    val convId: String? = null,
    val at: Long
)

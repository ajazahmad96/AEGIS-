package com.ajaz.aegis.data.local

import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(tableName = "conversations")
data class ConversationEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val title: String,
    val createdAt: Long,
    val updatedAt: Long,
    /** Pinned chats are listed first in the drawer. */
    val pinned: Boolean = false,
    /** Temporary chats are never listed and are deleted on the next app start. */
    val temporary: Boolean = false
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
    indices = [Index("conversationId")]
)
data class MessageEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val conversationId: Long,
    /** "user" or "model" (same role names the backend uses). */
    val role: String,
    val text: String,
    val modelLabel: String? = null,
    /** JSON list of ActivityEvent, exactly as returned by the backend. */
    val activityJson: String? = null,
    val isError: Boolean = false,
    val viaVoice: Boolean = false,
    val createdAt: Long,
    /** Number of images attached to this user message (the images themselves are not stored). */
    val imageCount: Int = 0
)

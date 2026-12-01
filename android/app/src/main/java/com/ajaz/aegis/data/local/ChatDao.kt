package com.ajaz.aegis.data.local

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

@Dao
interface ChatDao {
    @Query("SELECT * FROM conversations WHERE temporary = 0 ORDER BY pinned DESC, updatedAt DESC")
    fun conversations(): Flow<List<ConversationEntity>>

    @Query("SELECT * FROM conversations WHERE temporary = 0 ORDER BY pinned DESC, updatedAt DESC")
    suspend fun conversationsOnce(): List<ConversationEntity>

    @Query("SELECT * FROM conversations WHERE id = :id")
    fun conversation(id: Long): Flow<ConversationEntity?>

    @Query("SELECT * FROM messages WHERE conversationId = :id ORDER BY createdAt ASC, id ASC")
    fun messages(id: Long): Flow<List<MessageEntity>>

    @Query("SELECT * FROM messages WHERE conversationId = :id ORDER BY createdAt ASC, id ASC")
    suspend fun messagesOnce(id: Long): List<MessageEntity>

    @Query("SELECT * FROM messages WHERE conversationId = :id AND isError = 0 ORDER BY createdAt DESC, id DESC LIMIT :limit")
    suspend fun recentNonError(id: Long, limit: Int): List<MessageEntity>

    @Insert
    suspend fun insertConversation(conversation: ConversationEntity): Long

    @Insert
    suspend fun insertMessage(message: MessageEntity): Long

    @Query("UPDATE conversations SET updatedAt = :time WHERE id = :id")
    suspend fun touch(id: Long, time: Long)

    @Query("UPDATE conversations SET title = :title, metaAt = :now WHERE id = :id")
    suspend fun rename(id: Long, title: String, now: Long)

    @Query("UPDATE conversations SET pinned = :pinned, metaAt = :now WHERE id = :id")
    suspend fun setPinned(id: Long, pinned: Boolean, now: Long)

    @Query("UPDATE messages SET text = :text, synced = 0 WHERE id = :messageId")
    suspend fun updateMessageText(messageId: Long, text: String)

    @Query("SELECT title FROM conversations WHERE id = :id")
    suspend fun title(id: Long): String?

    @Query("DELETE FROM messages WHERE conversationId = :id")
    suspend fun clearMessages(id: Long)

    @Query("UPDATE conversations SET clearedAt = :at, updatedAt = :at, metaAt = MAX(metaAt, :at) WHERE id = :id")
    suspend fun markCleared(id: Long, at: Long)

    @Query("DELETE FROM conversations WHERE id = :id")
    suspend fun deleteConversation(id: Long)

    @Query("DELETE FROM conversations")
    suspend fun deleteAll()

    @Query("DELETE FROM conversations WHERE temporary = 1")
    suspend fun deleteTemporary()

    @Query(
        "DELETE FROM messages WHERE isError = 1 AND id = " +
            "(SELECT id FROM messages WHERE conversationId = :id ORDER BY id DESC LIMIT 1)"
    )
    suspend fun deleteTrailingError(id: Long)

    @Query("DELETE FROM messages WHERE id = :messageId")
    suspend fun deleteMessage(messageId: Long)

    // ------------------------------------------------------------------ sync support
    @Query("SELECT * FROM conversations WHERE uuid = :uuid LIMIT 1")
    suspend fun conversationByUuid(uuid: String): ConversationEntity?

    @Query("SELECT * FROM conversations WHERE id = :id LIMIT 1")
    suspend fun conversationById(id: Long): ConversationEntity?

    @Query("SELECT * FROM messages WHERE id = :id LIMIT 1")
    suspend fun messageById(id: Long): MessageEntity?

    @Query("SELECT * FROM messages WHERE uuid = :uuid LIMIT 1")
    suspend fun messageByUuid(uuid: String): MessageEntity?

    @Query("SELECT * FROM messages WHERE conversationId = :convId AND synced = 0 AND isError = 0 ORDER BY createdAt ASC, id ASC")
    suspend fun unsyncedMessages(convId: Long): List<MessageEntity>

    @Query("SELECT * FROM messages WHERE conversationId = :convId AND synced = 1")
    suspend fun syncedMessages(convId: Long): List<MessageEntity>

    /** Marks a message synced only if its text did not change while the upload was running. */
    @Query("UPDATE messages SET synced = 1 WHERE id = :id AND text = :text")
    suspend fun markSyncedIfText(id: Long, text: String)

    @Query("SELECT id FROM conversations WHERE ownerId IS NULL AND temporary = 0")
    suspend fun unownedConversationIds(): List<Long>

    @Query("UPDATE conversations SET ownerId = :owner WHERE ownerId IS NULL AND temporary = 0")
    suspend fun claimUnowned(owner: String)

    @Query("UPDATE conversations SET title = :title, pinned = :pinned, metaAt = :metaAt WHERE id = :id")
    suspend fun applyCloudMeta(id: Long, title: String, pinned: Boolean, metaAt: Long)

    @Query("UPDATE conversations SET updatedAt = MAX(updatedAt, :updatedAt) WHERE id = :id")
    suspend fun bumpUpdatedAt(id: Long, updatedAt: Long)

    @Query("DELETE FROM messages WHERE conversationId = :id AND createdAt <= :at AND synced = 1")
    suspend fun deleteMessagesUpTo(id: Long, at: Long)

    @Query("UPDATE conversations SET clearedAt = :at WHERE id = :id")
    suspend fun setClearedAt(id: Long, at: Long)

    @Query("UPDATE messages SET text = :text, synced = 1 WHERE id = :id")
    suspend fun applyCloudText(id: Long, text: String)

    // ------------------------------------------------------------------ outbox
    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun putOp(op: PendingOpEntity): Long

    @Query("SELECT * FROM pending_ops ORDER BY id ASC")
    suspend fun ops(): List<PendingOpEntity>

    @Query("SELECT COUNT(*) FROM pending_ops")
    fun pendingCount(): Flow<Int>

    @Query("SELECT COUNT(*) FROM pending_ops")
    suspend fun pendingCountOnce(): Int

    @Query("SELECT COUNT(*) FROM pending_ops WHERE type = :type AND targetId = :target")
    suspend fun hasOp(type: String, target: String): Int

    @Query("DELETE FROM pending_ops WHERE id = :id")
    suspend fun deleteOp(id: Long)

    @Query("DELETE FROM pending_ops WHERE targetId = :uuid OR convId = :uuid")
    suspend fun deleteOpsFor(uuid: String)

    @Query("DELETE FROM pending_ops WHERE type = 'conv' AND targetId = :uuid")
    suspend fun deleteConvOp(uuid: String)

    @Query("DELETE FROM pending_ops")
    suspend fun clearOps()
}

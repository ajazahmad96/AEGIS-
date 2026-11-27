package com.ajaz.aegis.data.local

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

@Dao
interface ChatDao {
    @Query("SELECT * FROM conversations ORDER BY updatedAt DESC")
    fun conversations(): Flow<List<ConversationEntity>>

    @Query("SELECT * FROM messages WHERE conversationId = :id ORDER BY id ASC")
    fun messages(id: Long): Flow<List<MessageEntity>>

    @Query("SELECT * FROM messages WHERE conversationId = :id AND isError = 0 ORDER BY id DESC LIMIT :limit")
    suspend fun recentNonError(id: Long, limit: Int): List<MessageEntity>

    @Insert
    suspend fun insertConversation(conversation: ConversationEntity): Long

    @Insert
    suspend fun insertMessage(message: MessageEntity): Long

    @Query("UPDATE conversations SET updatedAt = :time WHERE id = :id")
    suspend fun touch(id: Long, time: Long)

    @Query("UPDATE conversations SET title = :title WHERE id = :id")
    suspend fun rename(id: Long, title: String)

    @Query("SELECT title FROM conversations WHERE id = :id")
    suspend fun title(id: Long): String?

    @Query("DELETE FROM conversations WHERE id = :id")
    suspend fun deleteConversation(id: Long)

    @Query("DELETE FROM conversations")
    suspend fun deleteAll()

    @Query(
        "DELETE FROM messages WHERE isError = 1 AND id = " +
            "(SELECT id FROM messages WHERE conversationId = :id ORDER BY id DESC LIMIT 1)"
    )
    suspend fun deleteTrailingError(id: Long)
}

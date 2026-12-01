package com.ajaz.aegis.data.local

import androidx.room.Database
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

@Database(
    entities = [ConversationEntity::class, MessageEntity::class, PendingOpEntity::class],
    version = 3,
    exportSchema = false
)
abstract class AppDatabase : RoomDatabase() {
    abstract fun chatDao(): ChatDao

    companion object {
        /** v1 -> v2: pinned + temporary conversations, image count on messages. Existing chats are kept. */
        val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE conversations ADD COLUMN pinned INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE conversations ADD COLUMN temporary INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE messages ADD COLUMN imageCount INTEGER NOT NULL DEFAULT 0")
            }
        }

        /** SQL that produces a random RFC-4122 v4 uuid (evaluated per row). */
        private const val UUID_SQL =
            "lower(hex(randomblob(4)) || '-' || hex(randomblob(2)) || '-4' || substr(hex(randomblob(2)),2) || '-' || " +
                "substr('89ab', abs(random()) % 4 + 1, 1) || substr(hex(randomblob(2)),2) || '-' || hex(randomblob(6)))"

        /**
         * v2 -> v3: cloud sync. Nothing is deleted: every existing conversation and message gets a stable
         * uuid and stays on the device (ownerId = NULL until the user signs in and claims them).
         * Also erases the legacy per-message attachment counter.
         */
        val MIGRATION_2_3 = object : Migration(2, 3) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE conversations ADD COLUMN uuid TEXT NOT NULL DEFAULT ''")
                db.execSQL("ALTER TABLE conversations ADD COLUMN ownerId TEXT")
                db.execSQL("ALTER TABLE conversations ADD COLUMN metaAt INTEGER NOT NULL DEFAULT 0")
                db.execSQL("ALTER TABLE conversations ADD COLUMN clearedAt INTEGER NOT NULL DEFAULT 0")
                db.execSQL("UPDATE conversations SET uuid = $UUID_SQL")
                db.execSQL("UPDATE conversations SET metaAt = updatedAt")
                db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS `index_conversations_uuid` ON `conversations` (`uuid`)")

                db.execSQL("ALTER TABLE messages ADD COLUMN uuid TEXT NOT NULL DEFAULT ''")
                db.execSQL("ALTER TABLE messages ADD COLUMN synced INTEGER NOT NULL DEFAULT 0")
                db.execSQL("UPDATE messages SET uuid = $UUID_SQL")
                db.execSQL("UPDATE messages SET imageCount = 0")
                db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS `index_messages_uuid` ON `messages` (`uuid`)")

                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `pending_ops` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, " +
                        "`type` TEXT NOT NULL, `targetId` TEXT NOT NULL, `convId` TEXT, `at` INTEGER NOT NULL)"
                )
                db.execSQL("CREATE UNIQUE INDEX IF NOT EXISTS `index_pending_ops_type_targetId` ON `pending_ops` (`type`, `targetId`)")
            }
        }
    }
}

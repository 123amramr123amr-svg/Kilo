package com.personalaiagent.data.local

import androidx.room.Database
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

@Database(
    entities = [
        ProviderEntity::class,
        ModelEntity::class,
        ConversationEntity::class,
        MessageEntity::class,
        TaskRunEntity::class,
        TaskStepEntity::class,
        TeamRoleEntity::class,
        PromptEntity::class,
        ScheduleEntity::class,
    ],
    version = 3,
    exportSchema = true,
)
abstract class AppDatabase : RoomDatabase() {
    abstract fun providerDao(): ProviderDao
    abstract fun modelDao(): ModelDao
    abstract fun conversationDao(): ConversationDao
    abstract fun messageDao(): MessageDao
    abstract fun taskDao(): TaskDao
    abstract fun teamRoleDao(): TeamRoleDao
    abstract fun promptDao(): PromptDao
    abstract fun scheduleDao(): ScheduleDao

    companion object {
        /**
         * v1 → v2: the team table. Additive only, so an existing install keeps its
         * providers, keys, chats and task log instead of being wiped.
         */
        val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `team_roles` (" +
                        "`id` TEXT NOT NULL, `name` TEXT NOT NULL, `emoji` TEXT NOT NULL, " +
                        "`instructions` TEXT NOT NULL, `kind` TEXT NOT NULL, " +
                        "`baseUrl` TEXT NOT NULL, `modelId` TEXT NOT NULL, " +
                        "`enabled` INTEGER NOT NULL DEFAULT 1, " +
                        "`position` INTEGER NOT NULL DEFAULT 0, " +
                        "PRIMARY KEY(`id`))",
                )
            }
        }

        /**
         * v2 → v3: the prompt library and the daily schedules. Additive again — no
         * existing table is touched, so an install keeps every chat and key.
         *
         * Three prompts are seeded here rather than in app code: a seed in a
         * migration runs exactly once, so deleting one never brings it back.
         */
        val MIGRATION_2_3 = object : Migration(2, 3) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `prompts` (" +
                        "`id` TEXT NOT NULL, `title` TEXT NOT NULL, `body` TEXT NOT NULL, " +
                        "`createdAt` INTEGER NOT NULL, PRIMARY KEY(`id`))",
                )
                db.execSQL(
                    "CREATE TABLE IF NOT EXISTS `schedules` (" +
                        "`id` TEXT NOT NULL, `title` TEXT NOT NULL, `prompt` TEXT NOT NULL, " +
                        "`hour` INTEGER NOT NULL, `minute` INTEGER NOT NULL, " +
                        // No SQL DEFAULT: the entity declares none, and Room compares
                        // the migrated schema against the entity — a stray DEFAULT is a
                        // crash on first open after an update.
                        "`enabled` INTEGER NOT NULL, `lastRunAt` INTEGER, " +
                        "`lastStatus` TEXT, PRIMARY KEY(`id`))",
                )
                val now = System.currentTimeMillis()
                db.execSQL(
                    "INSERT OR IGNORE INTO `prompts` (`id`,`title`,`body`,`createdAt`) VALUES " +
                        "('seed-summary','لخّص','لخّص لي النص اللي هكتبه تحت في نقاط قصيرة وواضحة.','$now')," +
                        "('seed-review','مراجعة','راجع الكود/النص ده وطلّع المشاكل الحقيقية بس، مع إصلاح مقترح لكل واحدة.','$now')," +
                        "('seed-translate','ترجمة','اترجم النص ده للعربية بأسلوب طبيعي مش حرفي.','$now')",
                )
            }
        }
    }
}

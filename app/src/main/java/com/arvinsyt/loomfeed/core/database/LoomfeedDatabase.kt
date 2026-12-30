package com.arvinsyt.loomfeed.core.database

import android.content.Context
import androidx.room3.DaoReturnTypeConverters
import androidx.room3.Database
import androidx.room3.Room
import androidx.room3.RoomDatabase
import androidx.room3.migration.Migration
import androidx.room3.paging.PagingSourceDaoReturnTypeConverter
import androidx.sqlite.SQLiteConnection
import androidx.sqlite.driver.bundled.BundledSQLiteDriver
import androidx.sqlite.execSQL
import com.arvinsyt.loomfeed.core.model.DispatcherProvider

@Database(
    entities = [
        FolderEntity::class,
        FeedEntity::class,
        ArticleEntity::class,
        PurgedArticleEntity::class,
        ArticleFtsEntity::class,
    ],
    version = 4,
    exportSchema = true,
)
@DaoReturnTypeConverters(PagingSourceDaoReturnTypeConverter::class)
abstract class LoomfeedDatabase : RoomDatabase() {

    abstract fun folderDao(): FolderDao

    abstract fun feedDao(): FeedDao

    abstract fun articleDao(): ArticleDao

    abstract fun purgedArticleDao(): PurgedArticleDao

    abstract fun articleFtsDao(): ArticleFtsDao

    companion object {
        const val DATABASE_NAME = "loomfeed.db"

        val MIGRATION_1_2: Migration = object : Migration(1, 2) {
            override suspend fun migrate(connection: SQLiteConnection) {
                connection.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `feeds` (
                        `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        `canonical_url` TEXT NOT NULL,
                        `site_url` TEXT,
                        `remote_title` TEXT NOT NULL,
                        `custom_title` TEXT,
                        `folder_id` INTEGER,
                        `favicon_url` TEXT,
                        `etag` TEXT,
                        `last_modified` TEXT,
                        `feed_status` TEXT NOT NULL,
                        `consecutive_failures` INTEGER NOT NULL,
                        `last_error_code` TEXT,
                        `last_error_summary` TEXT,
                        `last_error_detail` TEXT,
                        `backoff_until` INTEGER,
                        `last_synced_at` INTEGER,
                        `last_success_sync_at` INTEGER,
                        `created_at` INTEGER NOT NULL
                    )
                    """.trimIndent(),
                )
                connection.execSQL(
                    "CREATE UNIQUE INDEX IF NOT EXISTS `index_feeds_canonical_url` ON `feeds` (`canonical_url`)",
                )
                connection.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `articles` (
                        `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        `feed_id` INTEGER,
                        `origin_feed_title` TEXT,
                        `origin_canonical_url` TEXT,
                        `origin_site_url` TEXT,
                        `remote_id` TEXT,
                        `canonical_link` TEXT,
                        `content_fingerprint` TEXT NOT NULL,
                        `title` TEXT NOT NULL,
                        `author` TEXT,
                        `summary` TEXT NOT NULL,
                        `body_html` TEXT NOT NULL,
                        `body_plain_text` TEXT NOT NULL,
                        `cover_image_url` TEXT,
                        `published_at` INTEGER,
                        `fetched_at` INTEGER NOT NULL,
                        `effective_date` INTEGER NOT NULL,
                        `is_read` INTEGER NOT NULL,
                        `read_at` INTEGER,
                        `is_starred` INTEGER NOT NULL,
                        `starred_at` INTEGER,
                        `reading_progress_block_index` INTEGER NOT NULL,
                        `reading_progress_block_offset` REAL NOT NULL,
                        FOREIGN KEY(`feed_id`) REFERENCES `feeds`(`id`) ON UPDATE NO ACTION ON DELETE SET NULL
                    )
                    """.trimIndent(),
                )
                connection.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_articles_effective_date` ON `articles` (`effective_date` DESC)",
                )
                connection.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_articles_is_read_effective_date` ON `articles` (`is_read` ASC, `effective_date` DESC)",
                )
                connection.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_articles_is_starred_starred_at` ON `articles` (`is_starred` ASC, `starred_at` DESC)",
                )
                connection.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_articles_feed_id_remote_id` ON `articles` (`feed_id`, `remote_id`)",
                )
                connection.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_articles_feed_id_canonical_link` ON `articles` (`feed_id`, `canonical_link`)",
                )
                connection.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_articles_feed_id_content_fingerprint` ON `articles` (`feed_id`, `content_fingerprint`)",
                )
                connection.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_articles_is_read_is_starred_read_at` ON `articles` (`is_read`, `is_starred`, `read_at`)",
                )
            }
        }

        val MIGRATION_2_3: Migration = object : Migration(2, 3) {
            override suspend fun migrate(connection: SQLiteConnection) {
                connection.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `folders` (
                        `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        `name` TEXT NOT NULL,
                        `normalized_name` TEXT NOT NULL,
                        `created_at` INTEGER NOT NULL
                    )
                    """.trimIndent(),
                )
                connection.execSQL(
                    "CREATE UNIQUE INDEX IF NOT EXISTS `index_folders_normalized_name` ON `folders` (`normalized_name`)",
                )
                connection.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `feeds_new` (
                        `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        `canonical_url` TEXT NOT NULL,
                        `site_url` TEXT,
                        `remote_title` TEXT NOT NULL,
                        `custom_title` TEXT,
                        `folder_id` INTEGER,
                        `favicon_url` TEXT,
                        `etag` TEXT,
                        `last_modified` TEXT,
                        `feed_status` TEXT NOT NULL,
                        `consecutive_failures` INTEGER NOT NULL,
                        `last_error_code` TEXT,
                        `last_error_summary` TEXT,
                        `last_error_detail` TEXT,
                        `backoff_until` INTEGER,
                        `last_synced_at` INTEGER,
                        `last_success_sync_at` INTEGER,
                        `created_at` INTEGER NOT NULL,
                        FOREIGN KEY(`folder_id`) REFERENCES `folders`(`id`) ON UPDATE NO ACTION ON DELETE SET NULL
                    )
                    """.trimIndent(),
                )
                connection.execSQL(
                    """
                    INSERT INTO `feeds_new` (
                        `id`, `canonical_url`, `site_url`, `remote_title`, `custom_title`, `folder_id`,
                        `favicon_url`, `etag`, `last_modified`, `feed_status`, `consecutive_failures`,
                        `last_error_code`, `last_error_summary`, `last_error_detail`, `backoff_until`,
                        `last_synced_at`, `last_success_sync_at`, `created_at`
                    )
                    SELECT
                        `id`, `canonical_url`, `site_url`, `remote_title`, `custom_title`, NULL,
                        `favicon_url`, `etag`, `last_modified`, `feed_status`, `consecutive_failures`,
                        `last_error_code`, `last_error_summary`, `last_error_detail`, `backoff_until`,
                        `last_synced_at`, `last_success_sync_at`, `created_at`
                    FROM `feeds`
                    """.trimIndent(),
                )
                connection.execSQL("DROP TABLE `feeds`")
                connection.execSQL("ALTER TABLE `feeds_new` RENAME TO `feeds`")
                connection.execSQL(
                    "CREATE UNIQUE INDEX IF NOT EXISTS `index_feeds_canonical_url` ON `feeds` (`canonical_url`)",
                )
                connection.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_feeds_folder_id` ON `feeds` (`folder_id`)",
                )
            }
        }

        val MIGRATION_3_4: Migration = object : Migration(3, 4) {
            override suspend fun migrate(connection: SQLiteConnection) {
                connection.execSQL(
                    """
                    CREATE TABLE IF NOT EXISTS `purged_articles` (
                        `id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL,
                        `feed_id` INTEGER NOT NULL,
                        `remote_id` TEXT,
                        `canonical_link` TEXT,
                        `content_fingerprint` TEXT NOT NULL,
                        `purged_at` INTEGER NOT NULL,
                        FOREIGN KEY(`feed_id`) REFERENCES `feeds`(`id`) ON UPDATE NO ACTION ON DELETE CASCADE
                    )
                    """.trimIndent(),
                )
                connection.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_purged_articles_feed_id_remote_id` ON `purged_articles` (`feed_id`, `remote_id`)",
                )
                connection.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_purged_articles_feed_id_canonical_link` ON `purged_articles` (`feed_id`, `canonical_link`)",
                )
                connection.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_purged_articles_feed_id_content_fingerprint` ON `purged_articles` (`feed_id`, `content_fingerprint`)",
                )
                connection.execSQL(
                    "CREATE INDEX IF NOT EXISTS `index_purged_articles_feed_id_purged_at` ON `purged_articles` (`feed_id`, `purged_at`)",
                )
            }
        }

        fun create(
            context: Context,
            dispatcherProvider: DispatcherProvider,
        ): LoomfeedDatabase =
            Room.databaseBuilder<LoomfeedDatabase>(
                context = context.applicationContext,
                name = DATABASE_NAME,
            )
                .setDriver(BundledSQLiteDriver())
                .addMigrations(MIGRATION_1_2, MIGRATION_2_3, MIGRATION_3_4)
                .setQueryCoroutineContext(dispatcherProvider.io)
                .build()
    }
}

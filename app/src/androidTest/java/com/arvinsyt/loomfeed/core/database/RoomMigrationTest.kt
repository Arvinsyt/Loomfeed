package com.arvinsyt.loomfeed.core.database

import androidx.room3.testing.MigrationTestHelper
import androidx.sqlite.driver.bundled.BundledSQLiteDriver
import androidx.sqlite.execSQL
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class RoomMigrationTest {

    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val dbFile = instrumentation.targetContext.getDatabasePath(TEST_DB_NAME)

    @get:Rule
    val helper = MigrationTestHelper(
        instrumentation = instrumentation,
        file = dbFile,
        driver = BundledSQLiteDriver(),
        databaseClass = LoomfeedDatabase::class,
    )

    @Before
    fun cleanDatabaseFile() {
        instrumentation.targetContext.deleteDatabase(TEST_DB_NAME)
    }

    @Test
    fun migrate1To2_createsFeedsAndArticlesSchemaWhilePreservingExistingFtsRows() = runTest {
        helper.createDatabase(1).use { connection ->
            connection.execSQL(
                """
                INSERT INTO article_fts (rowid, title_tokens, feed_title_tokens, author_tokens, body_tokens)
                VALUES (1, '迁 移 测 试', '织 语', '林 墨', '保 留 既 有 索 引')
                """.trimIndent(),
            )
        }

        helper.runMigrationsAndValidate(
            version = 2,
            migrations = listOf(LoomfeedDatabase.MIGRATION_1_2),
        ).use { connection ->
            connection.prepare("SELECT COUNT(*) FROM article_fts WHERE article_fts MATCH '迁'").use { stmt ->
                stmt.step()
                assertEquals(1L, stmt.getLong(0))
            }

            connection.execSQL(
                """
                INSERT INTO feeds (canonical_url, remote_title, feed_status, consecutive_failures, created_at)
                VALUES ('https://example.com/feed.xml', '测试源', 'HEALTHY', 0, 1000)
                """.trimIndent(),
            )
            connection.prepare("SELECT COUNT(*) FROM feeds").use { stmt ->
                stmt.step()
                assertEquals(1L, stmt.getLong(0))
            }
        }
    }

    @Test
    fun migrate2To3_addsFoldersTableWithForeignKeyWhilePreservingFeedsAndArticles() = runTest {
        helper.createDatabase(2).use { connection ->
            connection.execSQL(
                """
                INSERT INTO feeds (id, canonical_url, remote_title, custom_title, folder_id, feed_status, consecutive_failures, created_at)
                VALUES (10, 'https://example.com/feed.xml', '远端源', '自定义源', 999, 'HEALTHY', 0, 1000)
                """.trimIndent(),
            )
            connection.execSQL(
                """
                INSERT INTO articles (
                    id, feed_id, content_fingerprint, title, summary, body_html, body_plain_text,
                    fetched_at, effective_date, is_read, is_starred,
                    reading_progress_block_index, reading_progress_block_offset
                )
                VALUES (100, 10, 'fp-1', '既有文章', '摘要', '<p>正文</p>', '正文', 2000, 2000, 0, 1, 0, 0.0)
                """.trimIndent(),
            )
        }

        helper.runMigrationsAndValidate(
            version = 3,
            migrations = listOf(LoomfeedDatabase.MIGRATION_2_3),
        ).use { connection ->
            // Existing feed and article survive migration; dangling folder_id becomes NULL (Unfiled)
            connection.prepare("SELECT custom_title, folder_id FROM feeds WHERE id = 10").use { stmt ->
                assertTrue(stmt.step())
                assertEquals("自定义源", stmt.getText(0))
                assertTrue(stmt.isNull(1))
            }
            connection.prepare("SELECT feed_id, title FROM articles WHERE id = 100").use { stmt ->
                assertTrue(stmt.step())
                assertEquals(10L, stmt.getLong(0))
                assertEquals("既有文章", stmt.getText(1))
            }

            // Deleting a Folder resets feeds.folder_id to NULL via ON DELETE SET NULL
            connection.execSQL("PRAGMA foreign_keys = ON")
            connection.execSQL(
                """
                INSERT INTO folders (id, name, normalized_name, created_at)
                VALUES (1, 'Tech', 'tech', 3000)
                """.trimIndent(),
            )
            connection.execSQL("UPDATE feeds SET folder_id = 1 WHERE id = 10")
            connection.execSQL("DELETE FROM folders WHERE id = 1")

            connection.prepare("SELECT folder_id FROM feeds WHERE id = 10").use { stmt ->
                assertTrue(stmt.step())
                assertTrue("Deleting folder must set feeds.folder_id to NULL", stmt.isNull(0))
            }
        }
    }

    @Test
    fun migrate3To4_createsPurgedArticlesTableWithCascadeDeleteWhilePreservingExistingData() = runTest {
        helper.createDatabase(3).use { connection ->
            connection.execSQL(
                """
                INSERT INTO feeds (id, canonical_url, remote_title, feed_status, consecutive_failures, created_at)
                VALUES (20, 'https://migrate.example.com/feed.xml', '迁移源', 'HEALTHY', 0, 1000)
                """.trimIndent(),
            )
            connection.execSQL(
                """
                INSERT INTO articles (
                    id, feed_id, content_fingerprint, title, summary, body_html, body_plain_text,
                    fetched_at, effective_date, is_read, is_starred,
                    reading_progress_block_index, reading_progress_block_offset
                )
                VALUES (200, 20, 'fp-keep', '保留文章', '摘要', '<p>正文</p>', '正文', 2000, 2000, 1, 0, 0, 0.0)
                """.trimIndent(),
            )
        }

        helper.runMigrationsAndValidate(
            version = 4,
            migrations = listOf(LoomfeedDatabase.MIGRATION_3_4),
        ).use { connection ->
            connection.execSQL("PRAGMA foreign_keys = ON")

            // Existing feed and article survive
            connection.prepare("SELECT title FROM articles WHERE id = 200").use { stmt ->
                assertTrue(stmt.step())
                assertEquals("保留文章", stmt.getText(0))
            }

            // Insert tombstone into purged_articles and verify ON DELETE CASCADE when deleting feed
            connection.execSQL(
                """
                INSERT INTO purged_articles (feed_id, remote_id, canonical_link, content_fingerprint, purged_at)
                VALUES (20, 'guid-old', 'https://migrate.example.com/old', 'fp-old', 5000)
                """.trimIndent(),
            )
            connection.prepare("SELECT COUNT(*) FROM purged_articles WHERE feed_id = 20").use { stmt ->
                assertTrue(stmt.step())
                assertEquals(1L, stmt.getLong(0))
            }

            connection.execSQL("DELETE FROM feeds WHERE id = 20")
            connection.prepare("SELECT COUNT(*) FROM purged_articles WHERE feed_id = 20").use { stmt ->
                assertTrue(stmt.step())
                assertEquals(0L, stmt.getLong(0))
            }
        }
    }

    private companion object {
        const val TEST_DB_NAME = "loomfeed-migration-test.db"
    }
}

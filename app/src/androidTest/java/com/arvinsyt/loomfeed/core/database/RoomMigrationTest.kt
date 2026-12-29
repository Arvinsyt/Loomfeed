package com.arvinsyt.loomfeed.core.database

import androidx.room3.testing.MigrationTestHelper
import androidx.sqlite.driver.bundled.BundledSQLiteDriver
import androidx.sqlite.execSQL
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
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

    private companion object {
        const val TEST_DB_NAME = "loomfeed-migration-test.db"
    }
}

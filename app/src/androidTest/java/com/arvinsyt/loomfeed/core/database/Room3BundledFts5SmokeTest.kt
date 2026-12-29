package com.arvinsyt.loomfeed.core.database

import androidx.room3.Room
import androidx.sqlite.driver.bundled.BundledSQLiteDriver
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class Room3BundledFts5SmokeTest {

    private lateinit var database: LoomfeedDatabase

    @Before
    fun setUp() {
        val context = InstrumentationRegistry.getInstrumentation().targetContext
        database = Room.inMemoryDatabaseBuilder<LoomfeedDatabase>(context)
            .setDriver(BundledSQLiteDriver())
            .build()
    }

    @After
    fun tearDown() {
        database.close()
    }

    @Test
    fun bundledSqliteFts5_createsVirtualTableInsertsAndMatchesChineseAndEnglishQueries() = runTest {
        val dao = database.articleFtsDao()

        val sqliteVersion = dao.sqliteVersion()
        val parts = sqliteVersion.split(".")
        val major = parts.getOrNull(0)?.toIntOrNull() ?: 0
        val minor = parts.getOrNull(1)?.toIntOrNull() ?: 0
        assertTrue(
            "Expected modern bundled SQLite (>= 3.45), got $sqliteVersion",
            major > 3 || (major == 3 && minor >= 45),
        )

        dao.upsert(
            ArticleFtsEntity(
                rowId = 1L,
                titleTokens = "安 卓 Kotlin 协 程 实 战",
                feedTitleTokens = "开 源 技 术 周 刊",
                authorTokens = "林 墨",
                bodyTokens = "本 文 介 绍 Room 3 与 FTS5 在 离 线 RSS 阅 读 器 中 的 应 用",
            ),
        )
        dao.upsert(
            ArticleFtsEntity(
                rowId = 2L,
                titleTokens = "纸 感 书 刊 排 版 设 计",
                feedTitleTokens = "设 计 随 笔",
                authorTokens = "苏 禾",
                bodyTokens = "探 讨 温 润 浅 色 与 纯 黑 主 题 的 视 觉 层 级",
            ),
        )

        // Single Chinese character match
        assertEquals(listOf(1L), dao.searchRowIds("安"))

        // Two-character adjacent Chinese phrase match
        assertEquals(listOf(1L), dao.searchRowIds("\"安 卓\""))

        // Mixed English + Chinese query
        assertEquals(listOf(1L), dao.searchRowIds("Kotlin \"协 程\""))

        // Second record match
        assertEquals(listOf(2L), dao.searchRowIds("\"纸 感\""))
    }
}

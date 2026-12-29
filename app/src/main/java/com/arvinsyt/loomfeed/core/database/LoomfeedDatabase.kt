package com.arvinsyt.loomfeed.core.database

import android.content.Context
import androidx.room3.Database
import androidx.room3.Room
import androidx.room3.RoomDatabase
import androidx.sqlite.driver.bundled.BundledSQLiteDriver

@Database(
    entities = [ArticleFtsEntity::class],
    version = 1,
    exportSchema = true,
)
abstract class LoomfeedDatabase : RoomDatabase() {

    abstract fun articleFtsDao(): ArticleFtsDao

    companion object {
        const val DATABASE_NAME = "loomfeed.db"

        fun create(context: Context): LoomfeedDatabase =
            Room.databaseBuilder<LoomfeedDatabase>(
                context = context.applicationContext,
                name = DATABASE_NAME,
            )
                .setDriver(BundledSQLiteDriver())
                .build()
    }
}

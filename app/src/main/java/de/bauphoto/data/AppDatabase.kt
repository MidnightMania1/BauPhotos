package de.bauphoto.data

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.migration.Migration
import androidx.sqlite.db.SupportSQLiteDatabase

@Database(entities = [Site::class, MediaItem::class], version = 2, exportSchema = true)
abstract class AppDatabase : RoomDatabase() {
    abstract fun siteDao(): SiteDao
    abstract fun mediaDao(): MediaDao

    companion object {
        /** 1 → 2 (app 1.1): Site.lastUsedAt. Never destructive – the DB holds the offline upload queue. */
        private val MIGRATION_1_2 = object : Migration(1, 2) {
            override fun migrate(db: SupportSQLiteDatabase) {
                db.execSQL("ALTER TABLE `Site` ADD COLUMN `lastUsedAt` INTEGER NOT NULL DEFAULT 0")
            }
        }
        val MIGRATIONS: Array<Migration> = arrayOf(MIGRATION_1_2)

        fun create(context: Context): AppDatabase =
            Room.databaseBuilder(context, AppDatabase::class.java, "bauphoto.db").addMigrations(*MIGRATIONS).build()
    }
}

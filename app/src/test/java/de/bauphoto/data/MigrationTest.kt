package de.bauphoto.data

import android.content.Context
import android.database.sqlite.SQLiteDatabase
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import kotlinx.coroutines.test.runTest
import org.junit.Assert.assertEquals
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [35])
class MigrationTest {
    /** Exactly the tables Room created in DB version 1 (app 1.0), with a pending queue entry and a site. */
    private fun createV1(ctx: Context, name: String) {
        val db = SQLiteDatabase.openOrCreateDatabase(ctx.getDatabasePath(name).apply { parentFile?.mkdirs() }, null)
        db.execSQL(
            "CREATE TABLE IF NOT EXISTS `Site` (`id` TEXT NOT NULL, `name` TEXT NOT NULL, `lat` REAL NOT NULL, `lon` REAL NOT NULL, " +
                "`radiusM` INTEGER NOT NULL, `address` TEXT, `createdBy` TEXT NOT NULL, `createdAt` INTEGER NOT NULL, " +
                "`driveId` TEXT, `folderItemId` TEXT, `pendingCreate` INTEGER NOT NULL, PRIMARY KEY(`id`))",
        )
        db.execSQL(
            "CREATE TABLE IF NOT EXISTS `MediaItem` (`id` INTEGER PRIMARY KEY AUTOINCREMENT NOT NULL, `localPath` TEXT NOT NULL, " +
                "`type` TEXT NOT NULL, `capturedAt` INTEGER NOT NULL, `lat` REAL, `lon` REAL, `accuracyM` REAL, `siteId` TEXT, " +
                "`remoteName` TEXT NOT NULL, `status` TEXT NOT NULL, `uploadUrl` TEXT, `uploadedBytes` INTEGER NOT NULL, `error` TEXT)",
        )
        db.execSQL("INSERT INTO Site VALUES ('s1','Hauptstr 12',48.0,11.0,150,NULL,'florian',1000,'d','f1',0)")
        db.execSQL("INSERT INTO MediaItem (localPath,type,capturedAt,siteId,remoteName,status,uploadedBytes) VALUES ('/m/1.jpg','PHOTO',5,'s1','a.jpg','QUEUED',0)")
        db.version = 1
        db.close()
    }

    @Test fun v1ToV2_keepsQueueAndSites() = runTest {
        val ctx = ApplicationProvider.getApplicationContext<Context>()
        createV1(ctx, "mig.db")
        val db = Room.databaseBuilder(ctx, AppDatabase::class.java, "mig.db")
            .addMigrations(*AppDatabase.MIGRATIONS).allowMainThreadQueries().build()
        val site = db.siteDao().byId("s1")!!
        assertEquals("Hauptstr 12", site.name)
        assertEquals(0L, site.lastUsedAt)
        assertEquals("a.jpg", db.mediaDao().uploadable().single().remoteName)
        db.close()
    }
}

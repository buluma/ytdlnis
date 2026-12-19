package com.deniscerri.ytdl.database

import androidx.room.Room
import androidx.room.testing.MigrationTestHelper
import androidx.sqlite.db.SupportSQLiteDatabase
import androidx.test.ext.junit.runners.AndroidJUnit4
import androidx.test.platform.app.InstrumentationRegistry
import org.junit.Assert.*
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith

@RunWith(AndroidJUnit4::class)
class DatabaseMigrationTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context = instrumentation.targetContext
    private val name = "room-migration-test.db"

    @get:Rule
    val helper = MigrationTestHelper(instrumentation, DBManager::class.java)

    // Open through Room so the generated schema validator, auto migrations and DAOs all run.
    private fun openDatabase() = Room.databaseBuilder(context, DBManager::class.java, name)
        .addTypeConverter(Converters())
        .addMigrations(*Migrations.migrationList)
        .build()

    private fun migrate(from: Int, seed: SupportSQLiteDatabase.() -> Unit, verify: DBManager.() -> Unit) {
        try {
            helper.createDatabase(name, from).use { it.seed() }
            val db = openDatabase()
            try {
                db.verify()
            } finally {
                db.close()
            }
        } finally {
            context.deleteDatabase(name)
        }
    }

    @Test fun everyHistoricalSchemaUpgradesWithoutLosingSearchHistory() {
        val fresh = openDatabase()
        val current = try {
            fresh.openHelper.writableDatabase.version
        } finally {
            fresh.close()
            context.deleteDatabase(name)
        }
        for (version in 1 until current) {
            migrate(version, {
                execSQL("INSERT INTO searchHistory (id, query) VALUES (7, 'from-v$version')")
            }) {
                assertEquals(current, openHelper.writableDatabase.version)
                assertEquals("from-v$version", searchHistoryDao.getAll().single().query)
            }
        }
    }

    @Test fun legacyHistoryConvertsPathsAndBackfillsLargeFileSizes() {
        val path = """/Music/Artist's "Live" recording.mp4"""
        migrate(13, {
            execSQL(
                """INSERT INTO history (id,url,title,author,duration,thumb,type,time,downloadPath,website,format)
                   VALUES (1,'https://example.org','Live','Artist','2:00','','video',42,?,'example.org','{"filesize":5000000000}')""",
                arrayOf(path)
            )
        }) {
            val row = requireNotNull(historyDao.getHistoryItem(1))
            assertEquals(listOf(path), row.downloadPath)
            assertEquals(5_000_000_000L, row.filesize)
            assertEquals("Live", row.title)
        }
    }

    @Test fun legacyTemplatesCookiesAndResultsReceiveDefaults() {
        migrate(20, {
            execSQL("INSERT INTO commandTemplates (id,title,content) VALUES (1,'Audio','-x')")
            execSQL("INSERT INTO cookies (id,url,content) VALUES (1,'example.org','fixture')")
            execSQL("""INSERT INTO results (id,url,title,author,duration,thumb,website,playlistTitle,formats,creationTime)
                       VALUES (1,'https://example.org','Video','','','','example.org','','[]',42)""")
        }) {
            val template = requireNotNull(commandTemplateDao.getTemplate(1))
            assertEquals("-x", template.content)
            assertFalse(template.preferredCommandTemplate)
            assertTrue(template.urlRegex.isEmpty())
            val cookie = cookieDao.getAllCookies().single()
            assertTrue(cookie.enabled)
            assertEquals("", cookie.description)
            assertEquals("fixture", cookie.content)
            val result = requireNotNull(resultDao.getResultByID(1))
            assertNull(result.chapters)
            assertTrue(result.availableSubtitles.isEmpty())
        }
    }

    @Test fun version21PreservesExistingTemplatePreferences() {
        migrate(21, {
            execSQL("""INSERT INTO commandTemplates (id,title,content,preferredCommandTemplate,urlRegex)
                       VALUES (7,'Video','-f best',1,'["example.org"]')""")
        }) {
            val template = requireNotNull(commandTemplateDao.getTemplate(7))
            assertTrue(template.preferredCommandTemplate)
            assertEquals(listOf("example.org"), template.urlRegex)
        }
    }

    @Test fun queuedDownloadRetainsScheduleAndGetsSafeDefaults() {
        migrate(1, {
            execSQL("""INSERT INTO downloads (id,url,title,author,thumb,duration,type,format,allFormats,downloadPath,
                       website,downloadSize,playlistTitle,audioPreferences,videoPreferences,customFileNameTemplate,
                       SaveThumb,status,downloadStartTime) VALUES (8,'https://example.org','Song','','','','audio',
                       '{"format_id":"140"}','[]','/Music','','','','{}','{}','track',0,'Scheduled',1900000000000)""")
        }) {
            val item = downloadDao.getDownloadById(8)
            assertEquals("Scheduled", item.status)
            assertEquals(1_900_000_000_000L, item.downloadStartTime)
            assertEquals("140", item.format.format_id)
            assertEquals("/Music", item.downloadPath)
            assertTrue(item.availableSubtitles.isEmpty())
            assertEquals(0, item.rowNumber)
            assertEquals(0, item.queueOrder)
            assertFalse(item.mergeCuts)
            assertFalse(item.incognito)
            assertNull(item.failureDetails)
        }
    }

    @Test fun subscriptionsKeepProcessedLinksWithoutEnablingFilters() {
        migrate(29, {
            execSQL("""INSERT INTO sources (id,name,url,downloadItemTemplate,everyNr,everyCategory,everyTime,status,
                       startsTime,runCount,retryMissingDownloads,alreadyProcessedLinks)
                       VALUES (5,'Channel','https://example.org','{}',2,'DAY',0,'ACTIVE',0,17,1,'["video-1"]')""")
        }) {
            val source = observeSourcesDao.getByID(5)
            assertEquals("Channel", source.name)
            assertEquals(17, source.runCount)
            assertEquals(listOf("video-1"), source.alreadyProcessedLinks)
            assertNull(source.filters)
        }
    }

    @Test fun failedDownloadKeepsLogAndQueueSettingsWithoutInventingDiagnostics() {
        migrate(30, {
            execSQL("""INSERT INTO downloads (id,url,title,author,thumb,duration,type,format,allFormats,downloadPath,
                       website,downloadSize,playlistTitle,audioPreferences,videoPreferences,customFileNameTemplate,
                       SaveThumb,status,logID,rowNumber,queueOrder,mergeCuts,availableSubtitles)
                       VALUES (9,'https://example.org','Video','','','','video','{}','[]','/Videos','','','','{}','{}',
                       'clip',0,'Error',45,3,12,1,'["en"]')""")
        }) {
            val item = downloadDao.getDownloadById(9)
            assertEquals("Error", item.status)
            assertEquals(45L, item.logID)
            assertEquals(3, item.rowNumber)
            assertEquals(12, item.queueOrder)
            assertTrue(item.mergeCuts)
            assertEquals(listOf("en"), item.availableSubtitles)
            assertNull(item.failureDetails)
        }
    }
}

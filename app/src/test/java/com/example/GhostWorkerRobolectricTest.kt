package com.example

import android.content.Context
import androidx.room.Room
import androidx.test.core.app.ApplicationProvider
import com.example.core.ai.LocalLlamaProvider
import com.example.core.documents.DocumentExtractor
import com.example.core.storage.SafFileScanner
import com.example.data.local.database.GhostDatabase
import com.example.data.local.database.IndexedFileEntity
import com.example.data.local.database.MemoryNoteEntity
import com.example.data.local.database.WorkflowEntity
import com.example.domain.model.ExtractionStatus
import com.example.domain.model.FileCategory
import com.example.domain.model.ModelRuntimeStatus
import kotlinx.coroutines.test.runTest
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertTrue
import org.junit.Before
import org.junit.Test
import org.junit.runner.RunWith
import org.robolectric.RobolectricTestRunner
import org.robolectric.annotation.Config

@RunWith(RobolectricTestRunner::class)
@Config(sdk = [36])
class GhostWorkerRobolectricTest {

    private lateinit var context: Context
    private lateinit var db: GhostDatabase

    @Before
    fun setup() {
        context = ApplicationProvider.getApplicationContext()
        db = Room.inMemoryDatabaseBuilder(context, GhostDatabase::class.java)
            .allowMainThreadQueries()
            .build()
    }

    @After
    fun teardown() {
        db.close()
    }

    @Test
    fun `room backup export and restore round trip succeeds`() = runTest {
        db.memoryNoteDao().insert(MemoryNoteEntity(title = "YouTube Research", content = "Outline notes", tagsCsv = "video,plan"))
        db.workflowDao().insert(
            WorkflowEntity(
                name = "PDF Triage",
                description = "Auto extract PDFs",
                triggerType = "FILE_CREATED",
                filterExtension = "pdf",
                actionsPipe = "VALIDATE_FILE|EXTRACT_TEXT",
            )
        )
        val json = db.exportBackupJson()
        assertTrue(json.contains("ghostworker_backup_v1"))
        assertTrue(json.contains("YouTube Research"))

        val db2 = Room.inMemoryDatabaseBuilder(context, GhostDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        try {
            val restored = db2.importBackupJson(json)
            assertEquals(2, restored)
            assertEquals(1, db2.memoryNoteDao().getAll().size)
            assertEquals(1, db2.workflowDao().getAll().size)
        } finally {
            db2.close()
        }
    }

    @Test
    fun `saf scanner classifies categories and detects duplicates`() {
        val scanner = SafFileScanner(context)
        assertEquals(FileCategory.PDF, scanner.classifyCategory("pdf", "application/pdf"))
        assertEquals(FileCategory.IMAGE, scanner.classifyCategory("png", "image/png"))
        assertEquals(FileCategory.DATA, scanner.classifyCategory("gguf", "application/octet-stream"))

        val a = IndexedFileEntity(
            id = 1, folderId = 1, documentUri = "content://a", name = "a.bin", relativePath = "a.bin",
            extension = "bin", mimeType = "application/octet-stream", sizeBytes = 4096, lastModified = 1L,
            sha256 = "deadbeef", category = "OTHER", suggestedName = null, suggestedFolder = "Misc",
        )
        val b = a.copy(id = 2, documentUri = "content://b", name = "b.bin")
        val c = a.copy(id = 3, documentUri = "content://c", name = "c.bin", sha256 = "cafebabe")
        val groups = scanner.findDuplicateGroups(listOf(a, b, c))
        assertEquals(1, groups.size)
        assertEquals(4096L, groups.first().totalWastedBytes)
    }

    @Test
    fun `saf scanner ignores overlapping root mirrors in duplicate groups`() {
        val scanner = SafFileScanner(context)
        val rows = mutableListOf<IndexedFileEntity>()
        var nextId = 1L
        for (i in 1..500) {
            val fname = "track_$i.mp3"
            val sha = "sha_%04d".format(i)
            val size = 1_500_000L + i * 50L
            rows.add(
                IndexedFileEntity(
                    id = nextId++,
                    folderId = 1L,
                    documentUri = "content://com.android.externalstorage.documents/tree/primary%3ADownload%2Fsnaptube/document/primary%3ADownload%2Fsnaptube%2FSnapTube%20Audio%2F$fname",
                    name = fname,
                    relativePath = "SnapTube Audio/$fname",
                    extension = "mp3",
                    mimeType = "audio/mpeg",
                    sizeBytes = size,
                    lastModified = 1_700_000_000_000L,
                    sha256 = sha,
                    category = FileCategory.AUDIO.name,
                    suggestedName = null,
                    suggestedFolder = null,
                )
            )
            rows.add(
                IndexedFileEntity(
                    id = nextId++,
                    folderId = 2L,
                    documentUri = "content://com.android.externalstorage.documents/tree/primary%3ADownload%2Fsnaptube%2FSnapTube%20Audio/document/primary%3ADownload%2Fsnaptube%2FSnapTube%20Audio%2F$fname",
                    name = fname,
                    relativePath = fname,
                    extension = "mp3",
                    mimeType = "audio/mpeg",
                    sizeBytes = size,
                    lastModified = 1_700_000_000_000L,
                    sha256 = sha,
                    category = FileCategory.AUDIO.name,
                    suggestedName = null,
                    suggestedFolder = null,
                )
            )
        }
        assertTrue(scanner.findDuplicateGroups(rows).isEmpty())

        val realCopy = rows.first().copy(
            id = nextId,
            documentUri = "content://com.android.externalstorage.documents/tree/primary%3ADownload%2Fsnaptube/document/primary%3ADownload%2Fsnaptube%2FBackup%2Ftrack_1_copy.mp3",
            name = "track_1_copy.mp3",
            relativePath = "Backup/track_1_copy.mp3",
        )
        val found = scanner.findDuplicateGroups(rows + realCopy)
        assertEquals(1, found.size)
        assertEquals(2, found.first().fileCount)
    }

    @Test
    fun `document extractor detects encrypted pdf and extracts keywords dates entities`() {
        val extractor = DocumentExtractor(context)
        val encrypted = "%PDF-1.7\n1 0 obj << /Encrypt 2 0 R >> endobj".toByteArray(Charsets.ISO_8859_1)
        assertEquals(ExtractionStatus.ENCRYPTED, extractor.analyzePdfBytes(encrypted).status)

        val text = "Cybersecurity audit report dated 2026-12-22 for Alice Mercer. Budget $4,500.00. Contact security@example.org for cybersecurity review."
        val res = extractor.analyzePlainText(text)
        assertEquals(ExtractionStatus.EXTRACTED, res.status)
        assertTrue(res.keywords.contains("cybersecurity"))
        assertTrue(res.dates.contains("2026-12-22"))
        assertTrue(res.entities.any { it.contains("security@example.org") })
        assertTrue(res.entities.any { it.contains("$4,500.00") })
    }

    @Test
    fun `local llama provider reports honest bilingual error without fake output`() = runTest {
        val provider = LocalLlamaProvider(context)
        val st = provider.state.value
        assertEquals(ModelRuntimeStatus.MISSING_NATIVE_LIB, st.status)
        assertTrue(st.statusDetail.contains("libghost_llama.so"))
        assertTrue(st.statusDetailBn.contains("libghost_llama.so"))
        val loadResult = provider.loadModel()
        assertTrue(loadResult.isFailure)
    }

    @Test
    fun `jarvis memory reminder and skill round trip backup and wipe cleanly`() = runTest {
        val memId = db.jarvisMemoryDao().upsert(
            com.example.data.local.database.JarvisMemoryEntity(
                category = "PREFERENCE",
                memoryKey = "preferred_language",
                value = "Bangla",
                source = "curiosity prompt",
            )
        )
        db.reminderDao().insert(com.example.data.local.database.ReminderEntity(title = "Backup phone"))
        db.skillDao().upsert(com.example.core.jarvis.SkillEngine.starterSkills().first())

        val json = db.exportBackupJson()
        assertTrue(json.contains("preferred_language"))
        assertTrue(json.contains("Backup phone"))
        assertTrue(json.contains("duplicate_audit"))

        val db2 = Room.inMemoryDatabaseBuilder(context, GhostDatabase::class.java)
            .allowMainThreadQueries()
            .build()
        try {
            val restored = db2.importBackupJson(json)
            assertEquals(3, restored)
            assertEquals("Bangla", db2.jarvisMemoryDao().findByKey("preferred_language")?.value)
            assertEquals(1, db2.reminderDao().getActive().size)
            assertEquals(1, db2.skillDao().getAll().size)
        } finally {
            db2.close()
        }

        db.jarvisMemoryDao().deleteById(memId)
        assertTrue(db.jarvisMemoryDao().getAll().isEmpty())
    }
}

package com.example.data.local.database

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase
import org.json.JSONArray
import org.json.JSONObject

@Database(
    entities = [
        AuthorizedFolderEntity::class,
        IndexedFileEntity::class,
        DocumentIntelligenceEntity::class,
        PendingOperationEntity::class,
        WorkflowEntity::class,
        WorkflowRunEntity::class,
        ActivityLogEntity::class,
        MemoryNoteEntity::class,
        CommandMessageEntity::class,
    ],
    version = 1,
    exportSchema = false,
)
abstract class GhostDatabase : RoomDatabase() {
    abstract fun folderDao(): FolderDao
    abstract fun fileDao(): FileDao
    abstract fun documentDao(): DocumentDao
    abstract fun operationDao(): OperationDao
    abstract fun workflowDao(): WorkflowDao
    abstract fun activityLogDao(): ActivityLogDao
    abstract fun memoryNoteDao(): MemoryNoteDao
    abstract fun commandMessageDao(): CommandMessageDao

    suspend fun exportBackupJson(): String {
        val root = JSONObject()
        root.put("schema", "ghostworker_backup_v1")
        root.put("exportedAt", System.currentTimeMillis())

        val notesArr = JSONArray()
        memoryNoteDao().getAll().forEach { n ->
            notesArr.put(
                JSONObject()
                    .put("title", n.title)
                    .put("content", n.content)
                    .put("tagsCsv", n.tagsCsv)
                    .put("sourceUri", n.sourceUri ?: JSONObject.NULL)
                    .put("createdAt", n.createdAt)
            )
        }
        root.put("notes", notesArr)

        val wfArr = JSONArray()
        workflowDao().getAll().forEach { wf ->
            wfArr.put(
                JSONObject()
                    .put("name", wf.name)
                    .put("description", wf.description)
                    .put("triggerType", wf.triggerType)
                    .put("filterExtension", wf.filterExtension)
                    .put("actionsPipe", wf.actionsPipe)
                    .put("enabled", wf.enabled)
                    .put("maxRetries", wf.maxRetries)
                    .put("scheduleMinutes", wf.scheduleMinutes)
            )
        }
        root.put("workflows", wfArr)

        val docsArr = JSONArray()
        documentDao().getAll().forEach { d ->
            docsArr.put(
                JSONObject()
                    .put("fileName", d.fileName)
                    .put("summary", d.summary)
                    .put("keywordsCsv", d.keywordsCsv)
                    .put("datesCsv", d.datesCsv)
                    .put("entitiesCsv", d.entitiesCsv)
                    .put("extractionStatus", d.extractionStatus)
                    .put("extractedAt", d.extractedAt)
            )
        }
        root.put("documentSummaries", docsArr)
        return root.toString(2)
    }

    suspend fun importBackupJson(rawJson: String): Int {
        val root = JSONObject(rawJson)
        require(root.optString("schema") == "ghostworker_backup_v1") {
            "Unrecognized backup schema."
        }
        var restored = 0
        val notesArr = root.optJSONArray("notes") ?: JSONArray()
        for (i in 0 until notesArr.length()) {
            val obj = notesArr.getJSONObject(i)
            memoryNoteDao().insert(
                MemoryNoteEntity(
                    title = obj.getString("title"),
                    content = obj.getString("content"),
                    tagsCsv = obj.optString("tagsCsv", ""),
                    sourceUri = obj.optString("sourceUri").takeIf { it.isNotBlank() && it != "null" },
                    createdAt = obj.optLong("createdAt", System.currentTimeMillis()),
                )
            )
            restored++
        }
        val wfArr = root.optJSONArray("workflows") ?: JSONArray()
        for (i in 0 until wfArr.length()) {
            val obj = wfArr.getJSONObject(i)
            workflowDao().insert(
                WorkflowEntity(
                    name = obj.getString("name"),
                    description = obj.optString("description", ""),
                    triggerType = obj.optString("triggerType", "MANUAL"),
                    filterExtension = obj.optString("filterExtension", "*"),
                    actionsPipe = obj.optString("actionsPipe", "VALIDATE_FILE"),
                    enabled = obj.optBoolean("enabled", true),
                    maxRetries = obj.optInt("maxRetries", 2),
                    scheduleMinutes = obj.optInt("scheduleMinutes", 60),
                )
            )
            restored++
        }
        return restored
    }

    companion object {
        @Volatile
        private var INSTANCE: GhostDatabase? = null

        fun getInstance(context: Context): GhostDatabase {
            return INSTANCE ?: synchronized(this) {
                INSTANCE ?: Room.databaseBuilder(
                    context.applicationContext,
                    GhostDatabase::class.java,
                    "ghost_worker_memory.db",
                )
                    .fallbackToDestructiveMigration(dropAllTables = false)
                    .build()
                    .also { INSTANCE = it }
            }
        }
    }
}

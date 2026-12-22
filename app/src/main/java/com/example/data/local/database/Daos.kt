package com.example.data.local.database

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Update
import kotlinx.coroutines.flow.Flow

@Dao
interface FolderDao {
    @Query("SELECT * FROM authorized_folders ORDER BY addedAt DESC")
    fun observeAll(): Flow<List<AuthorizedFolderEntity>>

    @Query("SELECT * FROM authorized_folders ORDER BY addedAt DESC")
    suspend fun getAll(): List<AuthorizedFolderEntity>

    @Query("SELECT * FROM authorized_folders WHERE treeUri = :uri LIMIT 1")
    suspend fun findByUri(uri: String): AuthorizedFolderEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(folder: AuthorizedFolderEntity): Long

    @Update
    suspend fun update(folder: AuthorizedFolderEntity)

    @Query("UPDATE authorized_folders SET scanInProgress = :inProgress WHERE id = :id")
    suspend fun setScanInProgress(id: Long, inProgress: Boolean)

    @Query("UPDATE authorized_folders SET lastScanAt = :at, lastScanFileCount = :count, scanInProgress = 0, lastError = :error WHERE id = :id")
    suspend fun markScanComplete(id: Long, at: Long, count: Int, error: String?)

    @Query("SELECT * FROM authorized_folders WHERE scanInProgress = 1")
    suspend fun getInterruptedScans(): List<AuthorizedFolderEntity>

    @Query("DELETE FROM authorized_folders WHERE id = :id")
    suspend fun deleteById(id: Long)
}

@Dao
interface FileDao {
    @Query("SELECT * FROM indexed_files WHERE existsOnLastScan = 1 ORDER BY lastModified DESC")
    fun observeAll(): Flow<List<IndexedFileEntity>>

    @Query("SELECT * FROM indexed_files WHERE existsOnLastScan = 1 ORDER BY lastModified DESC LIMIT :limit")
    fun observeRecent(limit: Int): Flow<List<IndexedFileEntity>>

    @Query("SELECT * FROM indexed_files WHERE existsOnLastScan = 1")
    suspend fun getAll(): List<IndexedFileEntity>

    @Query("SELECT * FROM indexed_files WHERE folderId = :folderId")
    suspend fun getByFolder(folderId: Long): List<IndexedFileEntity>

    @Query("SELECT * FROM indexed_files WHERE id = :id LIMIT 1")
    suspend fun findById(id: Long): IndexedFileEntity?

    @Query("SELECT * FROM indexed_files WHERE documentUri = :uri LIMIT 1")
    suspend fun findByUri(uri: String): IndexedFileEntity?

    @Query("SELECT COUNT(*) FROM indexed_files WHERE existsOnLastScan = 1")
    fun observeCount(): Flow<Int>

    @Query("SELECT COUNT(*) FROM indexed_files WHERE existsOnLastScan = 1 AND isExtracted = 1")
    fun observeExtractedCount(): Flow<Int>

    @Query("SELECT COALESCE(SUM(sizeBytes), 0) FROM indexed_files WHERE existsOnLastScan = 1")
    fun observeTotalSize(): Flow<Long>

    @Query("SELECT * FROM indexed_files WHERE existsOnLastScan = 1 AND (name LIKE '%' || :query || '%' OR relativePath LIKE '%' || :query || '%' OR extension LIKE '%' || :query || '%') ORDER BY lastModified DESC")
    suspend fun search(query: String): List<IndexedFileEntity>

    @Query("SELECT * FROM indexed_files WHERE existsOnLastScan = 1 ORDER BY sizeBytes DESC LIMIT :limit")
    suspend fun getLargest(limit: Int): List<IndexedFileEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(file: IndexedFileEntity): Long

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAll(files: List<IndexedFileEntity>)

    @Query("UPDATE indexed_files SET isExtracted = 1 WHERE id = :fileId")
    suspend fun markExtracted(fileId: Long)

    @Query("UPDATE indexed_files SET name = :newName, suggestedName = NULL, updatedAt = :updatedAt WHERE id = :fileId")
    suspend fun updateFileName(fileId: Long, newName: String, updatedAt: Long = System.currentTimeMillis())

    @Query("UPDATE indexed_files SET existsOnLastScan = 0 WHERE folderId = :folderId")
    suspend fun markFolderFilesMissing(folderId: Long)

    @Query("DELETE FROM indexed_files WHERE folderId = :folderId")
    suspend fun deleteByFolder(folderId: Long)

    @Query("DELETE FROM indexed_files WHERE id = :id")
    suspend fun deleteById(id: Long)
}

@Dao
interface DocumentDao {
    @Query("SELECT * FROM document_intelligence ORDER BY extractedAt DESC")
    fun observeAll(): Flow<List<DocumentIntelligenceEntity>>

    @Query("SELECT * FROM document_intelligence ORDER BY extractedAt DESC")
    suspend fun getAll(): List<DocumentIntelligenceEntity>

    @Query("SELECT * FROM document_intelligence WHERE fileId = :fileId LIMIT 1")
    suspend fun findByFileId(fileId: Long): DocumentIntelligenceEntity?

    @Query("SELECT COUNT(*) FROM document_intelligence")
    fun observeCount(): Flow<Int>

    @Query("SELECT * FROM document_intelligence WHERE fileName LIKE '%' || :q || '%' OR extractedText LIKE '%' || :q || '%' OR summary LIKE '%' || :q || '%' OR keywordsCsv LIKE '%' || :q || '%' ORDER BY extractedAt DESC")
    suspend fun searchContent(q: String): List<DocumentIntelligenceEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(doc: DocumentIntelligenceEntity): Long

    @Query("DELETE FROM document_intelligence WHERE id = :id")
    suspend fun deleteById(id: Long)
}

@Dao
interface OperationDao {
    @Query("SELECT * FROM pending_operations ORDER BY createdAt DESC")
    fun observeAll(): Flow<List<PendingOperationEntity>>

    @Query("SELECT * FROM pending_operations WHERE status = 'PENDING' ORDER BY createdAt DESC")
    fun observePending(): Flow<List<PendingOperationEntity>>

    @Query("SELECT COUNT(*) FROM pending_operations WHERE status = 'PENDING'")
    fun observePendingCount(): Flow<Int>

    @Query("SELECT COUNT(*) FROM pending_operations WHERE status = 'EXECUTED'")
    fun observeExecutedCount(): Flow<Int>

    @Query("SELECT * FROM pending_operations WHERE id = :id LIMIT 1")
    suspend fun findById(id: Long): PendingOperationEntity?

    @Query("SELECT * FROM pending_operations ORDER BY createdAt DESC")
    suspend fun getAll(): List<PendingOperationEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(op: PendingOperationEntity): Long

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertAll(ops: List<PendingOperationEntity>)

    @Update
    suspend fun update(op: PendingOperationEntity)

    @Query("DELETE FROM pending_operations WHERE id = :id")
    suspend fun deleteById(id: Long)
}

@Dao
interface WorkflowDao {
    @Query("SELECT * FROM workflows ORDER BY createdAt ASC")
    fun observeAll(): Flow<List<WorkflowEntity>>

    @Query("SELECT * FROM workflows WHERE enabled = 1")
    suspend fun getEnabled(): List<WorkflowEntity>

    @Query("SELECT * FROM workflows ORDER BY createdAt ASC")
    suspend fun getAll(): List<WorkflowEntity>

    @Query("SELECT * FROM workflows WHERE id = :id LIMIT 1")
    suspend fun findById(id: Long): WorkflowEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(wf: WorkflowEntity): Long

    @Update
    suspend fun update(wf: WorkflowEntity)

    @Query("DELETE FROM workflows WHERE id = :id")
    suspend fun deleteById(id: Long)

    @Query("SELECT * FROM workflow_runs ORDER BY startedAt DESC LIMIT 100")
    fun observeRuns(): Flow<List<WorkflowRunEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertRun(run: WorkflowRunEntity): Long
}

@Dao
interface ActivityLogDao {
    @Query("SELECT * FROM activity_logs ORDER BY timestamp DESC LIMIT :limit")
    fun observeRecent(limit: Int = 200): Flow<List<ActivityLogEntity>>

    @Query("SELECT * FROM activity_logs ORDER BY timestamp DESC")
    suspend fun getAll(): List<ActivityLogEntity>

    @Insert
    suspend fun insert(log: ActivityLogEntity): Long

    @Query("DELETE FROM activity_logs")
    suspend fun clearAll()
}

@Dao
interface MemoryNoteDao {
    @Query("SELECT * FROM memory_notes ORDER BY createdAt DESC")
    fun observeAll(): Flow<List<MemoryNoteEntity>>

    @Query("SELECT * FROM memory_notes ORDER BY createdAt DESC")
    suspend fun getAll(): List<MemoryNoteEntity>

    @Query("SELECT * FROM memory_notes WHERE title LIKE '%' || :q || '%' OR content LIKE '%' || :q || '%' OR tagsCsv LIKE '%' || :q || '%' ORDER BY createdAt DESC")
    suspend fun search(q: String): List<MemoryNoteEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(note: MemoryNoteEntity): Long

    @Query("DELETE FROM memory_notes WHERE id = :id")
    suspend fun deleteById(id: Long)
}

@Dao
interface CommandMessageDao {
    @Query("SELECT * FROM command_messages ORDER BY timestamp ASC")
    fun observeAll(): Flow<List<CommandMessageEntity>>

    @Insert
    suspend fun insert(message: CommandMessageEntity): Long

    @Query("DELETE FROM command_messages")
    suspend fun clearAll()
}

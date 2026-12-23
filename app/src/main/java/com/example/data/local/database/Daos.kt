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

    @Query("SELECT * FROM command_messages ORDER BY timestamp DESC LIMIT :limit")
    suspend fun getRecent(limit: Int = 100): List<CommandMessageEntity>

    @Insert
    suspend fun insert(message: CommandMessageEntity): Long

    @Query("DELETE FROM command_messages")
    suspend fun clearAll()
}

@Dao
interface JarvisMemoryDao {
    @Query("SELECT * FROM jarvis_memories ORDER BY updatedAt DESC")
    fun observeAll(): Flow<List<JarvisMemoryEntity>>

    @Query("SELECT * FROM jarvis_memories ORDER BY updatedAt DESC")
    suspend fun getAll(): List<JarvisMemoryEntity>

    @Query("SELECT * FROM jarvis_memories WHERE memoryKey = :key LIMIT 1")
    suspend fun findByKey(key: String): JarvisMemoryEntity?

    @Query("SELECT * FROM jarvis_memories WHERE memoryKey LIKE '%' || :q || '%' OR value LIKE '%' || :q || '%' OR category LIKE '%' || :q || '%' ORDER BY updatedAt DESC")
    suspend fun search(q: String): List<JarvisMemoryEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(entry: JarvisMemoryEntity): Long

    @Update
    suspend fun update(entry: JarvisMemoryEntity)

    @Query("DELETE FROM jarvis_memories WHERE id = :id")
    suspend fun deleteById(id: Long)

    @Query("DELETE FROM jarvis_memories")
    suspend fun wipeAll()
}

@Dao
interface SkillDao {
    @Query("SELECT * FROM jarvis_skills ORDER BY slug ASC")
    fun observeAll(): Flow<List<SkillEntity>>

    @Query("SELECT * FROM jarvis_skills ORDER BY slug ASC")
    suspend fun getAll(): List<SkillEntity>

    @Query("SELECT * FROM jarvis_skills WHERE slug = :slug LIMIT 1")
    suspend fun findBySlug(slug: String): SkillEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(skill: SkillEntity): Long

    @Update
    suspend fun update(skill: SkillEntity)

    @Query("SELECT * FROM jarvis_skill_versions WHERE skillId = :skillId ORDER BY version DESC")
    fun observeVersions(skillId: Long): Flow<List<SkillVersionEntity>>

    @Query("SELECT * FROM jarvis_skill_versions WHERE skillId = :skillId ORDER BY version DESC")
    suspend fun getVersions(skillId: Long): List<SkillVersionEntity>

    @Insert
    suspend fun insertVersion(version: SkillVersionEntity): Long

    @Query("SELECT * FROM jarvis_skill_proposals ORDER BY createdAt DESC")
    fun observeProposals(): Flow<List<SkillProposalEntity>>

    @Query("SELECT * FROM jarvis_skill_proposals ORDER BY createdAt DESC")
    suspend fun getAllProposals(): List<SkillProposalEntity>

    @Query("SELECT * FROM jarvis_skill_proposals WHERE status = 'REJECTED'")
    suspend fun getRejectedProposals(): List<SkillProposalEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertProposal(proposal: SkillProposalEntity): Long

    @Update
    suspend fun updateProposal(proposal: SkillProposalEntity)
}

@Dao
interface SelfReportDao {
    @Query("SELECT * FROM jarvis_self_reports ORDER BY createdAt DESC LIMIT 50")
    fun observeAll(): Flow<List<SelfReportEntity>>

    @Query("SELECT * FROM jarvis_self_reports ORDER BY createdAt DESC LIMIT 1")
    suspend fun getLatest(): SelfReportEntity?

    @Insert
    suspend fun insert(report: SelfReportEntity): Long
}

@Dao
interface TerminalLogDao {
    @Query("SELECT * FROM jarvis_terminal_logs ORDER BY timestamp DESC LIMIT 150")
    fun observeRecent(): Flow<List<TerminalLogEntity>>

    @Query("SELECT * FROM jarvis_terminal_logs ORDER BY timestamp DESC LIMIT :limit")
    suspend fun getRecent(limit: Int = 50): List<TerminalLogEntity>

    @Insert
    suspend fun insert(entry: TerminalLogEntity): Long

    @Query("DELETE FROM jarvis_terminal_logs")
    suspend fun clearAll()
}

@Dao
interface ReminderDao {
    @Query("SELECT * FROM jarvis_reminders ORDER BY done ASC, createdAt DESC")
    fun observeAll(): Flow<List<ReminderEntity>>

    @Query("SELECT * FROM jarvis_reminders WHERE done = 0 ORDER BY createdAt DESC")
    suspend fun getActive(): List<ReminderEntity>

    @Query("SELECT * FROM jarvis_reminders ORDER BY createdAt DESC")
    suspend fun getAll(): List<ReminderEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(reminder: ReminderEntity): Long

    @Query("UPDATE jarvis_reminders SET done = :done WHERE id = :id")
    suspend fun setDone(id: Long, done: Boolean)

    @Query("DELETE FROM jarvis_reminders WHERE id = :id")
    suspend fun deleteById(id: Long)
}

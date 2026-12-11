package com.example.data.local

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

@Dao
interface SavedPrinterDao {
    @Query("SELECT * FROM saved_printers ORDER BY isDefault DESC, lastTestedAt DESC")
    fun observeAllPrinters(): Flow<List<SavedPrinterEntity>>

    @Query("SELECT * FROM saved_printers ORDER BY isDefault DESC, lastTestedAt DESC")
    suspend fun getAllPrintersOnce(): List<SavedPrinterEntity>

    @Query("SELECT * FROM saved_printers WHERE id = :id LIMIT 1")
    suspend fun getPrinterById(id: String): SavedPrinterEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertPrinter(printer: SavedPrinterEntity)

    @Query("UPDATE saved_printers SET isDefault = 0")
    suspend fun clearDefaultPrinter()

    @Query("UPDATE saved_printers SET isDefault = 1 WHERE id = :id")
    suspend fun markDefaultPrinter(id: String)

    @Query("DELETE FROM saved_printers WHERE id = :id")
    suspend fun deletePrinterById(id: String)
}

@Dao
interface PrintHistoryDao {
    @Query("SELECT * FROM print_history ORDER BY timestamp DESC")
    fun observeAllJobs(): Flow<List<PrintJobEntity>>

    @Query("SELECT * FROM print_history ORDER BY timestamp DESC")
    suspend fun getAllJobsOnce(): List<PrintJobEntity>

    @Query("SELECT * FROM print_history WHERE contentHash = :hash AND status = 'COMPLETED' ORDER BY timestamp DESC LIMIT 1")
    suspend fun findRecentCompletedByHash(hash: String): PrintJobEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertJob(job: PrintJobEntity): Long

    @Query("UPDATE print_history SET status = :status, errorMessage = :errorMessage WHERE id = :id")
    suspend fun updateJobStatus(id: Long, status: String, errorMessage: String)

    @Query("DELETE FROM print_history WHERE id = :id")
    suspend fun deleteJobById(id: Long)

    @Query("DELETE FROM print_history")
    suspend fun clearAllHistory()
}

@Dao
interface SavedProjectDao {
    @Query("SELECT * FROM saved_projects ORDER BY updatedAt DESC")
    fun observeAllProjects(): Flow<List<SavedProjectEntity>>

    @Query("SELECT * FROM saved_projects WHERE projectType = :type ORDER BY updatedAt DESC")
    fun observeProjectsByType(type: String): Flow<List<SavedProjectEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertProject(project: SavedProjectEntity): Long

    @Query("DELETE FROM saved_projects WHERE id = :id")
    suspend fun deleteProjectById(id: Long)
}

@Dao
interface PrintPresetDao {
    @Query("SELECT * FROM print_presets ORDER BY createdAt DESC")
    fun observeAllPresets(): Flow<List<PrintPresetEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertPreset(preset: PrintPresetEntity): Long

    @Query("DELETE FROM print_presets WHERE id = :id")
    suspend fun deletePresetById(id: Long)
}

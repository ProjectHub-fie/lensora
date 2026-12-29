package com.lensora.app.core.database

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

@Dao
interface ScanDao {

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertSession(session: ScanSessionEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertFinding(finding: FindingEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertRun(run: DetectorRunEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertSessions(sessions: List<ScanSessionEntity>)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertFindings(findings: List<FindingEntity>)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertRuns(runs: List<DetectorRunEntity>)

    @Query("SELECT * FROM scan_sessions ORDER BY startedAt DESC")
    fun observeSessions(): Flow<List<ScanSessionEntity>>

    @Query("SELECT * FROM scan_sessions ORDER BY startedAt DESC")
    suspend fun getSessions(): List<ScanSessionEntity>

    @Query("SELECT * FROM scan_sessions WHERE id = :sessionId")
    suspend fun getSession(sessionId: String): ScanSessionEntity?

    @Query("SELECT * FROM scan_findings WHERE sessionId = :sessionId ORDER BY timestamp ASC")
    suspend fun getFindings(sessionId: String): List<FindingEntity>

    @Query("SELECT * FROM detector_runs WHERE sessionId = :sessionId ORDER BY startedAt ASC")
    suspend fun getRuns(sessionId: String): List<DetectorRunEntity>

    @Query("SELECT * FROM scan_sessions WHERE summary LIKE '%' || :query || '%' OR id LIKE '%' || :query || '%' ORDER BY startedAt DESC")
    suspend fun searchSessions(query: String): List<ScanSessionEntity>

    @Query("UPDATE scan_findings SET investigationStatus = :status WHERE id = :findingId")
    suspend fun updateFindingStatus(findingId: String, status: String)

    @Query("UPDATE scan_sessions SET notes = :notes WHERE id = :sessionId")
    suspend fun updateNotes(sessionId: String, notes: String)

    @Query("DELETE FROM scan_findings WHERE sessionId = :sessionId")
    suspend fun deleteFindings(sessionId: String)

    @Query("DELETE FROM detector_runs WHERE sessionId = :sessionId")
    suspend fun deleteRuns(sessionId: String)

    @Query("DELETE FROM scan_sessions WHERE id = :sessionId")
    suspend fun deleteSession(sessionId: String)

    @Query("DELETE FROM scan_findings")
    suspend fun clearFindings()

    @Query("DELETE FROM detector_runs")
    suspend fun clearRuns()

    @Query("DELETE FROM scan_sessions")
    suspend fun clearSessions()

    @Query("SELECT COUNT(*) FROM scan_sessions")
    suspend fun countSessions(): Int
}

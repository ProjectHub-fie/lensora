package com.lensora.app.data.repository

import com.lensora.app.core.database.DetectorRunEntity
import com.lensora.app.core.database.FindingEntity
import com.lensora.app.core.database.ScanDao
import com.lensora.app.core.database.ScanSessionEntity
import com.lensora.app.domain.detection.ConfidenceTier
import com.lensora.app.domain.detection.DetectionSource
import com.lensora.app.domain.detection.EvidenceType
import com.lensora.app.domain.detection.Finding
import com.lensora.app.domain.detection.InvestigationStatus
import com.lensora.app.domain.detection.ModuleRunStatus
import com.lensora.app.domain.detection.ScanSession
import com.lensora.app.domain.detection.SessionStatus
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class ScanRepository @Inject constructor(
    private val dao: ScanDao
) {
    fun observeSessions(): Flow<List<ScanSession>> = dao.observeSessions().map { list ->
        list.map { it.toSummary() }
    }

    suspend fun getSessions(): List<ScanSession> =
        dao.getSessions().map { it.toSummary() }

    suspend fun getSession(id: String): ScanSession? {
        val entity = dao.getSession(id) ?: return null
        val findings = dao.getFindings(id).map { it.toDomain(id) }
        val runs = dao.getRuns(id).mapNotNull { run ->
            val src = run.source.toSourceOrNull() ?: return@mapNotNull null
            src to run.toStatus()
        }.toMap()
        return entity.toDomain(findings, runs)
    }

    suspend fun search(query: String): List<ScanSession> =
        dao.searchSessions(query).map { it.toSummary() }

    suspend fun insert(session: ScanSession) {
        dao.insertSession(session.toEntity())
        if (session.findings.isNotEmpty()) {
            dao.insertFindings(session.findings.map { it.toEntity(session.id) })
        }
    }

    suspend fun insertRuns(sessionId: String, runs: List<Pair<DetectionSource, String>>) {
        val ts = System.currentTimeMillis()
        dao.insertRuns(runs.map { (source, status) ->
            DetectorRunEntity(
                id = "$sessionId-${source.name}",
                sessionId = sessionId,
                source = source.name,
                status = status,
                startedAt = ts,
                finishedAt = ts,
                message = null
            )
        })
    }

    suspend fun updateSessionStatus(sessionId: String, status: SessionStatus) {
        dao.insertSession(ScanSessionEntity(
            id = sessionId,
            startedAt = System.currentTimeMillis(),
            finishedAt = System.currentTimeMillis(),
            durationMs = 0L,
            status = status.name,
            classification = ConfidenceTier.UNVERIFIED.name,
            summary = "",
            notes = ""
        ).also { /* no-op anchor */ })
    }

    suspend fun finalizeSession(
        sessionId: String,
        session: ScanSession
    ) {
        dao.insertSession(session.toEntity())
    }

    suspend fun updateFindingStatus(findingId: String, status: InvestigationStatus) {
        dao.updateFindingStatus(findingId, status.name)
    }

    suspend fun updateNotes(sessionId: String, notes: String) {
        dao.updateNotes(sessionId, notes)
    }

    suspend fun deleteSession(id: String) {
        dao.deleteFindings(id)
        dao.deleteRuns(id)
        dao.deleteSession(id)
    }

    suspend fun clearAll() {
        dao.clearFindings()
        dao.clearRuns()
        dao.clearSessions()
    }

    suspend fun count(): Int = dao.countSessions()
}

// ---- Entity <-> Domain mappers ----

private fun ScanSessionEntity.toSummary(): ScanSession = ScanSession(
    id = id,
    startedAt = startedAt,
    finishedAt = finishedAt,
    durationMs = durationMs,
    status = runCatching { SessionStatus.valueOf(status) }.getOrDefault(SessionStatus.COMPLETED),
    classification = runCatching { ConfidenceTier.valueOf(classification) }.getOrDefault(ConfidenceTier.UNVERIFIED),
    summary = summary,
    notes = notes
)

private fun ScanSessionEntity.toDomain(
    findings: List<Finding>,
    moduleStatus: Map<DetectionSource, ModuleRunStatus>
): ScanSession = ScanSession(
    id = id,
    startedAt = startedAt,
    finishedAt = finishedAt,
    durationMs = durationMs,
    status = runCatching { SessionStatus.valueOf(status) }.getOrDefault(SessionStatus.COMPLETED),
    classification = runCatching { ConfidenceTier.valueOf(classification) }.getOrDefault(ConfidenceTier.UNVERIFIED),
    summary = summary,
    notes = notes,
    findings = findings,
    moduleStatus = moduleStatus
)

private fun ScanSession.toEntity(): ScanSessionEntity = ScanSessionEntity(
    id = id,
    startedAt = startedAt,
    finishedAt = finishedAt,
    durationMs = durationMs,
    status = status.name,
    classification = classification.name,
    summary = summary.ifEmpty { "Scan run" },
    notes = notes
)

private fun FindingEntity.toDomain(sessionId: String): Finding = Finding(
    id = id,
    sessionId = sessionId,
    source = source.toSourceOrNull() ?: DetectionSource.FUSION,
    evidenceType = runCatching { EvidenceType.valueOf(evidenceType) }.getOrDefault(EvidenceType.NO_FINDING),
    observation = observation,
    explanation = explanation,
    timestamp = timestamp,
    confidence = confidence,
    investigationStatus = runCatching { InvestigationStatus.valueOf(investigationStatus) }
        .getOrDefault(InvestigationStatus.INVESTIGATING),
    deviceInfo = deviceInfo,
    coordinates = coords?.let { parseCoords(it) },
    limitations = limitations
)

fun Finding.toEntity(sessionId: String): FindingEntity = FindingEntity(
    id = id,
    sessionId = sessionId,
    source = source.name,
    evidenceType = evidenceType.name,
    observation = observation,
    explanation = explanation,
    timestamp = timestamp,
    confidence = confidence,
    investigationStatus = investigationStatus.name,
    deviceInfo = deviceInfo,
    coords = coordinates?.let { c ->
        listOf(c[0], c[1], c[2], c[3]).joinToString(",")
    },
    limitations = limitations
)

private fun DetectorRunEntity.toStatus(): ModuleRunStatus =
    runCatching { ModuleRunStatus.valueOf(status) }.getOrDefault(ModuleRunStatus.FAILED)

private fun parseCoords(s: String): FloatArray {
    val parts = s.split(",").mapNotNull { it.toFloatOrNull() }
    return if (parts.size == 4) FloatArray(4) { parts[it] } else FloatArray(4)
}

private fun String.toSourceOrNull(): DetectionSource? =
    runCatching { DetectionSource.valueOf(this) }.getOrNull()

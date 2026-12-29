package com.lensora.app.domain.detection

data class DetectionResult(
    val source: DetectionSource,
    val evidence: List<Evidence>,
    val summary: String,
    val supported: Boolean
)

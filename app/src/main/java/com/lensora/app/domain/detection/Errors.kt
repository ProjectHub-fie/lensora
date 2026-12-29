package com.lensora.app.domain.detection

/**
 * Outcome of running a single detection module.
 */
sealed class ModuleOutcome {
    data class Completed(
        val evidence: List<Evidence> = emptyList(),
        val summary: String = "",
        val message: String? = null
    ) : ModuleOutcome()

    data object Unsupported : ModuleOutcome()
    data object Skipped : ModuleOutcome()
    data class Failed(val reason: String) : ModuleOutcome()
    data object Cancelled : ModuleOutcome()
}

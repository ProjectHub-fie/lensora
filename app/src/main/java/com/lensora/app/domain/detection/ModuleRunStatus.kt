package com.lensora.app.domain.detection

enum class ModuleRunStatus(val label: String) {
    NOT_STARTED("Not started"),
    RUNNING("Running"),
    COMPLETED("Completed"),
    SKIPPED("Skipped"),
    UNSUPPORTED("Unsupported"),
    FAILED("Failed"),
    CANCELLED("Cancelled"),
    PAUSED("Paused")
}

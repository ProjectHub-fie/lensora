package com.lensora.app.domain.detection

enum class ConfidenceTier(val label: String, val colorKey: String) {
    LOW("Low", "tier_low"),
    MODERATE("Moderate", "tier_moderate"),
    HIGH("High", "tier_high"),
    UNVERIFIED("Unverified", "tier_unverified")
}

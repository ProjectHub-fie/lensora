package com.lensora.app.core.common

interface TimeProvider {
    fun now(): Long
    fun monotonicMs(): Long
}

object SystemTimeProvider : TimeProvider {
    override fun now(): Long = System.currentTimeMillis()
    override fun monotonicMs(): Long = SystemClockCompat.monotonicMillis()
}

private object SystemClockCompat {
    fun monotonicMillis(): Long = android.os.SystemClock.elapsedRealtime()
}

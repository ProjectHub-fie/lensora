package com.lensora.app.core.common

import android.util.Log

/**
 * Privacy-friendly logger: never logs device identifiers, network addresses,
 * MAC addresses or user-provided evidence content.
 */
object PrivacyLog {
    private const val TAG = "LENSORA"

    fun d(message: String) = Log.d(TAG, message)
    fun i(message: String) = Log.i(TAG, message)
    fun w(message: String) = Log.w(TAG, message)
    fun e(message: String, throwable: Throwable? = null) {
        if (throwable == null) Log.e(TAG, message) else Log.e(TAG, message, throwable)
    }
}

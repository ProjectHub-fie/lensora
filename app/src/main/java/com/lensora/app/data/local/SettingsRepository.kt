package com.lensora.app.data.local

import androidx.datastore.core.DataStore
import androidx.datastore.preferences.core.Preferences
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.floatPreferencesKey
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.core.longPreferencesKey
import androidx.datastore.preferences.core.stringPreferencesKey
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.flow.map
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class SettingsRepository @Inject constructor(
    private val dataStore: DataStore<Preferences>
) {
    private object Keys {
        val THEME = stringPreferencesKey("theme_mode")
        val OPTICAL_SENSITIVITY = stringPreferencesKey("optical_sensitivity")
        val AI_FREQ = intPreferencesKey("ai_freq_n")
        val AI_THREADS = intPreferencesKey("ai_threads")
        val CAMERA_RES = stringPreferencesKey("camera_res")
        val MAG_THRESHOLD = floatPreferencesKey("mag_threshold")
        val NET_TIMEOUT = longPreferencesKey("net_timeout_ms")
        val BT_TIMEOUT = longPreferencesKey("bt_timeout_ms")
        val RF_PORT = stringPreferencesKey("rf_port")
        val ONBOARDED = booleanPreferencesKey("onboarded")
    }

    val settings: Flow<UserSettings> = dataStore.data.map { p ->
        UserSettings(
            themeMode = enumValueSafe(p[Keys.THEME], ThemeMode.SYSTEM),
            opticalSensitivity = enumValueSafe(p[Keys.OPTICAL_SENSITIVITY], Sensitivity.MEDIUM),
            aiInferenceEveryNFrames = p[Keys.AI_FREQ] ?: 3,
            aiThreads = p[Keys.AI_THREADS] ?: 2,
            cameraResolution = p[Keys.CAMERA_RES] ?: "640x480",
            magneticThresholdU = p[Keys.MAG_THRESHOLD] ?: 25f,
            networkScanTimeoutMs = p[Keys.NET_TIMEOUT] ?: 2500L,
            bluetoothScanTimeoutMs = p[Keys.BT_TIMEOUT] ?: 12000L,
            rfSerialPort = p[Keys.RF_PORT] ?: "",
            onboarded = p[Keys.ONBOARDED] ?: false
        )
    }.distinctUntilChanged()

    private fun <T : Enum<T>> enumValueSafe(value: String?, fallback: T): T {
        if (value == null) return fallback
        @Suppress("UNCHECKED_CAST")
        val clazz = fallback::class.java as Class<T>
        return runCatching { java.lang.Enum.valueOf(clazz, value) }.getOrDefault(fallback)
    }

    suspend fun setTheme(mode: ThemeMode) = dataStore.edit { it[Keys.THEME] = mode.name }
    suspend fun setOpticalSensitivity(s: Sensitivity) = dataStore.edit { it[Keys.OPTICAL_SENSITIVITY] = s.name }
    suspend fun setAiFrequency(n: Int) = dataStore.edit { it[Keys.AI_FREQ] = n.coerceIn(1, 10) }
    suspend fun setAiThreads(n: Int) = dataStore.edit { it[Keys.AI_THREADS] = n.coerceIn(1, 4) }
    suspend fun setCameraResolution(res: String) = dataStore.edit { it[Keys.CAMERA_RES] = res }
    suspend fun setMagneticThreshold(f: Float) = dataStore.edit { it[Keys.MAG_THRESHOLD] = f }
    suspend fun setNetworkTimeout(ms: Long) = dataStore.edit { it[Keys.NET_TIMEOUT] = ms }
    suspend fun setBluetoothTimeout(ms: Long) = dataStore.edit { it[Keys.BT_TIMEOUT] = ms }
    suspend fun setRfPort(port: String) = dataStore.edit { it[Keys.RF_PORT] = port }
    suspend fun setOnboarded(v: Boolean) = dataStore.edit { it[Keys.ONBOARDED] = v }
}

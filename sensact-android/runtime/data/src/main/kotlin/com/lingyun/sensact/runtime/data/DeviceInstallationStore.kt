package com.lingyun.sensact.runtime.data

import android.content.Context
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.stringPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import java.util.UUID
import kotlinx.coroutines.flow.first

private val Context.runtimeDataStore by preferencesDataStore("sensact_runtime")

class DeviceInstallationStore(
    private val context: Context,
) {
    suspend fun getOrCreateDeviceId(): String {
        val existing = context.runtimeDataStore.data.first()[DEVICE_ID_KEY]
        if (!existing.isNullOrBlank()) return existing

        val generated = UUID.randomUUID().toString()
        context.runtimeDataStore.edit { prefs ->
            prefs[DEVICE_ID_KEY] = generated
        }
        return generated
    }

    suspend fun clear() {
        context.runtimeDataStore.edit { prefs ->
            prefs.remove(DEVICE_ID_KEY)
        }
    }

    companion object {
        private val DEVICE_ID_KEY = stringPreferencesKey("device_id")
    }
}

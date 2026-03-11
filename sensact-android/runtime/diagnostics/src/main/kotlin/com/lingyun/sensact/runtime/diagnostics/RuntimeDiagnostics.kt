package com.lingyun.sensact.runtime.diagnostics

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update

data class RuntimeLogEntry(
    val message: String,
    val level: String = "info",
    val timestampMs: Long = System.currentTimeMillis(),
)

data class RecentJobSummary(
    val jobId: String,
    val capabilityKey: String,
    val status: String,
    val summary: String? = null,
    val updatedAtEpochMs: Long = System.currentTimeMillis(),
)

class RuntimeDiagnostics {

    private val _logs = MutableStateFlow<List<RuntimeLogEntry>>(emptyList())
    private val _recentJobs = MutableStateFlow<List<RecentJobSummary>>(emptyList())
    private val _permissionSummary = MutableStateFlow<Map<String, String>>(emptyMap())
    private val _capabilityAvailability = MutableStateFlow<Map<String, String>>(emptyMap())

    val logs: StateFlow<List<RuntimeLogEntry>> = _logs.asStateFlow()
    val recentJobs: StateFlow<List<RecentJobSummary>> = _recentJobs.asStateFlow()
    val permissionSummary: StateFlow<Map<String, String>> = _permissionSummary.asStateFlow()
    val capabilityAvailability: StateFlow<Map<String, String>> = _capabilityAvailability.asStateFlow()

    fun record(message: String, level: String = "info") {
        _logs.update { current ->
            (listOf(RuntimeLogEntry(message = message, level = level)) + current).take(50)
        }
    }

    fun replaceRecentJobs(entries: List<RecentJobSummary>) {
        _recentJobs.value = entries.sortedByDescending { it.updatedAtEpochMs }.take(20)
    }

    fun upsertRecentJob(entry: RecentJobSummary) {
        _recentJobs.update { current ->
            (listOf(entry) + current.filterNot { it.jobId == entry.jobId })
                .sortedByDescending { it.updatedAtEpochMs }
                .take(20)
        }
    }

    fun updatePermissionSummary(values: Map<String, String>) {
        _permissionSummary.value = values.toSortedMap()
    }

    fun updateCapabilityAvailability(values: Map<String, String>) {
        _capabilityAvailability.value = values.toSortedMap()
    }
}

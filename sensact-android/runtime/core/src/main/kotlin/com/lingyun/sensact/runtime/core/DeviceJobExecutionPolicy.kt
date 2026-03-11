package com.lingyun.sensact.runtime.core

data class DeviceJobRecord(
    val id: String,
    val deviceId: String,
    val capabilityKey: String,
    val status: String,
)

object DeviceJobExecutionPolicy {
    fun shouldExecute(job: DeviceJobRecord, currentDeviceId: String): Boolean {
        if (job.deviceId != currentDeviceId) return false
        return job.status == "queued"
    }
}

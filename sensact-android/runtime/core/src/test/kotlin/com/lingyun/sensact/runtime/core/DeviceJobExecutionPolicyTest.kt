package com.lingyun.sensact.runtime.core

import org.junit.Assert.assertFalse
import org.junit.Assert.assertTrue
import org.junit.Test

class DeviceJobExecutionPolicyTest {

    @Test
    fun `queued job for current device should execute`() {
        val shouldExecute = DeviceJobExecutionPolicy.shouldExecute(
            DeviceJobRecord(
                id = "job-1",
                deviceId = "device-1",
                capabilityKey = "vision.camera_capture",
                status = "queued",
            ),
            currentDeviceId = "device-1",
        )

        assertTrue(shouldExecute)
    }

    @Test
    fun `job for another device should be ignored`() {
        val shouldExecute = DeviceJobExecutionPolicy.shouldExecute(
            DeviceJobRecord(
                id = "job-1",
                deviceId = "device-2",
                capabilityKey = "vision.camera_capture",
                status = "queued",
            ),
            currentDeviceId = "device-1",
        )

        assertFalse(shouldExecute)
    }

    @Test
    fun `non queued job should be ignored`() {
        val shouldExecute = DeviceJobExecutionPolicy.shouldExecute(
            DeviceJobRecord(
                id = "job-1",
                deviceId = "device-1",
                capabilityKey = "vision.camera_capture",
                status = "running",
            ),
            currentDeviceId = "device-1",
        )

        assertFalse(shouldExecute)
    }
}

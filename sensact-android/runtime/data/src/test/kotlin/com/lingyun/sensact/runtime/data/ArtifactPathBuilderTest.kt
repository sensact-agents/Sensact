package com.lingyun.sensact.runtime.data

import org.junit.Assert.assertEquals
import org.junit.Test

class ArtifactPathBuilderTest {

    @Test
    fun `image artifacts are namespaced by user device and job`() {
        val path = ArtifactPathBuilder.imagePath(
            userId = "user-1",
            deviceId = "device-1",
            jobId = "job-1",
            extension = "jpg",
        )

        assertEquals("user-1/device-1/jobs/job-1/image.jpg", path)
    }
}

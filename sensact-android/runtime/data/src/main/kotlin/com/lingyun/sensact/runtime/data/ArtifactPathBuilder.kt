package com.lingyun.sensact.runtime.data

object ArtifactPathBuilder {
    fun imagePath(
        userId: String,
        deviceId: String,
        jobId: String,
        extension: String,
    ): String = "$userId/$deviceId/jobs/$jobId/image.${extension.trimStart('.')}"
}

package com.lingyun.visionx.webrtc.core.di

import com.lingyun.visionx.webrtc.core.data.SupabaseWebRtcSignalingRepository
import com.lingyun.visionx.webrtc.core.data.WebRtcSignalingRepository
import com.lingyun.visionx.webrtc.core.runtime.AndroidWebRtcRuntimeController
import com.lingyun.visionx.webrtc.core.runtime.WebRtcRuntimeController
import org.koin.android.ext.koin.androidContext
import org.koin.dsl.module

val webrtcCoreModule = module {
    single<WebRtcSignalingRepository> {
        SupabaseWebRtcSignalingRepository(
            supabaseClient = get()
        )
    }

    single<WebRtcRuntimeController> {
        AndroidWebRtcRuntimeController(
            context = androidContext(),
            signalingRepository = get()
        )
    }
}

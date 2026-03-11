package com.lingyun.visionx.webrtc.compose.di

import com.lingyun.visionx.webrtc.compose.WebRtcViewModel
import org.koin.core.module.dsl.viewModel
import org.koin.dsl.module

val webrtcComposeModule = module {
    viewModel {
        WebRtcViewModel(
            signalingRepository = get(),
            runtimeController = get()
        )
    }
}

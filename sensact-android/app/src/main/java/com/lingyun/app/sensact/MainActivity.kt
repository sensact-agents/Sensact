package com.lingyun.app.sensact

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import com.lingyun.app.sensact.ui.theme.SensactandroidTheme
import com.lingyun.sensact.runtime.capability.InMemoryRuntimeActivityProvider
import org.koin.android.ext.android.inject

class MainActivity : ComponentActivity() {
    private val runtimeActivityProvider: InMemoryRuntimeActivityProvider by inject()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            SensactandroidTheme {
                MainRoute()
            }
        }
    }

    override fun onStart() {
        super.onStart()
        runtimeActivityProvider.attach(this)
    }

    override fun onStop() {
        runtimeActivityProvider.detach(this)
        super.onStop()
    }
}

package com.example

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.getValue
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.compose.viewModel
import androidx.media3.common.util.UnstableApi
import com.example.ui.AppRoute
import com.example.ui.DanteViewModel
import com.example.ui.screens.EditorWorkspace
import com.example.ui.screens.HomeScreen
import com.example.ui.theme.DanteCutTheme

@UnstableApi
class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(android.graphics.Color.TRANSPARENT),
        )
        setContent {
            DanteCutTheme {
                val vm: DanteViewModel = viewModel()
                val route by vm.route.collectAsStateWithLifecycle()
                when (route) {
                    AppRoute.HOME -> HomeScreen(viewModel = vm)
                    AppRoute.EDITOR -> EditorWorkspace(viewModel = vm)
                }
            }
        }
    }
}

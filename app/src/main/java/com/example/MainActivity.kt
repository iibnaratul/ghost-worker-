package com.example

import android.graphics.Color
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import com.example.ui.GhostViewModel
import com.example.ui.GhostWorkerApp
import com.example.ui.theme.GhostWorkerTheme

class MainActivity : ComponentActivity() {

    private val viewModel: GhostViewModel by viewModels {
        val app = application as GhostWorkerApplication
        GhostViewModel.Factory(app.container.repository)
    }

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(Color.BLACK),
            navigationBarStyle = SystemBarStyle.dark(Color.BLACK),
        )
        setContent {
            GhostWorkerTheme {
                GhostWorkerApp(viewModel = viewModel)
            }
        }
    }
}

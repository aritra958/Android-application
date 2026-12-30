package com.example

import android.graphics.Color
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.SystemBarStyle
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import com.example.ui.BatshieldDashboardScreen
import com.example.ui.BatshieldViewModel
import com.example.ui.theme.BatshieldTheme

class MainActivity : ComponentActivity() {

    private val viewModel: BatshieldViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge(
            statusBarStyle = SystemBarStyle.dark(Color.TRANSPARENT),
            navigationBarStyle = SystemBarStyle.dark(Color.TRANSPARENT)
        )
        setContent {
            BatshieldTheme {
                BatshieldDashboardScreen(viewModel = viewModel)
            }
        }
    }

    override fun onStart() {
        super.onStart()
        viewModel.onLifecycleStart()
    }

    override fun onStop() {
        super.onStop()
        viewModel.onLifecycleStop()
    }

    override fun onDestroy() {
        if (isFinishing) {
            viewModel.onHostDestroyFinishing()
        }
        super.onDestroy()
    }
}

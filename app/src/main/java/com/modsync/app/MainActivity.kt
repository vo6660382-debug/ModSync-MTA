package com.modsync.app

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.activity.viewModels
import com.modsync.app.ui.MainScreen
import com.modsync.app.ui.MainViewModel
import com.modsync.app.ui.theme.ModSyncTheme

class MainActivity : ComponentActivity() {

    private val viewModel: MainViewModel by viewModels()

    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        enableEdgeToEdge()
        setContent {
            ModSyncTheme {
                MainScreen(viewModel = viewModel)
            }
        }
    }
}

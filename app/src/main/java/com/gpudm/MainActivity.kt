package com.gpudm

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Tab
import androidx.compose.material3.TabRow
import androidx.compose.material3.Text
import androidx.compose.material3.darkColorScheme
import androidx.compose.material3.lightColorScheme
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.lifecycle.viewmodel.compose.viewModel
import com.gpudm.ui.AnalyzerScreen
import com.gpudm.ui.AnalyzerViewModel
import com.gpudm.ui.DashboardScreen
import com.gpudm.ui.DashboardViewModel
import com.gpudm.ui.PerGameScreen
import com.gpudm.ui.PerGameViewModel

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            MaterialTheme(colorScheme = if (isSystemInDarkTheme()) darkColorScheme() else lightColorScheme()) {
                Surface(Modifier.fillMaxSize()) {
                    var tab by rememberSaveable { mutableIntStateOf(0) }
                    val dash = viewModel<DashboardViewModel>()
                    val ana = viewModel<AnalyzerViewModel>()
                    val pg = viewModel<PerGameViewModel>()
                    Column(Modifier.fillMaxSize().windowInsetsPadding(WindowInsets.systemBars)) {
                        TabRow(selectedTabIndex = tab) {
                            Tab(selected = tab == 0, onClick = { tab = 0 }, text = { Text("Dasbor") })
                            Tab(selected = tab == 1, onClick = { tab = 1 }, text = { Text("Analisis") })
                            Tab(selected = tab == 2, onClick = { tab = 2 }, text = { Text("Per game") })
                        }
                        when (tab) {
                            0 -> DashboardScreen(dash)
                            1 -> AnalyzerScreen(ana)
                            else -> PerGameScreen(pg)
                        }
                    }
                }
            }
        }
    }
}

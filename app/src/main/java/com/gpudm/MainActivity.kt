package com.gpudm

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.NavigationBar
import androidx.compose.material3.NavigationBarItem
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.viewmodel.compose.viewModel
import com.gpudm.store.UiPrefsStore
import com.gpudm.ui.AnalyzerViewModel
import com.gpudm.ui.DashboardViewModel
import com.gpudm.ui.DriversScreen
import com.gpudm.ui.HomeScreen
import com.gpudm.ui.KernelViewModel
import com.gpudm.ui.PerGameViewModel
import com.gpudm.ui.TestingScreen
import com.gpudm.ui.VortexTheme

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        super.onCreate(savedInstanceState)
        setContent {
            val ctx = LocalContext.current
            var prefs by remember { mutableStateOf(UiPrefsStore.load(ctx)) }
            VortexTheme(prefs) {
                var tab by rememberSaveable { mutableIntStateOf(0) }
                val dash = viewModel<DashboardViewModel>()
                val ana = viewModel<AnalyzerViewModel>()
                val pg = viewModel<PerGameViewModel>()
                val km = viewModel<KernelViewModel>()
                Scaffold(
                    containerColor = MaterialTheme.colorScheme.background,
                    bottomBar = {
                        NavigationBar(containerColor = MaterialTheme.colorScheme.surface) {
                            NavigationBarItem(selected = tab == 0, onClick = { tab = 0 }, icon = { Text("◉") }, label = { Text("Beranda") })
                            NavigationBarItem(selected = tab == 1, onClick = { tab = 1 }, icon = { Text("◈") }, label = { Text("Driver") })
                            NavigationBarItem(selected = tab == 2, onClick = { tab = 2 }, icon = { Text("✦") }, label = { Text("Testing") })
                        }
                    }
                ) { pad ->
                    Box(Modifier.fillMaxSize().padding(pad)) {
                        when (tab) {
                            0 -> HomeScreen(dash, pg, km, prefs) { p -> prefs = p; UiPrefsStore.save(ctx, p) }
                            1 -> DriversScreen(pg)
                            else -> TestingScreen(pg, ana)
                        }
                    }
                }
            }
        }
    }
}

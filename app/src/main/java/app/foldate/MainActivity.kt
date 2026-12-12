// SPDX-License-Identifier: GPL-3.0-or-later
@file:OptIn(ExperimentalMaterial3Api::class)

package app.foldate

import android.app.Activity
import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.PrimaryTabRow
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Tab
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.unit.dp
import androidx.lifecycle.viewmodel.compose.viewModel
import app.foldate.fit.FitScreen
import app.foldate.fit.FitViewModel
import app.foldate.lab.LabScreen
import app.foldate.update.AboutDialog
import app.foldate.update.UpdatePrompt
import app.foldate.motion.FlowTab
import app.foldate.ui.theme.FoldateTheme

class MainActivity : ComponentActivity() {
    override fun onCreate(savedInstanceState: Bundle?) {
        enableEdgeToEdge()
        super.onCreate(savedInstanceState)
        val container = (application as FoldateApp).container
        setContent {
            FoldateTheme { FoldateRoot(this, container) }
        }
    }
}

private enum class AppTab(val title: String, val phase: String, val summary: String, val bullets: List<String>) {
    FIT("Fit", "", "", emptyList()),
    SPLIT(
        "Split", "Planned for Phase 2",
        "Split screen that works with every app.",
        listOf(
            "Checks whether Labs > Multi window for all apps is on, and takes you there.",
            "Ratings from other owners on which apps work well in split.",
            "One-tap pairs, and pairs that open when you unfold.",
        ),
    ),
    FLOW("Flow", "", "", emptyList()),
    LAB(
        "Lab", "Planned for Phase 5",
        "Side Home: send just one half of a split home.",
        listOf(
            "Slim handles under each half of a split.",
            "Swipe up on one to pick a new app for that half only.",
            "A prototype first; it becomes a feature only if it works reliably.",
        ),
    ),
}

@Composable
private fun FoldateRoot(activity: Activity, container: AppContainer) {
    // Re-detect when the window changes size (fold, unfold, rotate, split). The activity handles these itself.
    val windowSize = LocalWindowInfo.current.containerSize
    val profile = remember(windowSize) { container.deviceDetector.detect(activity) }
    var tabIndex by rememberSaveable { mutableIntStateOf(0) }
    var about by rememberSaveable { mutableStateOf(false) }
    UpdatePrompt(container.updater)
    if (about) AboutDialog(container.updater) { about = false }
    val tab = AppTab.entries[tabIndex]
    val fitVm: FitViewModel = viewModel { FitViewModel(container.appScanner) }

    Scaffold(
        topBar = {
            Column {
                TopAppBar(title = { Text("Foldate") }, actions = { TextButton(onClick = { about = true }) { Text("About") } })
                PrimaryTabRow(selectedTabIndex = tabIndex) {
                    AppTab.entries.forEachIndexed { i, t ->
                        Tab(selected = i == tabIndex, onClick = { tabIndex = i }, text = { Text(t.title) })
                    }
                }
            }
        },
    ) { padding ->
        Box(Modifier.padding(padding).fillMaxSize()) {
            when (tab) {
                AppTab.FIT -> FitScreen(profile, fitVm, container.iconCache)
                AppTab.FLOW -> FlowTab(profile, container.hingeProbe, container.motion)
                AppTab.LAB -> LabScreen(container.lab)
                else -> PlannedScreen(tab)
            }
        }
    }
}

@Composable
private fun PlannedScreen(tab: AppTab) {
    Column(
        verticalArrangement = Arrangement.spacedBy(12.dp),
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState())
            .padding(24.dp)
            .widthIn(max = 640.dp),
    ) {
        Text(tab.summary, style = MaterialTheme.typography.headlineSmall)
        Text(tab.phase, color = MaterialTheme.colorScheme.primary, style = MaterialTheme.typography.labelLarge)
        tab.bullets.forEach { Text("• $it", style = MaterialTheme.typography.bodyLarge) }
    }
}

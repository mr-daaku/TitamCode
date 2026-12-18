package com.example

import android.os.Bundle
import androidx.activity.ComponentActivity
import androidx.activity.compose.setContent
import androidx.activity.enableEdgeToEdge
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.lifecycle.viewmodel.compose.viewModel
import com.example.ui.theme.TitanCodeTheme
import com.example.workbench.TitanWorkbenchScreen
import com.example.workbench.WorkbenchViewModel

class MainActivity : ComponentActivity() {
  override fun onCreate(savedInstanceState: Bundle?) {
    super.onCreate(savedInstanceState)
    enableEdgeToEdge()
    setContent {
      val workbenchViewModel: WorkbenchViewModel = viewModel()
      val settings by workbenchViewModel.settings.collectAsState()
      TitanCodeTheme(themeId = settings.themeId) {
        TitanWorkbenchScreen(viewModel = workbenchViewModel)
      }
    }
  }
}

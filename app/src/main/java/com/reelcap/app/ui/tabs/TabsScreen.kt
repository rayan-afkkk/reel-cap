package com.reelcap.app.ui.tabs

import androidx.compose.material3.Text
import androidx.compose.runtime.Composable

@Composable
fun TabsScreen(onOpenProject: (com.reelcap.app.data.Project) -> Unit, onReplayOnboarding: () -> Unit, onOpenLicenses: () -> Unit) { Text("Tabs") }

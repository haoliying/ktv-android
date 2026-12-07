package com.singlab.ktv.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import com.singlab.ktv.viewmodel.MainViewModel

@Composable
fun KtvApp(
    viewModel: MainViewModel,
    onPickFolder: () -> Unit,
    onImportSubtitle: () -> Unit
) {
    var showSinger by remember { mutableStateOf(false) }
    val selectedSong by viewModel.selectedSong.collectAsState()

    LaunchedEffect(selectedSong) {
        if (selectedSong != null) showSinger = true
    }

    if (showSinger && selectedSong != null) {
        SingerScreen(
            viewModel = viewModel,
            onBack = { showSinger = false },
            onImportSubtitle = onImportSubtitle
        )
    } else {
        LibraryScreen(
            viewModel = viewModel,
            onPickFolder = onPickFolder,
            onResumeKaraoke = { if (selectedSong != null) showSinger = true }
        )
    }
}

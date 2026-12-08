package com.singlab.ktv.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.CreateNewFolder
import androidx.compose.material.icons.filled.FolderOpen
import androidx.compose.material.icons.filled.LibraryMusic
import androidx.compose.material.icons.filled.MusicNote
import androidx.compose.material.icons.filled.PlayCircle
import androidx.compose.material.icons.filled.Refresh
import androidx.compose.material.icons.filled.Search
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Badge
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.OutlinedTextFieldDefaults
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.singlab.ktv.data.SongEntity
import com.singlab.ktv.ui.components.BrandGradient
import com.singlab.ktv.ui.components.GlassButton
import com.singlab.ktv.ui.components.GradientButton
import com.singlab.ktv.ui.theme.Accent
import com.singlab.ktv.ui.theme.Primary
import com.singlab.ktv.ui.theme.SurfaceElevated
import com.singlab.ktv.viewmodel.MainViewModel
import java.util.Locale

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun LibraryScreen(
    viewModel: MainViewModel,
    onPickFolder: () -> Unit,
    onResumeKaraoke: () -> Unit = {}
) {
    val songs by viewModel.songs.collectAsState()
    val libraries by viewModel.libraries.collectAsState()
    val selectedSong by viewModel.selectedSong.collectAsState()
    var keyword by remember { mutableStateOf("") }
    var detailSong by remember { mutableStateOf<SongEntity?>(null) }

    Scaffold(
        topBar = {
            TopAppBar(
                title = {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Box(
                            Modifier
                                .size(38.dp)
                                .clip(RoundedCornerShape(12.dp))
                                .background(BrandGradient),
                            contentAlignment = Alignment.Center
                        ) {
                            Icon(Icons.Filled.LibraryMusic, null, tint = Color.White, modifier = Modifier.size(22.dp))
                        }
                        Spacer(Modifier.width(12.dp))
                        Column {
                            Text("唱享 KTV", fontWeight = FontWeight.Bold, fontSize = 19.sp)
                            Text("你的专属舞台", fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                        }
                    }
                },
                actions = {
                    if (selectedSong != null) {
                        TextButton(onClick = onResumeKaraoke) {
                            Icon(Icons.Filled.PlayCircle, null, tint = Accent, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(4.dp))
                            Text("返回播放", color = Accent, fontWeight = FontWeight.SemiBold)
                        }
                    }
                    IconButton(onClick = onPickFolder) {
                        Icon(Icons.Filled.CreateNewFolder, contentDescription = "添加曲库文件夹")
                    }
                }
            )
        }
    ) { padding ->
        Column(
            Modifier
                .fillMaxSize()
                .background(MaterialTheme.colorScheme.background)
                .padding(padding)
                .padding(horizontal = 16.dp, vertical = 10.dp)
        ) {
            OutlinedTextField(
                value = keyword,
                onValueChange = {
                    keyword = it
                    viewModel.setSearchKeyword(it)
                },
                modifier = Modifier.fillMaxWidth(),
                singleLine = true,
                shape = RoundedCornerShape(16.dp),
                leadingIcon = { Icon(Icons.Filled.Search, null, tint = Accent) },
                placeholder = { Text("搜索歌曲、歌手或文件名") },
                colors = OutlinedTextFieldDefaults.colors(
                    focusedBorderColor = Primary,
                    unfocusedBorderColor = SurfaceElevated,
                    focusedContainerColor = SurfaceElevated,
                    unfocusedContainerColor = SurfaceElevated
                )
            )

            Spacer(Modifier.height(14.dp))

            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                GradientButton(
                    "添加系统文件夹",
                    icon = Icons.Filled.FolderOpen,
                    onClick = onPickFolder,
                    modifier = Modifier.weight(1f)
                )
                GlassButton(
                    "扫描媒体库",
                    icon = Icons.Filled.Refresh,
                    onClick = { viewModel.scanAll() },
                    modifier = Modifier.weight(1f)
                )
            }

            if (libraries.isNotEmpty()) {
                Spacer(Modifier.height(18.dp))
                SectionTitle("已关联文件夹", libraries.size)
                Spacer(Modifier.height(8.dp))
                LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                    items(libraries, key = { it.uri }) { library ->
                        Card(
                            colors = CardDefaults.cardColors(containerColor = SurfaceElevated),
                            shape = RoundedCornerShape(14.dp)
                        ) {
                            Row(
                                Modifier.padding(horizontal = 14.dp, vertical = 10.dp),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Icon(Icons.Filled.FolderOpen, null, tint = Accent, modifier = Modifier.size(18.dp))
                                Spacer(Modifier.width(8.dp))
                                Text(library.displayName, style = MaterialTheme.typography.bodyMedium)
                            }
                        }
                    }
                }
            }

            Spacer(Modifier.height(18.dp))
            SectionTitle("我的曲库", songs.size)
            Spacer(Modifier.height(8.dp))

            if (songs.isEmpty()) {
                Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                    Column(horizontalAlignment = Alignment.CenterHorizontally) {
                        Icon(Icons.Filled.MusicNote, null, tint = Primary, modifier = Modifier.size(56.dp))
                        Spacer(Modifier.height(12.dp))
                        Text(
                            "曲库还是空的",
                            fontWeight = FontWeight.Bold,
                            fontSize = 18.sp,
                            color = MaterialTheme.colorScheme.onSurface
                        )
                        Spacer(Modifier.height(6.dp))
                        Text(
                            "添加系统文件夹或扫描媒体库，开始你的演唱",
                            style = MaterialTheme.typography.bodyMedium,
                            color = MaterialTheme.colorScheme.onSurfaceVariant
                        )
                    }
                }
            } else {
                LazyColumn(verticalArrangement = Arrangement.spacedBy(10.dp)) {
                    items(songs, key = { it.id }) { song ->
                        SongRow(
                            song = song,
                            onPlay = { viewModel.openSong(song) },
                            onDetails = { detailSong = song }
                        )
                    }
                }
            }
        }
    }

    val selected = detailSong
    if (selected != null) {
        SongDetailsDialog(
            song = selected,
            onDismiss = { detailSong = null },
            onPlay = {
                viewModel.openSong(selected)
                detailSong = null
            }
        )
    }
}

@Composable
private fun SectionTitle(title: String, count: Int) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Box(
            Modifier
                .size(4.dp, 18.dp)
                .clip(RoundedCornerShape(2.dp))
                .background(BrandGradient)
        )
        Spacer(Modifier.width(8.dp))
        Text(title, style = MaterialTheme.typography.titleLarge)
        Spacer(Modifier.width(8.dp))
        Badge { Text(count.toString()) }
    }
}

@Composable
private fun SongRow(song: SongEntity, onPlay: () -> Unit, onDetails: () -> Unit) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.cardColors(containerColor = SurfaceElevated)
    ) {
        Row(
            Modifier
                .fillMaxWidth()
                .padding(12.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            Box(
                Modifier
                    .size(48.dp)
                    .clip(RoundedCornerShape(14.dp))
                    .background(Brush.linearGradient(listOf(Primary, Accent))),
                contentAlignment = Alignment.Center
            ) {
                Icon(Icons.Filled.MusicNote, null, tint = Color.White, modifier = Modifier.size(26.dp))
            }
            Spacer(Modifier.width(12.dp))
            Column(
                Modifier
                    .weight(1f)
                    .clickable(onClick = onDetails)
            ) {
                Text(
                    text = displayFileName(song),
                    fontWeight = FontWeight.SemiBold,
                    fontSize = 15.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                Spacer(Modifier.height(3.dp))
                Text(
                    text = buildList {
                        if (song.artist.isNotBlank()) add(song.artist)
                        val d = formatDuration(song.durationMs)
                        if (d != "--:--") add(d)
                        if (song.path.isNotBlank()) add(song.path)
                    }.joinToString(" · "),
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
            if (song.hasLyric) {
                Badge { Text("字幕") }
                Spacer(Modifier.width(8.dp))
            }
            Box(
                Modifier
                    .clip(RoundedCornerShape(12.dp))
                    .background(BrandGradient)
                    .clickable(onClick = onPlay)
                    .padding(horizontal = 12.dp, vertical = 8.dp),
                contentAlignment = Alignment.Center
            ) {
                Text("演唱", color = Color.White, fontWeight = FontWeight.Bold, fontSize = 13.sp)
            }
        }
    }
}

@Composable
private fun SongDetailsDialog(
    song: SongEntity,
    onDismiss: () -> Unit,
    onPlay: () -> Unit
) {
    AlertDialog(
        onDismissRequest = onDismiss,
        title = { Text("文件详情", fontWeight = FontWeight.Bold) },
        text = {
            Column(Modifier.fillMaxWidth()) {
                InfoRow("文件名", displayFileName(song))
                InfoRow("文件位置", song.path.ifBlank { "未知" })
                InfoRow("来源", sourceLabel(song.libraryUri))
                InfoRow("文件类型", song.mimeType.ifBlank { "未知" })
                InfoRow("时长", formatDuration(song.durationMs))
                InfoRow("URI", song.uri)
            }
        },
        confirmButton = {
            TextButton(onClick = onPlay) { Text("演唱", color = Primary, fontWeight = FontWeight.Bold) }
        },
        dismissButton = {
            TextButton(onClick = onDismiss) { Text("关闭") }
        }
    )
}

@Composable
private fun InfoRow(label: String, value: String) {
    Column(Modifier.padding(vertical = 4.dp)) {
        Text(text = label, style = MaterialTheme.typography.labelMedium, color = Accent)
        Text(text = value, style = MaterialTheme.typography.bodyMedium)
    }
}

private fun displayFileName(song: SongEntity): String {
    return song.fileName.ifBlank { song.title }
}

private fun sourceLabel(libraryUri: String): String = when {
    libraryUri == "mediastore" -> "系统媒体库"
    libraryUri.startsWith("saf|") || libraryUri.startsWith("content://") -> "关联的系统文件夹"
    libraryUri.isBlank() -> "未知"
    else -> libraryUri
}

private fun formatDuration(ms: Long): String {
    if (ms <= 0) return "--:--"
    val totalSeconds = ms / 1000
    return String.format(
        Locale.ROOT,
        "%02d:%02d",
        totalSeconds / 60,
        totalSeconds % 60
    )
}

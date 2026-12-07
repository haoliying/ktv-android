package com.singlab.ktv.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.TextButton
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.ui.PlayerView
import com.singlab.ktv.lyric.LyricParser
import com.singlab.ktv.ui.theme.Accent
import com.singlab.ktv.ui.theme.ErrorRed
import com.singlab.ktv.ui.theme.SuccessGreen
import com.singlab.ktv.viewmodel.MainViewModel

@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun SingerScreen(viewModel: MainViewModel, onBack: () -> Unit, onImportSubtitle: () -> Unit) {
    val song by viewModel.selectedSong.collectAsState()
    val settings by viewModel.settings.collectAsState()
    val status by viewModel.status.collectAsState()
    val isPreparing by viewModel.isPreparing.collectAsState()
    val isRecording by viewModel.isRecording.collectAsState()
    val isGeneratingLyrics by viewModel.isGeneratingLyrics.collectAsState()
    val score by viewModel.score.collectAsState()
    val position by viewModel.playerPosition.collectAsState()
    val lyricLines by viewModel.lyricLines.collectAsState()
    val partialLyric by viewModel.partialLyric.collectAsState()
    val pendingReview by viewModel.pendingReview.collectAsState()
    val lastRecording by viewModel.lastRecording.collectAsState()

    Scaffold(
        topBar = {
            TopAppBar(
                title = { Text(song?.title ?: "演唱") },
                navigationIcon = {
                    IconButton(onClick = {
                        viewModel.leaveKaraoke()
                        viewModel.clearSelection()
                        onBack()
                    }) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "返回")
                    }
                }
            )
        }
    ) { padding ->
        Column(
            Modifier
                .fillMaxSize()
                .padding(padding)
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 8.dp)
        ) {
            AndroidView(
                factory = { context ->
                    PlayerView(context).apply { player = viewModel.player }
                },
                update = { view -> view.player = viewModel.player },
                modifier = Modifier
                    .fillMaxWidth()
                    .height(220.dp)
            )

            Spacer(Modifier.height(12.dp))

            Text(
                text = status,
                style = MaterialTheme.typography.bodyMedium,
                color = if (status.contains("失败") || status.contains("错误")) ErrorRed else Accent
            )
            if (isPreparing) {
                Spacer(Modifier.height(6.dp))
                LinearProgressIndicator(Modifier.fillMaxWidth())
            }

            Spacer(Modifier.height(12.dp))

            LyricsCard(lyricLines, position, partialLyric, isGeneratingLyrics, viewModel.speechAvailable)

            Spacer(Modifier.height(16.dp))

            Card(
                colors = CardDefaults.cardColors(
                    containerColor = MaterialTheme.colorScheme.surfaceVariant
                )
            ) {
                Column(Modifier.padding(16.dp)) {
                    Text("声音控制", style = MaterialTheme.typography.titleLarge)
                    Spacer(Modifier.height(8.dp))
                    SettingSlider(
                        label = "原唱压制",
                        value = settings.vocalSuppression,
                        range = 0f..1.5f,
                        display = { "${(it * 100).toInt()}%" },
                        onChange = { viewModel.setVocalSuppression(it) }
                    )
                    SettingSlider(
                        label = "原唱/伴奏音量",
                        value = settings.originalVolume,
                        range = 0f..1.5f,
                        display = { "${(it * 100).toInt()}%" },
                        onChange = { viewModel.setOriginalVolume(it) }
                    )
                    SettingSlider(
                        label = "麦克风音量",
                        value = settings.micVolume,
                        range = 0f..2f,
                        display = { "${(it * 100).toInt()}%" },
                        onChange = { viewModel.setMicVolume(it) }
                    )
                    Text(
                        "压制采用中置声道抵消：数值越高人声越弱，但过高会连带削弱鼓/贝斯等中置乐器。建议 40%~70%。调整后自动重建伴奏；音量实时生效。",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            Spacer(Modifier.height(16.dp))

            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Button(
                    onClick = { viewModel.startRecording() },
                    enabled = !isRecording && !isPreparing,
                    modifier = Modifier.weight(1f)
                ) {
                    Icon(Icons.Filled.Mic, contentDescription = null)
                    Spacer(Modifier.padding(4.dp))
                    Text("开始录音")
                }
                OutlinedButton(
                    onClick = { viewModel.stopRecording() },
                    enabled = isRecording,
                    modifier = Modifier.weight(1f)
                ) {
                    Icon(Icons.Filled.Stop, contentDescription = null)
                    Spacer(Modifier.padding(4.dp))
                    Text("停止评分")
                }
            }

            Spacer(Modifier.height(8.dp))

            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(onClick = { viewModel.pauseOrPlay() }, modifier = Modifier.weight(1f)) {
                    Icon(
                        if (isRecording) Icons.Filled.Stop else Icons.Filled.Pause,
                        contentDescription = null
                    )
                    Spacer(Modifier.padding(4.dp))
                    Text("暂停/播放")
                }
                OutlinedButton(onClick = { viewModel.replayFromStart() }, modifier = Modifier.weight(1f)) {
                    Icon(Icons.Filled.PlayArrow, contentDescription = null)
                    Spacer(Modifier.padding(4.dp))
                    Text("从头播放")
                }
            }

            Spacer(Modifier.height(8.dp))

            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(
                    onClick = {
                        if (isGeneratingLyrics) viewModel.stopLyricGeneration()
                        else viewModel.generateLyrics()
                    },
                    modifier = Modifier.weight(1f)
                ) {
                    Text(if (isGeneratingLyrics) "停止识别并保存" else "第一遍生成字幕")
                }
                OutlinedButton(
                    onClick = onImportSubtitle,
                    modifier = Modifier.weight(1f)
                ) {
                    Text("导入字幕文件")
                }
            }

            Spacer(Modifier.height(8.dp))

            Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                OutlinedButton(
                    onClick = { viewModel.shareLastRecording() },
                    modifier = Modifier.fillMaxWidth(),
                    enabled = lastRecording != null
                ) {
                    Icon(Icons.Filled.Share, contentDescription = null)
                    Spacer(Modifier.padding(4.dp))
                    Text(if (lastRecording != null) "分享上次录音" else "暂无保存的录音")
                }
            }

            Spacer(Modifier.height(16.dp))

            score?.let { result ->
                ScoreCard(result.score, result.comment, result.averageCents, result.coverage)
            }

            Spacer(Modifier.height(24.dp))
        }
    }

    if (pendingReview) {
        AlertDialog(
            onDismissRequest = { viewModel.discardRecording() },
            title = { Text("演唱评分完成") },
            text = {
                Text(
                    buildString {
                        append("本轮得分：${score?.score ?: 0} 分\n\n")
                        append(score?.comment.orEmpty())
                        append("\n\n是否保存这次录音？保存后可分享，丢弃则不保留文件。")
                    }
                )
            },
            confirmButton = {
                Button(onClick = { viewModel.confirmSaveRecording() }) { Text("保存录音") }
            },
            dismissButton = {
                TextButton(onClick = { viewModel.discardRecording() }) { Text("丢弃") }
            }
        )
    }
}

@Composable
private fun LyricsCard(
    lines: List<com.singlab.ktv.lyric.LyricLine>,
    positionMs: Long,
    partial: String,
    generating: Boolean,
    speechAvailable: Boolean
) {
    val activeIndex = LyricParser.activeIndex(lines, positionMs)
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceVariant
        )
    ) {
        Column(
            Modifier
                .fillMaxWidth()
                .padding(16.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Text("字幕", style = MaterialTheme.typography.titleLarge)
            Spacer(Modifier.height(8.dp))
            if (generating && partial.isNotBlank()) {
                Text("识别中：$partial", color = Accent, style = MaterialTheme.typography.bodyMedium)
                Spacer(Modifier.height(8.dp))
            }
            if (lines.isEmpty()) {
                Text(
                    if (speechAvailable)
                        "暂无字幕。点击“第一遍生成字幕”，系统会按原唱生成并保存，下次直接显示。"
                    else
                        "本机无语音识别服务，自动听写不可用。请点“导入字幕文件”加载 LRC/SRT/VTT；带内嵌字幕的视频会自动读取。",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center
                )
            } else {
                lines.forEachIndexed { index, line ->
                    val active = index == activeIndex
                    Text(
                        text = line.text,
                        color = if (active) Accent else MaterialTheme.colorScheme.onSurfaceVariant,
                        fontSize = if (active) 22.sp else 15.sp,
                        fontWeight = if (active) FontWeight.Bold else FontWeight.Normal,
                        textAlign = TextAlign.Center,
                        modifier = Modifier
                            .fillMaxWidth()
                            .background(
                                if (active) MaterialTheme.colorScheme.primary.copy(alpha = 0.08f)
                                else Color.Transparent
                            )
                            .padding(vertical = if (active) 8.dp else 4.dp)
                    )
                }
            }
        }
    }
}

@Composable
private fun SettingSlider(
    label: String,
    value: Float,
    range: ClosedFloatingPointRange<Float>,
    display: (Float) -> String,
    onChange: (Float) -> Unit
) {
    // 本地即时值：拖动时只更新 UI 与数值显示，松手才提交到 ViewModel。
    // 这样避免 Slider 每帧回调触发重建伴奏/seekTo(0) 造成的从头播放与并发报错。
    var local by remember(value) { mutableStateOf(value) }
    Column {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(label, style = MaterialTheme.typography.bodyLarge)
            Text(display(local), color = Accent, style = MaterialTheme.typography.bodyLarge)
        }
        Slider(
            value = local,
            onValueChange = { local = it },
            onValueChangeFinished = { onChange(local) },
            valueRange = range,
            modifier = Modifier.fillMaxWidth()
        )
    }
}

@Composable
private fun ScoreCard(score: Int, comment: String, averageCents: Float, coverage: Float) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        colors = CardDefaults.cardColors(
            containerColor = MaterialTheme.colorScheme.surfaceVariant
        )
    ) {
        Column(
            Modifier
                .fillMaxWidth()
                .padding(16.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Text("本轮得分", style = MaterialTheme.typography.titleLarge)
            Spacer(Modifier.height(4.dp))
            Text(
                text = score.toString(),
                fontSize = 56.sp,
                fontWeight = FontWeight.Bold,
                color = when {
                    score >= 85 -> SuccessGreen
                    score >= 60 -> Accent
                    else -> ErrorRed
                }
            )
            Spacer(Modifier.height(4.dp))
            Text(comment, style = MaterialTheme.typography.bodyLarge, textAlign = TextAlign.Center)
            Spacer(Modifier.height(8.dp))
            Text(
                "平均音准偏差：${averageCents.toInt()} 音分 · 覆盖率：${(coverage * 100).toInt()}%",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

package com.singlab.ktv.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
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
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.Lyrics
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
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
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.media3.ui.PlayerView
import com.singlab.ktv.lyric.LyricLine
import com.singlab.ktv.lyric.LyricParser
import com.singlab.ktv.ui.components.BrandGradient
import com.singlab.ktv.ui.components.DarkCardGradient
import com.singlab.ktv.ui.components.GlassButton
import com.singlab.ktv.ui.components.GradientButton
import com.singlab.ktv.ui.components.PinkGradient
import com.singlab.ktv.ui.theme.Accent
import com.singlab.ktv.ui.theme.ErrorRed
import com.singlab.ktv.ui.theme.Gold
import com.singlab.ktv.ui.theme.Primary
import com.singlab.ktv.ui.theme.SuccessGreen
import com.singlab.ktv.ui.theme.SurfaceElevated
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
                title = {
                    Column {
                        Text(song?.title ?: "演唱", fontWeight = FontWeight.Bold, fontSize = 18.sp)
                        Text("舞台就绪", fontSize = 11.sp, color = MaterialTheme.colorScheme.onSurfaceVariant)
                    }
                },
                navigationIcon = {
                    IconButton(onClick = onBack) {
                        Icon(Icons.AutoMirrored.Filled.ArrowBack, contentDescription = "返回曲库")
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
                .verticalScroll(rememberScrollState())
                .padding(horizontal = 16.dp, vertical = 10.dp)
        ) {
            // 视频舞台
            Box(
                Modifier
                    .fillMaxWidth()
                    .height(230.dp)
                    .shadow(16.dp, RoundedCornerShape(22.dp), ambientColor = Primary.copy(alpha = 0.35f))
                    .clip(RoundedCornerShape(22.dp))
                    .background(DarkCardGradient)
            ) {
                AndroidView(
                    factory = { context -> PlayerView(context).apply { player = viewModel.player } },
                    update = { view -> view.player = viewModel.player },
                    modifier = Modifier.fillMaxSize()
                )
                if (isRecording) {
                    Box(
                        Modifier
                            .align(Alignment.TopStart)
                            .padding(12.dp)
                            .clip(RoundedCornerShape(20.dp))
                            .background(ErrorRed.copy(alpha = 0.9f))
                            .padding(horizontal = 12.dp, vertical = 6.dp)
                    ) {
                        Row(verticalAlignment = Alignment.CenterVertically) {
                            Box(Modifier.size(8.dp).clip(RoundedCornerShape(4.dp)).background(Color.White))
                            Spacer(Modifier.width(6.dp))
                            Text("录音中", color = Color.White, fontWeight = FontWeight.Bold, fontSize = 12.sp)
                        }
                    }
                }
            }

            Spacer(Modifier.height(14.dp))

            // 状态条
            StatusBar(status, isPreparing)

            Spacer(Modifier.height(14.dp))

            LyricsCard(lyricLines, position, partialLyric, isGeneratingLyrics, viewModel.speechAvailable)

            Spacer(Modifier.height(16.dp))

            // 声音控制
            Card(
                shape = RoundedCornerShape(20.dp),
                colors = CardDefaults.cardColors(containerColor = SurfaceElevated)
            ) {
                Column(Modifier.padding(16.dp)) {
                    SectionLabel("声音控制", Icons.Filled.Tune)
                    Spacer(Modifier.height(14.dp))
                    SettingSlider(
                        label = "原唱压制",
                        value = settings.vocalSuppression,
                        range = 0f..1.5f,
                        display = { "${(it * 100).toInt()}%" },
                        onChange = { viewModel.setVocalSuppression(it) }
                    )
                    Spacer(Modifier.height(10.dp))
                    SettingSlider(
                        label = "原唱/伴奏音量",
                        value = settings.originalVolume,
                        range = 0f..1.5f,
                        display = { "${(it * 100).toInt()}%" },
                        onChange = { viewModel.setOriginalVolume(it) }
                    )
                    Spacer(Modifier.height(10.dp))
                    SettingSlider(
                        label = "麦克风音量",
                        value = settings.micVolume,
                        range = 0f..2f,
                        display = { "${(it * 100).toInt()}%" },
                        onChange = { viewModel.setMicVolume(it) }
                    )
                    Spacer(Modifier.height(12.dp))
                    Text(
                        "中置声道抵消：数值越高人声越弱，过高会连带削弱鼓/贝斯等中置乐器。建议 40%~70%。",
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }

            Spacer(Modifier.height(16.dp))

            // 主操作：录音 / 停止
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                GradientButton(
                    "开始录音",
                    icon = Icons.Filled.Mic,
                    onClick = { viewModel.startRecording() },
                    enabled = !isRecording && !isPreparing,
                    gradient = PinkGradient,
                    modifier = Modifier.weight(1f)
                )
                GlassButton(
                    if (isRecording) "停止评分" else "未录音",
                    icon = Icons.Filled.Stop,
                    onClick = { viewModel.stopRecording() },
                    enabled = isRecording,
                    accent = ErrorRed,
                    modifier = Modifier.weight(1f)
                )
            }

            Spacer(Modifier.height(10.dp))

            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                GlassButton(
                    "暂停/播放",
                    icon = Icons.Filled.Pause,
                    onClick = { viewModel.pauseOrPlay() },
                    modifier = Modifier.weight(1f)
                )
                GlassButton(
                    "从头播放",
                    icon = Icons.Filled.PlayArrow,
                    onClick = { viewModel.replayFromStart() },
                    modifier = Modifier.weight(1f)
                )
            }

            Spacer(Modifier.height(10.dp))

            // 字幕操作
            Row(horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                GlassButton(
                    if (isGeneratingLyrics) "停止识别并保存" else "生成字幕",
                    icon = Icons.Filled.Lyrics,
                    onClick = {
                        if (isGeneratingLyrics) viewModel.stopLyricGeneration()
                        else viewModel.generateLyrics()
                    },
                    modifier = Modifier.weight(1f)
                )
                GlassButton(
                    "导入字幕",
                    icon = Icons.Filled.Lyrics,
                    onClick = onImportSubtitle,
                    modifier = Modifier.weight(1f)
                )
            }

            Spacer(Modifier.height(10.dp))

            GlassButton(
                if (lastRecording != null) "分享上次录音" else "暂无保存的录音",
                icon = Icons.Filled.Share,
                onClick = { viewModel.shareLastRecording() },
                enabled = lastRecording != null,
                modifier = Modifier.fillMaxWidth()
            )

            Spacer(Modifier.height(18.dp))

            score?.let { result ->
                ScoreCard(result.score, result.comment, result.averageCents, result.coverage)
            }

            Spacer(Modifier.height(24.dp))
        }
    }

    if (pendingReview) {
        AlertDialog(
            onDismissRequest = { viewModel.discardRecording() },
            title = { Text("演唱评分完成", fontWeight = FontWeight.Bold) },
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
private fun StatusBar(status: String, isPreparing: Boolean) {
    val isError = status.contains("失败") || status.contains("错误")
    Card(
        shape = RoundedCornerShape(14.dp),
        colors = CardDefaults.cardColors(
            containerColor = if (isError) ErrorRed.copy(alpha = 0.12f) else Accent.copy(alpha = 0.10f)
        )
    ) {
        Row(
            Modifier.fillMaxWidth().padding(horizontal = 14.dp, vertical = 10.dp),
            verticalAlignment = Alignment.CenterVertically
        ) {
            if (isPreparing) {
                CircularProgressIndicator(Modifier.size(16.dp), strokeWidth = 2.dp, color = Accent)
                Spacer(Modifier.width(10.dp))
            } else {
                Box(Modifier.size(8.dp).clip(RoundedCornerShape(4.dp)).background(if (isError) ErrorRed else Accent))
                Spacer(Modifier.width(10.dp))
            }
            Text(
                status,
                style = MaterialTheme.typography.bodyMedium,
                color = if (isError) ErrorRed else Accent,
                modifier = Modifier.weight(1f)
            )
        }
    }
}

@Composable
private fun SectionLabel(text: String, icon: androidx.compose.ui.graphics.vector.ImageVector) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        Icon(icon, null, tint = Accent, modifier = Modifier.size(20.dp))
        Spacer(Modifier.width(8.dp))
        Text(text, fontWeight = FontWeight.Bold, fontSize = 16.sp)
    }
}

@Composable
private fun LyricsCard(
    lines: List<LyricLine>,
    positionMs: Long,
    partial: String,
    generating: Boolean,
    speechAvailable: Boolean
) {
    val activeIndex = LyricParser.activeIndex(lines, positionMs)
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(20.dp),
        colors = CardDefaults.cardColors(containerColor = SurfaceElevated)
    ) {
        Column(
            Modifier.fillMaxWidth().padding(16.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            SectionLabel("字幕", Icons.Filled.Lyrics)
            Spacer(Modifier.height(12.dp))
            if (generating && partial.isNotBlank()) {
                Text("识别中：$partial", color = Accent, style = MaterialTheme.typography.bodyMedium)
                LinearProgressIndicator(Modifier.fillMaxWidth(), color = Accent, trackColor = Primary.copy(alpha = 0.15f))
                Spacer(Modifier.height(10.dp))
            }
            if (lines.isEmpty()) {
                Text(
                    if (speechAvailable)
                        "暂无字幕。点击“生成字幕”，系统会按原唱生成并保存，下次直接显示。"
                    else
                        "本机无语音识别服务。请点“导入字幕”加载 LRC/SRT/VTT；带内嵌字幕的视频会自动读取。",
                    style = MaterialTheme.typography.bodyMedium,
                    color = MaterialTheme.colorScheme.onSurfaceVariant,
                    textAlign = TextAlign.Center
                )
            } else {
                lines.forEachIndexed { index, line ->
                    val active = index == activeIndex
                    Text(
                        text = line.text,
                        color = if (active) Color.White else MaterialTheme.colorScheme.onSurfaceVariant,
                        fontSize = if (active) 22.sp else 15.sp,
                        fontWeight = if (active) FontWeight.Bold else FontWeight.Normal,
                        textAlign = TextAlign.Center,
                        modifier = Modifier
                            .fillMaxWidth()
                            .clip(RoundedCornerShape(12.dp))
                            .background(
                                if (active) Brush.linearGradient(
                                    listOf(Primary.copy(alpha = 0.45f), Accent.copy(alpha = 0.25f))
                                ) else Brush.linearGradient(listOf(Color.Transparent, Color.Transparent))
                            )
                            .padding(vertical = if (active) 10.dp else 5.dp)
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
    var local by remember(value) { mutableStateOf(value) }
    Column {
        Row(Modifier.fillMaxWidth(), horizontalArrangement = Arrangement.SpaceBetween) {
            Text(label, style = MaterialTheme.typography.bodyLarge)
            Text(display(local), color = Accent, fontWeight = FontWeight.Bold, style = MaterialTheme.typography.bodyLarge)
        }
        Spacer(Modifier.height(2.dp))
        Slider(
            value = local,
            onValueChange = { local = it },
            onValueChangeFinished = { onChange(local) },
            valueRange = range,
            colors = SliderDefaults.colors(
                thumbColor = Primary,
                activeTrackColor = Primary,
                inactiveTrackColor = SurfaceElevated,
                activeTickColor = Color.Transparent,
                inactiveTickColor = Color.Transparent
            ),
            modifier = Modifier.fillMaxWidth()
        )
    }
}

@Composable
private fun ScoreCard(score: Int, comment: String, averageCents: Float, coverage: Float) {
    Card(
        modifier = Modifier.fillMaxWidth(),
        shape = RoundedCornerShape(22.dp),
        colors = CardDefaults.cardColors(containerColor = SurfaceElevated)
    ) {
        Column(
            Modifier.fillMaxWidth().padding(20.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Filled.GraphicEq, null, tint = Gold, modifier = Modifier.size(20.dp))
                Spacer(Modifier.width(8.dp))
                Text("本轮得分", fontWeight = FontWeight.Bold, fontSize = 16.sp)
            }
            Spacer(Modifier.height(6.dp))
            val scoreColor = when {
                score >= 85 -> SuccessGreen
                score >= 60 -> Gold
                else -> ErrorRed
            }
            Text(
                text = score.toString(),
                fontSize = 60.sp,
                fontWeight = FontWeight.Black,
                color = scoreColor
            )
            Spacer(Modifier.height(4.dp))
            Text(comment, style = MaterialTheme.typography.bodyLarge, textAlign = TextAlign.Center)
            Spacer(Modifier.height(10.dp))
            Text(
                "平均音准偏差：${averageCents.toInt()} 音分 · 覆盖率：${(coverage * 100).toInt()}%",
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

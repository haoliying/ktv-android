package com.singlab.ktv.ui

import android.app.Activity
import android.content.Context
import android.content.ContextWrapper
import android.content.pm.ActivityInfo
import android.view.WindowManager
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.slideInVertically
import androidx.compose.animation.slideOutVertically
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBarsPadding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.wrapContentHeight
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Fullscreen
import androidx.compose.material.icons.filled.FullscreenExit
import androidx.compose.material.icons.filled.GraphicEq
import androidx.compose.material.icons.filled.Lyrics
import androidx.compose.material.icons.filled.Mic
import androidx.compose.material.icons.filled.MoreVert
import androidx.compose.material.icons.filled.Pause
import androidx.compose.material.icons.filled.PlayArrow
import androidx.compose.material.icons.filled.Replay
import androidx.compose.material.icons.filled.Share
import androidx.compose.material.icons.filled.Stop
import androidx.compose.material.icons.filled.Tune
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.CardDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Slider
import androidx.compose.material3.SliderDefaults
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.shadow
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.core.view.WindowCompat
import androidx.core.view.WindowInsetsCompat
import androidx.core.view.WindowInsetsControllerCompat
import androidx.media3.ui.AspectRatioFrameLayout
import androidx.media3.ui.PlayerView
import com.singlab.ktv.lyric.LyricLine
import com.singlab.ktv.lyric.LyricParser
import com.singlab.ktv.ui.components.BrandGradient
import com.singlab.ktv.ui.components.DarkCardGradient
import com.singlab.ktv.ui.components.PinkGradient
import com.singlab.ktv.ui.theme.Accent
import com.singlab.ktv.ui.theme.ErrorRed
import com.singlab.ktv.ui.theme.Gold
import com.singlab.ktv.ui.theme.Primary
import com.singlab.ktv.ui.theme.SuccessGreen
import com.singlab.ktv.ui.theme.SurfaceElevated
import com.singlab.ktv.viewmodel.MainViewModel
import kotlinx.coroutines.delay

private enum class StagePanel { TUNE, MORE }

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

    var fullscreen by rememberSaveable { mutableStateOf(false) }
    var controlsVisible by rememberSaveable { mutableStateOf(true) }
    var panel by remember { mutableStateOf<StagePanel?>(null) }
    var isPlaying by remember { mutableStateOf(viewModel.player.isPlaying) }

    val context = LocalContext.current
    val activity = context.findActivity()

    // 播放状态轮询，用于暂停/播放图标
    LaunchedEffect(Unit) {
        while (true) {
            isPlaying = viewModel.player.isPlaying
            delay(250)
        }
    }

    // 进入舞台：内容绘制到系统栏之后；退出时恢复系统栏与方向
    DisposableEffect(Unit) {
        val window = activity.window
        WindowCompat.setDecorFitsSystemWindows(window, false)
        onDispose {
            WindowCompat.setDecorFitsSystemWindows(window, true)
            val controller = WindowCompat.getInsetsController(window, window.decorView)
            controller.show(WindowInsetsCompat.Type.systemBars())
            activity.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
            window.attributes = window.attributes.apply {
                screenBrightness = WindowManager.LayoutParams.BRIGHTNESS_OVERRIDE_NONE
            }
        }
    }

    // 全屏：隐藏状态栏/导航栏并切横屏；点击画面可临时唤出控件
    DisposableEffect(fullscreen) {
        val window = activity.window
        val controller = WindowCompat.getInsetsController(window, window.decorView)
        if (fullscreen) {
            controller.hide(WindowInsetsCompat.Type.systemBars())
            controller.systemBarsBehavior =
                WindowInsetsControllerCompat.BEHAVIOR_SHOW_TRANSIENT_BARS_BY_SWIPE
            activity.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_LANDSCAPE
            controlsVisible = false
        } else {
            controller.show(WindowInsetsCompat.Type.systemBars())
            activity.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
            controlsVisible = true
        }
        onDispose {
            controller.show(WindowInsetsCompat.Type.systemBars())
            activity.requestedOrientation = ActivityInfo.SCREEN_ORIENTATION_UNSPECIFIED
        }
    }

    Box(Modifier.fillMaxSize().background(Color.Black)) {
        // 1. 视频舞台：铺满整个屏幕，点击画面切换控件显隐
        Box(
            Modifier
                .fillMaxSize()
                .pointerInput(Unit) {
                    detectTapGestures(onTap = { controlsVisible = !controlsVisible })
                }
        ) {
            AndroidView(
                factory = { ctx ->
                    PlayerView(ctx).apply {
                        useController = false
                        resizeMode = AspectRatioFrameLayout.RESIZE_MODE_FIT
                        player = viewModel.player
                    }
                },
                update = { view -> view.player = viewModel.player },
                modifier = Modifier.fillMaxSize()
            )
        }

        // 2. 上下渐变遮罩，保证悬浮控件与歌词可读
        AnimatedVisibility(
            visible = controlsVisible,
            enter = fadeIn(),
            exit = fadeOut()
        ) {
            Box(Modifier.fillMaxSize()) {
                Box(
                    Modifier
                        .align(Alignment.TopCenter)
                        .fillMaxWidth()
                        .height(150.dp)
                        .background(
                            Brush.verticalGradient(
                                listOf(Color.Black.copy(alpha = 0.72f), Color.Transparent)
                            )
                        )
                )
                Box(
                    Modifier
                        .align(Alignment.BottomCenter)
                        .fillMaxWidth()
                        .height(260.dp)
                        .background(
                            Brush.verticalGradient(
                                listOf(Color.Transparent, Color.Black.copy(alpha = 0.85f))
                            )
                        )
                )
            }
        }

        // 3. KTV 描边歌词，悬浮在画面中下部
        FloatingLyrics(
            lines = lyricLines,
            positionMs = position,
            partial = partialLyric,
            generating = isGeneratingLyrics,
            modifier = Modifier.align(Alignment.BottomCenter),
            bottomPadding = if (controlsVisible) 108.dp else 44.dp
        )

        // 4. 顶部悬浮栏
        AnimatedVisibility(
            visible = controlsVisible && panel == null,
            enter = fadeIn() + slideInVertically(initialOffsetY = { -it / 2 }),
            exit = fadeOut() + slideOutVertically(targetOffsetY = { -it / 2 })
        ) {
            Row(
                Modifier
                    .align(Alignment.TopCenter)
                    .fillMaxWidth()
                    .statusBarsPadding()
                    .padding(horizontal = 14.dp, vertical = 10.dp),
                verticalAlignment = Alignment.CenterVertically
            ) {
                GlassCircle(icon = Icons.AutoMirrored.Filled.ArrowBack, label = "曲库", onClick = onBack)
                Spacer(Modifier.width(12.dp))
                Column(Modifier.weight(1f)) {
                    Text(
                        song?.title ?: "演唱",
                        color = Color.White,
                        fontWeight = FontWeight.Bold,
                        fontSize = 17.sp,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis
                    )
                    Text(
                        if (isRecording) "● 录音中" else "舞台就绪",
                        color = if (isRecording) ErrorRed else Accent,
                        fontSize = 11.sp
                    )
                }
                GlassCircle(
                    icon = if (fullscreen) Icons.Filled.FullscreenExit else Icons.Filled.Fullscreen,
                    label = if (fullscreen) "退出" else "全屏",
                    onClick = { fullscreen = !fullscreen }
                )
            }
        }

        // 5. 状态提示（轻提示，不占版面）
        AnimatedVisibility(
            visible = controlsVisible && panel == null && status.isNotBlank(),
            enter = fadeIn(),
            exit = fadeOut()
        ) {
            Box(
                Modifier
                    .align(Alignment.TopCenter)
                    .statusBarsPadding()
                    .padding(top = 76.dp)
                    .clip(RoundedCornerShape(20.dp))
                    .background(Color.Black.copy(alpha = 0.55f))
                    .padding(horizontal = 14.dp, vertical = 6.dp)
            ) {
                Text(
                    status,
                    color = Color.White.copy(alpha = 0.92f),
                    fontSize = 12.sp,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
            }
        }

        // 6. 底部悬浮控制条（核心按钮常驻，其余收进面板）
        AnimatedVisibility(
            visible = controlsVisible && panel == null,
            enter = fadeIn() + slideInVertically(initialOffsetY = { it / 2 }),
            exit = fadeOut() + slideOutVertically(targetOffsetY = { it / 2 })
        ) {
            Row(
                Modifier
                    .align(Alignment.BottomCenter)
                    .fillMaxWidth()
                    .navigationBarsPadding()
                    .padding(horizontal = 12.dp, vertical = 14.dp),
                horizontalArrangement = Arrangement.SpaceEvenly,
                verticalAlignment = Alignment.Bottom
            ) {
                // 录音 / 停止（主按钮）
                Column(horizontalAlignment = Alignment.CenterHorizontally) {
                    Box(
                        Modifier
                            .size(62.dp)
                            .shadow(18.dp, CircleShape, ambientColor = Primary.copy(alpha = 0.6f))
                            .clip(CircleShape)
                            .background(if (isRecording) Brush.linearGradient(listOf(ErrorRed, Color(0xFFB3244B))) else PinkGradient)
                            .clickable(enabled = !isPreparing, onClick = {
                                if (isRecording) viewModel.stopRecording() else viewModel.startRecording()
                            }),
                        contentAlignment = Alignment.Center
                    ) {
                        if (isPreparing) {
                            CircularProgressIndicator(Modifier.size(26.dp), color = Color.White, strokeWidth = 2.dp)
                        } else {
                            Icon(
                                if (isRecording) Icons.Filled.Stop else Icons.Filled.Mic,
                                contentDescription = null,
                                tint = Color.White,
                                modifier = Modifier.size(28.dp)
                            )
                        }
                    }
                    Spacer(Modifier.height(4.dp))
                    Text(if (isRecording) "停止评分" else "录音", color = Color.White, fontSize = 11.sp)
                }

                GlassCircle(
                    icon = if (isPlaying) Icons.Filled.Pause else Icons.Filled.PlayArrow,
                    label = if (isPlaying) "暂停" else "播放",
                    onClick = { viewModel.pauseOrPlay() }
                )
                GlassCircle(
                    icon = Icons.Filled.Replay,
                    label = "重唱",
                    onClick = { viewModel.replayFromStart() }
                )
                GlassCircle(
                    icon = Icons.Filled.Tune,
                    label = "调音",
                    onClick = { panel = StagePanel.TUNE }
                )
                GlassCircle(
                    icon = Icons.Filled.MoreVert,
                    label = "更多",
                    onClick = { panel = StagePanel.MORE }
                )
            }
        }

        // 7. 弹出面板：调音 / 字幕与评分
        AnimatedVisibility(
            visible = panel != null,
            enter = fadeIn(),
            exit = fadeOut()
        ) {
            Box(
                Modifier
                    .fillMaxSize()
                    .background(Color.Black.copy(alpha = 0.55f))
                    .clickable { panel = null },
                contentAlignment = Alignment.BottomCenter
            ) {
                Column(
                    Modifier
                        .fillMaxWidth()
                        .wrapContentHeight()
                        .heightIn(max = 460.dp)
                        .navigationBarsPadding()
                        .padding(horizontal = 12.dp, vertical = 14.dp)
                        .clip(RoundedCornerShape(24.dp))
                        .background(DarkCardGradient)
                        .border(1.dp, Accent.copy(alpha = 0.25f), RoundedCornerShape(24.dp))
                        .clickable(enabled = false) { }
                        .padding(18.dp)
                        .verticalScroll(rememberScrollState())
                ) {
                    Row(verticalAlignment = Alignment.CenterVertically) {
                        Icon(
                            if (panel == StagePanel.TUNE) Icons.Filled.Tune else Icons.Filled.GraphicEq,
                            contentDescription = null,
                            tint = Accent,
                            modifier = Modifier.size(20.dp)
                        )
                        Spacer(Modifier.width(8.dp))
                        Text(
                            if (panel == StagePanel.TUNE) "声音控制" else "字幕与演唱",
                            color = Color.White,
                            fontWeight = FontWeight.Bold,
                            fontSize = 17.sp,
                            modifier = Modifier.weight(1f)
                        )
                        IconButton(onClick = { panel = null }) {
                            Icon(Icons.Filled.Close, contentDescription = "关闭", tint = Color.White.copy(0.75f))
                        }
                    }
                    Spacer(Modifier.height(12.dp))

                    when (panel) {
                        StagePanel.TUNE -> {
                            SettingSlider(
                                label = "原唱压制",
                                value = settings.vocalSuppression,
                                range = 0f..1.5f,
                                display = { "${(it * 100).toInt()}%" },
                                onChange = { viewModel.setVocalSuppression(it) }
                            )
                            Spacer(Modifier.height(12.dp))
                            SettingSlider(
                                label = "原唱/伴奏音量",
                                value = settings.originalVolume,
                                range = 0f..1.5f,
                                display = { "${(it * 100).toInt()}%" },
                                onChange = { viewModel.setOriginalVolume(it) }
                            )
                            Spacer(Modifier.height(12.dp))
                            SettingSlider(
                                label = "麦克风音量",
                                value = settings.micVolume,
                                range = 0f..2f,
                                display = { "${(it * 100).toInt()}%" },
                                onChange = { viewModel.setMicVolume(it) }
                            )
                            Spacer(Modifier.height(10.dp))
                            Text(
                                "中置声道抵消：数值越高人声越弱，过高会连带削弱鼓/贝斯等中置乐器。建议 40%~70%。",
                                style = MaterialTheme.typography.bodySmall,
                                color = Color.White.copy(alpha = 0.6f)
                            )
                        }

                        StagePanel.MORE -> {
                            PanelButton(
                                text = if (isGeneratingLyrics) "停止识别并保存" else "生成字幕",
                                icon = Icons.Filled.Lyrics,
                                accent = Accent,
                                enabled = true
                            ) {
                                if (isGeneratingLyrics) viewModel.stopLyricGeneration()
                                else viewModel.generateLyrics()
                            }
                            Spacer(Modifier.height(10.dp))
                            PanelButton("导入字幕 (LRC/SRT/VTT)", Icons.Filled.Lyrics, Primary) {
                                onImportSubtitle()
                            }
                            if (isGeneratingLyrics && partialLyric.isNotBlank()) {
                                Spacer(Modifier.height(10.dp))
                                Text("识别中：$partialLyric", color = Accent, fontSize = 13.sp)
                                LinearProgressIndicator(
                                    Modifier.fillMaxWidth(),
                                    color = Accent,
                                    trackColor = Primary.copy(alpha = 0.15f)
                                )
                            }
                            if (!viewModel.speechAvailable) {
                                Spacer(Modifier.height(10.dp))
                                Text(
                                    "本机无语音识别服务，可用「导入字幕」或播放带内嵌字幕的视频。",
                                    style = MaterialTheme.typography.bodySmall,
                                    color = Color.White.copy(alpha = 0.6f)
                                )
                            }
                            Spacer(Modifier.height(12.dp))
                            PanelButton(
                                text = if (lastRecording != null) "分享上次录音" else "暂无保存的录音",
                                icon = Icons.Filled.Share,
                                accent = Gold,
                                enabled = lastRecording != null
                            ) { viewModel.shareLastRecording() }
                            score?.let { result ->
                                Spacer(Modifier.height(14.dp))
                                ScoreCard(result.score, result.comment, result.averageCents, result.coverage)
                            }
                        }

                        else -> Unit
                    }
                }
            }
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

/** KTV 风格描边歌词：当前行高亮放大，上下文行弱化，直接叠在视频画面上。 */
@Composable
private fun FloatingLyrics(
    lines: List<LyricLine>,
    positionMs: Long,
    partial: String,
    generating: Boolean,
    modifier: Modifier = Modifier,
    bottomPadding: Dp
) {
    val activeIndex = LyricParser.activeIndex(lines, positionMs)
    val strokePx = with(LocalDensity.current) { 5.dp.toPx() }
    Column(
        modifier
            .fillMaxWidth()
            .padding(horizontal = 16.dp)
            .padding(bottom = bottomPadding),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.spacedBy(6.dp)
    ) {
        if (lines.isEmpty()) {
            if (generating && partial.isNotBlank()) {
                LyricStroke(
                    text = "识别中：$partial",
                    color = Accent,
                    fontSize = 20.sp,
                    strokePx = strokePx
                )
            } else if (generating) {
                LyricStroke("正在聆听原唱…", Color.White, 18.sp, strokePx)
            }
            // 无字幕时不显示占位文案，保持画面干净；提示在「更多」面板中
            return@Column
        }
        val start = (activeIndex - 1).coerceAtLeast(0)
        val end = (activeIndex + 1).coerceAtMost(lines.lastIndex)
        for (i in start..end) {
            val active = i == activeIndex
            LyricStroke(
                text = lines[i].text,
                color = if (active) Color.White else Color.White.copy(alpha = 0.55f),
                fontSize = if (active) 30.sp else 18.sp,
                strokePx = strokePx,
                bold = active
            )
        }
        if (generating && partial.isNotBlank()) {
            Spacer(Modifier.height(2.dp))
            LyricStroke("识别中：$partial", Accent, 15.sp, strokePx)
        }
    }
}

@Composable
private fun LyricStroke(
    text: String,
    color: Color,
    fontSize: androidx.compose.ui.unit.TextUnit,
    strokePx: Float,
    bold: Boolean = false
) {
    Box(contentAlignment = Alignment.Center) {
        Text(
            text = text,
            fontSize = fontSize,
            fontWeight = FontWeight.Black,
            textAlign = TextAlign.Center,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            style = TextStyle(drawStyle = Stroke(width = strokePx)),
            color = Color.Black.copy(alpha = 0.85f)
        )
        Text(
            text = text,
            fontSize = fontSize,
            fontWeight = if (bold) FontWeight.Black else FontWeight.Bold,
            textAlign = TextAlign.Center,
            maxLines = 2,
            overflow = TextOverflow.Ellipsis,
            color = color
        )
    }
}

@Composable
private fun GlassCircle(
    icon: ImageVector,
    label: String,
    onClick: () -> Unit,
    enabled: Boolean = true,
    accent: Color = Accent,
    diameter: Dp = 52.dp
) {
    Column(horizontalAlignment = Alignment.CenterHorizontally) {
        Box(
            Modifier
                .size(diameter)
                .clip(CircleShape)
                .background(Color.Black.copy(alpha = 0.42f))
                .border(1.dp, accent.copy(alpha = if (enabled) 0.65f else 0.2f), CircleShape)
                .clickable(enabled = enabled, onClick = onClick),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                icon,
                contentDescription = label,
                tint = if (enabled) accent else Color(0xFF6B6B7D),
                modifier = Modifier.size(22.dp)
            )
        }
        Spacer(Modifier.height(4.dp))
        Text(label, color = Color.White.copy(alpha = 0.88f), fontSize = 11.sp, maxLines = 1)
    }
}

@Composable
private fun PanelButton(
    text: String,
    icon: ImageVector,
    accent: Color,
    enabled: Boolean = true,
    onClick: () -> Unit
) {
    val shape = RoundedCornerShape(14.dp)
    Box(
        Modifier
            .fillMaxWidth()
            .height(48.dp)
            .clip(shape)
            .background(accent.copy(alpha = if (enabled) 0.14f else 0.06f))
            .border(1.dp, accent.copy(alpha = if (enabled) 0.5f else 0.18f), shape)
            .clickable(enabled = enabled, onClick = onClick)
            .padding(horizontal = 16.dp),
        contentAlignment = Alignment.CenterStart
    ) {
        Row(verticalAlignment = Alignment.CenterVertically) {
            Icon(
                icon,
                contentDescription = null,
                tint = if (enabled) accent else Color(0xFF6B6B7D),
                modifier = Modifier.size(20.dp)
            )
            Spacer(Modifier.width(10.dp))
            Text(
                text,
                color = if (enabled) accent else Color(0xFF6B6B7D),
                fontWeight = FontWeight.SemiBold,
                fontSize = 14.sp
            )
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
            Text(label, color = Color.White, style = MaterialTheme.typography.bodyLarge)
            Text(display(local), color = Accent, fontWeight = FontWeight.Bold, style = MaterialTheme.typography.bodyLarge)
        }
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
        shape = RoundedCornerShape(18.dp),
        colors = CardDefaults.cardColors(containerColor = SurfaceElevated)
    ) {
        Column(
            Modifier.fillMaxWidth().padding(18.dp),
            horizontalAlignment = Alignment.CenterHorizontally
        ) {
            Row(verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Filled.GraphicEq, null, tint = Gold, modifier = Modifier.size(18.dp))
                Spacer(Modifier.width(8.dp))
                Text("本轮得分", color = Color.White, fontWeight = FontWeight.Bold, fontSize = 15.sp)
            }
            val scoreColor = when {
                score >= 85 -> SuccessGreen
                score >= 60 -> Gold
                else -> ErrorRed
            }
            Text(score.toString(), fontSize = 52.sp, fontWeight = FontWeight.Black, color = scoreColor)
            Text(comment, style = MaterialTheme.typography.bodyMedium, textAlign = TextAlign.Center, color = Color.White)
            Spacer(Modifier.height(6.dp))
            Text(
                "平均音准偏差：${averageCents.toInt()} 音分 · 覆盖率：${(coverage * 100).toInt()}%",
                style = MaterialTheme.typography.bodySmall,
                color = Color.White.copy(alpha = 0.65f)
            )
        }
    }
}

private tailrec fun Context.findActivity(): Activity = when (this) {
    is Activity -> this
    is ContextWrapper -> baseContext.findActivity()
    else -> error("未找到 Activity 上下文")
}

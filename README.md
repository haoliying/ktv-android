# 唱享 KTV（Android）

一个基于 Kotlin + Jetpack Compose 的安卓 KTV 应用原型，支持自定义曲库、原唱压制、音量调节、麦克风混音录音、录音保存分享、演唱评分，以及“第一遍生成字幕、后续直接显示”的字幕流程。

## 下载

- GitHub 仓库：<https://github.com/haoliying/ktv-android>
- Release 页面：<https://github.com/haoliying/ktv-android/releases>
- 最新版 APK（v1.0.10）：<https://github.com/haoliying/ktv-android/releases/download/v1.0.10/ChangXiangKTV-v1.0.10.apk>（文件名：ChangXiangKTV-v1.0.10.apk）

> **v1.0.10 更新说明**：
> - 修复「视频合成失败：... .mkv.tmp: Invalid argument」：临时输出文件名是双扩展名 `.mkv.tmp`，FFmpeg 无法从 `.tmp` 推断容器格式。已显式指定 `-f matroska`。
> - 合成播放文件改用短哈希文件名，避免超长 SAF URI 路径导致的参数解析问题。
> - 已用命令行完整复现并验证修复。

> **v1.0.9 更新说明**：
> - 修复「视频合成失败：you are trying to apply an input option to an output file」：`-max_muxing_queue_size` 属于**输出选项**却被放在第一个 `-i` 之前，被 FFmpeg 当成输入选项应用到源视频导致解析失败。已移到输出文件之前，并用命令行复现验证修复有效。
> - 合成失败仍会退回原始视频，保证画面不消失。

> **v1.0.8 更新说明**：
> - 修复「视频合成失败、只剩声音没画面」：伴奏合成视频时改用参数数组调用 FFmpeg（路径作为独立参数，避免含空格/特殊字符路径被错误切分），加入 mux 队列扩容与音频固定 44100Hz，提升合成成功率。
> - 合成失败时改为退回播放原始视频（保留画面），不再丢画面只留伴奏。
> - FFmpeg 解码兜底同样改用参数数组，提升 MP2/WMA 等格式兼容性。
>
> **v1.0.7 更新说明**：
> - 修复「有声音但很杂乱、不像原音乐」：根因是伴奏生成时对每块音频各自独立重采样，块边界不连续且逐块丢帧，叠加后产生周期性杂音与节奏错乱。本版去掉逐块重采样，直接采用解码器实际输出采样率写 WAV。
> - 修复变调/变速：WAV 头改用解码器实际输出采样率（此前用 extractor 压缩流声明值，HE-AAC 等会翻倍导致音高错误）。
> - 中置抵消改为温和保真策略：默认压制从 100% 降到 60%，保留鼓/贝斯等中置乐器；去掉过激的响度放大，避免削波失真。
> - 伴奏缓存加入算法版本，强制旧缓存失效重建。
>
> **v1.0.6 更新说明**：
> - 修复「有画面但完全没声音」：v1.0.5 改用独立音轨输出伴奏，在部分真机被音频焦点/厂商策略压制导致无声。本版改为用 FFmpeg 把压制后伴奏合成回原视频，回到单播放器输出，声音与画面同时保证。
> - 音量调节继续实时生效，直接作用于播放器；录音时由混音通道耳返，避免双重伴奏。
> - 字幕降级：设备无语音识别服务时，自动尝试媒体内嵌字幕轨；仍无则明确引导「导入字幕文件」，并在界面说明本机限制。
>
> **v1.0.5 更新说明**：
> - 修复调节“原唱压制/音量”时音乐从头开始、并偶发报错：滑块改为松手才提交，重建伴奏后原地续播而非 seek 到 0。
> - 修复点击“开始录音”崩溃退出：改用 AudioTrack.Builder 构造、混音线程异常兜底、评分音高缓冲区扩容。
> - 恢复 MKV/MP4 视频画面：播放器播放原始媒体显示画面，伴奏改由独立音频通道输出，视频与人声压制可同时生效。
> - 字幕增强：内嵌字幕支持 MKV 常见的 ASS/SSA 格式与 tx3g，导入字幕新增 GBK 编码兼容（中文字幕不再乱码/失败）。
>
> **v1.0.4 更新说明**：
> - 修复 MP2（`audio/mpeg-L2`）等格式伴奏生成失败、只能退回原声的问题。新增 FFmpeg 解码兜底：当设备 MediaCodec 不支持该音轨时，自动改用 FFmpeg 解码再做人声抵消，兼容 MP2/WMA/部分 FLAC 等更多格式。
>
> **v1.0.3 更新说明**：
> - 字幕生成不再因“系统无语音识别服务”卡住——新增**导入字幕文件**按钮，可直接加载 LRC/SRT/VTT；部分设备无系统语音识别服务时请用此方式。
> - 录音更顺畅：麦克风权限会主动请求并在授权后自动继续；原唱音高分析改为后台执行，不再阻塞录音启动。
> - 评分完成后弹出**保存 / 丢弃**确认：保存则留存录音文件并可分享，丢弃则不保留。
> - 调节项实时生效：音量立即作用于播放器与混音；压制强度调整后立即重建伴奏（并增强了中置抵消与响度补偿）。
>
> **v1.0.2 更新说明**：音乐列表现在直接显示文件名（含扩展名），点击任意歌曲可弹出详情，查看文件的完整存储位置、来源曲库、文件类型与 URI；同时支持按文件名/路径搜索。
>
> **v1.0.1 修复说明**：修复了伴奏播放错乱、按钮点击崩溃（OOM）和字幕无法生成三个问题。伴奏改为流式生成并统一为 44.1kHz 立体声，播放/混音/评分共用同一时钟；原唱/麦克风音量可在演唱中实时调节；字幕优先读取媒体内嵌字幕轨，语音识别改为连续自动重启。请卸载旧版后安装新版。

## 技术栈

- Kotlin 1.9.24
- Jetpack Compose + Material 3
- AndroidX Media3 / ExoPlayer
- Room 持久化
- DataStore 保存音量等设置
- MediaCodec / MediaExtractor 解码 + FFmpeg 兜底（兼容 MP2/WMA 等）
- AudioRecord / AudioTrack 实时采集与混音
- Android SpeechRecognizer 生成时间戳字幕

## 工程结构

```text
KtvStudio/
├── app/src/main/java/com/singlab/ktv/
│   ├── audio/          # 解码、人声压制、混音、音高检测、评分
│   ├── data/           # Room 实体、DAO、Repository、MediaStore/SAF 扫描
│   ├── lyric/          # LRC 解析、语音识别字幕生成
│   ├── ui/             # Compose 页面与主题
│   ├── util/           # 权限、分享
│   ├── viewmodel/      # 状态与业务编排
│   ├── MainActivity.kt
│   └── KtvApplication.kt
└── app/src/main/res/   # Manifest 资源、FileProvider 配置、主题
```

## 功能对应

| 需求 | 实现位置 | 说明 |
| --- | --- | --- |
| 自定义曲库关联系统文件夹 | `data/MediaScanner.kt`、`SongRepository.kt` | 通过 SAF 的 `OpenDocumentTree` 授权并持久化读取权限，递归扫描音频/视频；同时扫描 MediaStore |
| 音频/视频带声音时压制原唱 | `audio/VocalProcessor.kt`、`KaraokeAudioEngine.kt` | 立体声做中置声道抵消；单声道只能整体降音量。伴奏缓存到 `filesDir/backings` |
| 调节原唱声音大小 | `ui/SingerScreen.kt`、`SettingsRepository.kt` | 原唱/伴奏音量滑块实时作用于混音输出 |
| 混音：歌唱者声音 + 曲目 | `audio/AudioMixer.kt` | 麦克风与伴奏按帧混合，写入扬声器并同时保存 WAV |
| 录音保存与分享 | `SongRepository.kt`、`util/ShareUtil.kt` | 保存到应用外部私有目录 `Recordings`，通过 FileProvider 调起系统分享 |
| 歌唱水平评分 | `audio/PitchDetector.kt`、`ScoreEngine.kt` | 从原唱中置成分提取参考音高曲线，与麦克风音高曲线按时间对齐比较，给出分数、音准偏差、覆盖率 |
| 无字幕媒体第一遍生成字幕 | `lyric/LyricGenerator.kt` | 使用系统 SpeechRecognizer 识别人声，按最终回调时间生成 LRC 时间戳 |
| 下次直接显示字幕 | `data/SongRepository.kt`、`MainViewModel.kt` | 字幕写入 Room，再次打开歌曲自动加载并按播放进度高亮 |

## 构建运行

1. 安装 Android Studio Koala 或更新版本，并安装 Android SDK 35。
2. 用 Android Studio 打开 `KtvStudio` 目录。
3. 如未自动生成 `local.properties`，在其中配置：

   ```properties
   sdk.dir=/你的/Android/Sdk路径
   ```

4. 同步 Gradle 后运行到真机或模拟器。
5. 首次进入会申请存储/媒体和麦克风权限。
6. 点击“添加系统文件夹”选择歌曲目录，或点击“扫描媒体库”。

也可以使用命令行：

```bash
./gradlew assembleDebug
```

## 使用流程

1. 在曲库页选择歌曲，应用会自动生成伴奏并开始播放。
2. 调整“原唱压制 / 原唱伴奏音量 / 麦克风音量”。
3. 点击“开始录音”，演唱完成后点击“停止评分”。
4. 查看得分、音准偏差和覆盖率，点击“分享录音”发送 WAV。
5. 若歌曲没有字幕，点击“第一遍生成字幕”，保持环境安静并尽量不要跟唱；识别结束后保存 LRC，下次打开自动显示。

## 已知边界

- **原唱压制不是 AI 音源分离**：中置抵消对“人声居中、伴奏立体声”的歌曲效果较好，对单声道、人声不居中或鼓/贝斯也居中的素材会削弱部分伴奏。
- **字幕依赖系统语音识别**：需要设备有可用识别服务，部分场景需要网络。生成的时间戳来自识别回调时刻，属于近似时间戳，不是强制对齐的逐字歌词。
- **评分是音高曲线评分**：当前实现主要评价音准和覆盖率，不包含气息、颤音、咬字、节奏量化等更完整维度。
- **视频同步**：视频轨道由 ExoPlayer 播放，伴奏由 AudioTrack 播放，两者同时从 0 开始；长时间播放可能存在轻微时钟漂移。
- **压制强度变化**：不同压制强度会生成新的缓存伴奏文件，首次进入会重新解码。

## 可扩展方向

- 接入 ONNX Runtime / Whisper 实现离线字幕和更准确时间戳。
- 接入 Demucs / Spleeter 移动端推理实现真正的音源分离。
- 用 MIDI 或人工校对歌词做逐音评分与节奏评分。
- 增加混响、回声、均衡器、升降调等 DSP 效果。
- 将录音编码为 M4A/MP3，减小体积并提升分享兼容性。

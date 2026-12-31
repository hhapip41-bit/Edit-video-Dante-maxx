package com.example.ui.screens

import android.content.Intent
import android.media.MediaPlayer
import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.VolumeOff
import androidx.compose.material.icons.automirrored.rounded.VolumeUp
import androidx.compose.material.icons.rounded.CheckCircle
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Download
import androidx.compose.material.icons.rounded.Fullscreen
import androidx.compose.material.icons.rounded.Lightbulb
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.Replay
import androidx.compose.material.icons.rounded.Share
import androidx.compose.material.icons.rounded.VideoLibrary
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableLongStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.runtime.withFrameMillis
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.drawscope.drawIntoCanvas
import androidx.compose.ui.graphics.nativeCanvas
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import com.example.data.model.TemplateMusicStyle
import com.example.data.model.TemplateSfxKind
import com.example.domain.TutorialChapter
import com.example.domain.TutorialGuideCatalog
import com.example.engine.DanteMotionGraphicsRenderer
import com.example.engine.DanteTemplateAudioEngine
import com.example.engine.DanteTutorialVideoGenerator
import com.example.engine.TutorialExportResult
import com.example.engine.TutorialMediaBank
import com.example.ui.components.DanteBadge
import com.example.ui.theme.DanteBg
import com.example.ui.theme.DanteCyan
import com.example.ui.theme.DanteLine
import com.example.ui.theme.DanteMuted
import com.example.ui.theme.DanteOnCyan
import com.example.ui.theme.DanteSurface
import com.example.ui.theme.DanteSurfaceElevated
import com.example.ui.theme.DanteText
import com.example.ui.theme.DanteWarning
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.Job
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import java.io.File
import java.util.Locale

/**
 * Dedicated separated section inside the Template feature showcasing Dante Cut's official
 * animated 4K Introduction & Complete Usage Guide video, with live 60fps vector motion graphics,
 * synced warm soundtrack, interactive chapters, and real 4K UHD MP4 export to Gallery.
 */
@Composable
internal fun TutorialGuideSection(
    modifier: Modifier = Modifier,
) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val totalMs = TutorialGuideCatalog.totalDurationMs

    var isPlaying by remember { mutableStateOf(true) }
    var soundEnabled by remember { mutableStateOf(true) }
    var playbackMs by remember { mutableLongStateOf(0L) }
    var fullscreenOpen by remember { mutableStateOf(false) }

    var musicFile by remember { mutableStateOf<File?>(null) }
    var chimeFile by remember { mutableStateOf<File?>(null) }
    var mediaBank by remember { mutableStateOf<TutorialMediaBank?>(null) }
    var musicPlayer by remember { mutableStateOf<MediaPlayer?>(null) }
    var chimePlayer by remember { mutableStateOf<MediaPlayer?>(null) }

    var exportJob by remember { mutableStateOf<Job?>(null) }
    var isExporting by remember { mutableStateOf(false) }
    var exportProgress by remember { mutableFloatStateOf(0f) }
    var exportStatus by remember { mutableStateOf("") }
    var exportError by remember { mutableStateOf<String?>(null) }
    var exportResult by remember { mutableStateOf<TutorialExportResult?>(null) }

    val (activeChapter, _) = remember(playbackMs) { TutorialGuideCatalog.chapterAt(playbackMs) }
    var lastChapterIdx by remember { mutableStateOf(0) }

    // Load photorealistic studio photography bank + warm ambient soundtrack on IO thread
    LaunchedEffect(Unit) {
        val dir = File(context.cacheDir, "tutorial_audio").apply { mkdirs() }
        withContext(Dispatchers.IO) {
            mediaBank = TutorialMediaBank.load(context, maxSidePx = 1280)
            val mf = File(dir, "guide_bgm_v1.wav")
            if (!mf.exists() || mf.length() < 2048L) {
                runCatching {
                    DanteTemplateAudioEngine.renderMusicTrackWav(
                        style = TemplateMusicStyle.CINEMATIC_AMBIENT,
                        durationUs = totalMs * 1000L,
                        bpm = 88,
                        outputFile = mf,
                    )
                }
            }
            if (mf.exists() && mf.length() >= 2048L) musicFile = mf

            val cf = File(dir, "guide_chime_v1.wav")
            if (!cf.exists() || cf.length() < 512L) {
                runCatching { DanteTemplateAudioEngine.renderSfxWav(TemplateSfxKind.CHIME, cf) }
            }
            if (cf.exists() && cf.length() >= 512L) chimeFile = cf
        }
    }

    // 60fps smooth animation clock for real moving motion graphics
    LaunchedEffect(isPlaying, totalMs) {
        if (!isPlaying) return@LaunchedEffect
        var lastFrameMs = withFrameMillis { it }
        while (isPlaying) {
            val nowMs = withFrameMillis { it }
            val delta = (nowMs - lastFrameMs).coerceIn(0L, 120L)
            lastFrameMs = nowMs
            val next = playbackMs + delta
            if (next >= totalMs) {
                playbackMs = 0L
                runCatching { musicPlayer?.seekTo(0) }
            } else {
                playbackMs = next
            }
        }
    }

    // Trigger soft chime on chapter change
    LaunchedEffect(activeChapter.index, soundEnabled) {
        if (activeChapter.index != lastChapterIdx) {
            lastChapterIdx = activeChapter.index
            val cf = chimeFile
            if (soundEnabled && isPlaying && cf != null && cf.exists()) {
                runCatching {
                    chimePlayer?.release()
                    chimePlayer = MediaPlayer().apply {
                        setDataSource(cf.absolutePath)
                        setVolume(0.45f, 0.45f)
                        setOnCompletionListener { mp -> runCatching { mp.release() } }
                        prepare()
                        start()
                    }
                }
            }
        }
    }

    // Manage synced background music player
    LaunchedEffect(musicFile, isPlaying, soundEnabled) {
        val mf = musicFile ?: return@LaunchedEffect
        if (musicPlayer == null) {
            runCatching {
                val mp = MediaPlayer().apply {
                    setDataSource(mf.absolutePath)
                    isLooping = true
                    setVolume(0.55f, 0.55f)
                    prepare()
                    seekTo(playbackMs.toInt().coerceIn(0, duration.coerceAtLeast(1)))
                }
                musicPlayer = mp
            }
        }
        val mp = musicPlayer ?: return@LaunchedEffect
        runCatching {
            val v = if (soundEnabled) 0.55f else 0f
            mp.setVolume(v, v)
            if (isPlaying && soundEnabled) {
                if (!mp.isPlaying) mp.start()
            } else {
                if (mp.isPlaying) mp.pause()
            }
        }
    }

    DisposableEffect(Unit) {
        onDispose {
            exportJob?.cancel()
            mediaBank?.release()
            mediaBank = null
            runCatching {
                musicPlayer?.stop()
                musicPlayer?.release()
            }
            musicPlayer = null
            runCatching {
                chimePlayer?.stop()
                chimePlayer?.release()
            }
            chimePlayer = null
        }
    }

    fun jumpToChapter(idx: Int) {
        val targetMs = TutorialGuideCatalog.startMsOf(idx)
        playbackMs = targetMs
        runCatching {
            musicPlayer?.let { mp ->
                mp.seekTo(targetMs.toInt().coerceIn(0, mp.duration.coerceAtLeast(1)))
            }
        }
        isPlaying = true
    }

    fun startRender4k() {
        if (isExporting) return
        exportError = null
        exportResult = null
        isExporting = true
        exportProgress = 0.02f
        exportStatus = "Memulai render 4K UHD…"
        exportJob = scope.launch {
            val res = DanteTutorialVideoGenerator.generateAndSave(
                context = context,
                prefer4k = true,
                onProgress = { p, msg ->
                    exportProgress = p
                    exportStatus = msg
                },
            )
            isExporting = false
            res.onSuccess { exportResult = it }
                .onFailure { exportError = it.message ?: "Gagal merender video panduan." }
        }
    }

    fun openVideo(result: TutorialExportResult) {
        val uri = result.galleryUri ?: run {
            exportError = "File tersimpan di folder internal aplikasi."
            return
        }
        runCatching {
            val intent = Intent(Intent.ACTION_VIEW).apply {
                setDataAndType(uri, "video/mp4")
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            context.startActivity(Intent.createChooser(intent, "Putar Video Panduan 4K"))
        }
    }

    fun shareVideo(result: TutorialExportResult) {
        val uri = result.galleryUri ?: run {
            exportError = "Tidak dapat membagikan file internal tanpa URI galeri."
            return
        }
        runCatching {
            val intent = Intent(Intent.ACTION_SEND).apply {
                type = "video/mp4"
                putExtra(Intent.EXTRA_STREAM, uri)
                addFlags(Intent.FLAG_GRANT_READ_URI_PERMISSION)
            }
            context.startActivity(Intent.createChooser(intent, "Bagikan Video Panduan"))
        }
    }

    LazyColumn(
        modifier = modifier.fillMaxSize().background(DanteBg),
        contentPadding = PaddingValues(16.dp),
        verticalArrangement = Arrangement.spacedBy(14.dp),
    ) {
        // Header strip
        item {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                    Text(
                        text = "Video Pengenalan & Panduan",
                        style = MaterialTheme.typography.titleLarge,
                        color = DanteText,
                        fontWeight = FontWeight.Bold,
                    )
                    Text(
                        text = "Animasi gerak 4K UHD lengkap dari dasar hingga ekspor",
                        style = MaterialTheme.typography.bodySmall,
                        color = DanteMuted,
                    )
                }
                DanteBadge("4K UHD")
            }
        }

        // Live 60fps Motion-Graphics Cinema Player
        item {
            Surface(
                color = DanteSurface,
                shape = RoundedCornerShape(12.dp),
                modifier = Modifier
                    .fillMaxWidth()
                    .border(1.dp, Color(activeChapter.accentHex).copy(alpha = 0.45f), RoundedCornerShape(12.dp)),
            ) {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .aspectRatio(16f / 9f)
                            .clip(RoundedCornerShape(topStart = 12.dp, topEnd = 12.dp))
                            .background(Color(0xFF0A0B0F))
                            .clickable { isPlaying = !isPlaying }
                            .testTag("tutorial_video_canvas"),
                    ) {
                        MotionGraphicsCanvas(
                            playbackMs = playbackMs,
                            mediaBank = mediaBank,
                            modifier = Modifier.fillMaxSize(),
                        )
                    }

                    // Interactive transport controls (48dp touch targets)
                    Row(
                        modifier = Modifier
                            .fillMaxWidth()
                            .padding(horizontal = 10.dp, vertical = 4.dp),
                        verticalAlignment = Alignment.CenterVertically,
                        horizontalArrangement = Arrangement.spacedBy(4.dp),
                    ) {
                        IconButton(
                            onClick = { isPlaying = !isPlaying },
                            modifier = Modifier
                                .background(DanteSurfaceElevated, CircleShape)
                                .testTag("tutorial_play_toggle"),
                        ) {
                            Icon(
                                imageVector = if (isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                                contentDescription = if (isPlaying) "Jeda video panduan" else "Putar video panduan",
                                tint = DanteCyan,
                            )
                        }
                        IconButton(
                            onClick = { jumpToChapter(0) },
                            modifier = Modifier.testTag("tutorial_replay_button"),
                        ) {
                            Icon(Icons.Rounded.Replay, contentDescription = "Putar ulang dari awal", tint = DanteText)
                        }
                        Column(
                            modifier = Modifier.weight(1f).padding(horizontal = 4.dp),
                            verticalArrangement = Arrangement.spacedBy(2.dp),
                        ) {
                            Text(
                                text = "Bab ${activeChapter.index + 1}: ${activeChapter.shortTitle}",
                                style = MaterialTheme.typography.labelMedium,
                                color = DanteText,
                                fontWeight = FontWeight.Bold,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                            )
                            Text(
                                text = "${formatGuideTime(playbackMs)} / ${formatGuideTime(totalMs)}",
                                style = MaterialTheme.typography.labelSmall,
                                color = DanteMuted,
                                fontSize = 10.sp,
                            )
                        }
                        IconButton(
                            onClick = { soundEnabled = !soundEnabled },
                            modifier = Modifier.testTag("tutorial_mute_toggle"),
                        ) {
                            Icon(
                                imageVector = if (soundEnabled) Icons.AutoMirrored.Rounded.VolumeUp else Icons.AutoMirrored.Rounded.VolumeOff,
                                contentDescription = if (soundEnabled) "Bisukan musik" else "Nyalakan musik",
                                tint = if (soundEnabled) DanteCyan else DanteMuted,
                            )
                        }
                        IconButton(
                            onClick = { fullscreenOpen = true },
                            modifier = Modifier.testTag("tutorial_fullscreen_button"),
                        ) {
                            Icon(Icons.Rounded.Fullscreen, contentDescription = "Tonton layar penuh", tint = DanteText)
                        }
                    }

                    // Clickable chapter jump strip
                    LazyRow(
                        contentPadding = PaddingValues(start = 12.dp, end = 12.dp, bottom = 12.dp),
                        horizontalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        items(TutorialGuideCatalog.chapters, key = { it.id }) { ch ->
                            val selected = ch.index == activeChapter.index
                            val c = Color(ch.accentHex)
                            Surface(
                                color = if (selected) c.copy(alpha = 0.22f) else DanteBg,
                                shape = RoundedCornerShape(6.dp),
                                border = BorderStroke(1.dp, if (selected) c else DanteLine),
                                modifier = Modifier
                                    .clip(RoundedCornerShape(6.dp))
                                    .clickable { jumpToChapter(ch.index) }
                                    .padding(0.dp),
                            ) {
                                Text(
                                    text = "${ch.index + 1}. ${ch.shortTitle}",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = if (selected) c else DanteMuted,
                                    fontWeight = if (selected) FontWeight.Bold else FontWeight.Medium,
                                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 10.dp),
                                )
                            }
                        }
                    }
                }
            }
        }

        // Export Real 4K UHD MP4 Video Card
        item {
            Surface(
                color = DanteSurface,
                shape = RoundedCornerShape(10.dp),
                border = BorderStroke(1.dp, DanteLine),
                modifier = Modifier.fillMaxWidth(),
            ) {
                Column(
                    modifier = Modifier.padding(14.dp),
                    verticalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.SpaceBetween,
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        Column(modifier = Modifier.weight(1f), verticalArrangement = Arrangement.spacedBy(2.dp)) {
                            Text(
                                text = "Simpan Video Panduan 4K (.MP4)",
                                style = MaterialTheme.typography.titleSmall,
                                color = DanteText,
                                fontWeight = FontWeight.Bold,
                            )
                            Text(
                                text = "3840×2160 • 30 FPS • Animasi gerak vektor + musik AAC",
                                style = MaterialTheme.typography.bodySmall,
                                color = DanteMuted,
                            )
                        }
                    }

                    if (isExporting) {
                        Column(verticalArrangement = Arrangement.spacedBy(6.dp)) {
                            LinearProgressIndicator(
                                progress = { exportProgress.coerceIn(0f, 1f) },
                                color = DanteCyan,
                                trackColor = DanteLine,
                                modifier = Modifier.fillMaxWidth().height(6.dp).clip(RoundedCornerShape(3.dp)),
                            )
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.SpaceBetween,
                                verticalAlignment = Alignment.CenterVertically,
                            ) {
                                Text(exportStatus, style = MaterialTheme.typography.labelSmall, color = DanteCyan)
                                Text(
                                    text = "${(exportProgress * 100).toInt()}%",
                                    style = MaterialTheme.typography.labelSmall,
                                    color = DanteText,
                                    fontWeight = FontWeight.Bold,
                                )
                            }
                            OutlinedButton(
                                onClick = {
                                    exportJob?.cancel()
                                    isExporting = false
                                    exportStatus = "Render dibatalkan."
                                },
                                modifier = Modifier.fillMaxWidth().height(48.dp),
                            ) {
                                Text("Batalkan Render", color = DanteMuted)
                            }
                        }
                    } else {
                        Button(
                            onClick = { startRender4k() },
                            colors = ButtonDefaults.buttonColors(containerColor = DanteCyan, contentColor = DanteOnCyan),
                            shape = RoundedCornerShape(8.dp),
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(48.dp)
                                .testTag("export_tutorial_4k_button"),
                        ) {
                            Icon(Icons.Rounded.Download, contentDescription = null, modifier = Modifier.size(18.dp))
                            Spacer(Modifier.width(8.dp))
                            Text("Render & Simpan Video 4K ke Galeri", fontWeight = FontWeight.Bold)
                        }
                    }

                    exportError?.let { err ->
                        Text(err, style = MaterialTheme.typography.labelSmall, color = DanteWarning)
                    }

                    exportResult?.let { res ->
                        Surface(
                            color = Color(0x1F34D399),
                            shape = RoundedCornerShape(8.dp),
                            border = BorderStroke(1.dp, Color(0x6634D399)),
                            modifier = Modifier.fillMaxWidth(),
                        ) {
                            Column(
                                modifier = Modifier.padding(10.dp),
                                verticalArrangement = Arrangement.spacedBy(8.dp),
                            ) {
                                Row(
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                                ) {
                                    Icon(Icons.Rounded.CheckCircle, contentDescription = null, tint = Color(0xFF34D399), modifier = Modifier.size(18.dp))
                                    val sizeMb = String.format(Locale.US, "%.1f MB", res.fileSizeBytes / (1024f * 1024f))
                                    Text(
                                        text = "Tersimpan ${res.width}×${res.height} ($sizeMb) di Movies/DanteCut",
                                        style = MaterialTheme.typography.labelMedium,
                                        color = DanteText,
                                        fontWeight = FontWeight.SemiBold,
                                    )
                                }
                                Row(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                                    Button(
                                        onClick = { openVideo(res) },
                                        colors = ButtonDefaults.buttonColors(containerColor = Color(0xFF34D399), contentColor = Color(0xFF0A0B0F)),
                                        modifier = Modifier.weight(1f).height(48.dp),
                                    ) {
                                        Icon(Icons.Rounded.VideoLibrary, contentDescription = null, modifier = Modifier.size(16.dp))
                                        Spacer(Modifier.width(6.dp))
                                        Text("Putar Video", fontWeight = FontWeight.Bold)
                                    }
                                    OutlinedButton(
                                        onClick = { shareVideo(res) },
                                        border = BorderStroke(1.dp, Color(0x8834D399)),
                                        modifier = Modifier.weight(1f).height(48.dp),
                                    ) {
                                        Icon(Icons.Rounded.Share, contentDescription = null, tint = Color(0xFF34D399), modifier = Modifier.size(16.dp))
                                        Spacer(Modifier.width(6.dp))
                                        Text("Bagikan", color = DanteText)
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }

        // Complete step-by-step usage guide chapters
        item {
            HorizontalDivider(color = DanteLine)
            Spacer(Modifier.height(6.dp))
            Text(
                text = "PANDUAN LENGKAP PER BAB (${TutorialGuideCatalog.chapters.size} MATERI)",
                style = MaterialTheme.typography.labelSmall,
                color = DanteMuted,
                fontWeight = FontWeight.Bold,
                letterSpacing = 0.9.sp,
            )
        }

        items(TutorialGuideCatalog.chapters, key = { "card_${it.id}" }) { chapter ->
            TutorialChapterCard(
                chapter = chapter,
                isActive = chapter.index == activeChapter.index,
                onClick = { jumpToChapter(chapter.index) },
            )
        }

        item { Spacer(Modifier.height(14.dp)) }
    }

    if (fullscreenOpen) {
        Dialog(
            onDismissRequest = { fullscreenOpen = false },
            properties = DialogProperties(usePlatformDefaultWidth = false),
        ) {
            Surface(
                color = Color(0xFF07080B),
                modifier = Modifier.fillMaxSize(),
            ) {
                Box(modifier = Modifier.fillMaxSize().padding(16.dp)) {
                    Box(
                        modifier = Modifier
                            .align(Alignment.Center)
                            .fillMaxWidth()
                            .widthIn(max = 960.dp)
                            .aspectRatio(16f / 9f)
                            .clip(RoundedCornerShape(10.dp))
                            .border(1.dp, Color(activeChapter.accentHex).copy(alpha = 0.55f), RoundedCornerShape(10.dp))
                            .clickable { isPlaying = !isPlaying },
                    ) {
                        MotionGraphicsCanvas(playbackMs = playbackMs, mediaBank = mediaBank, modifier = Modifier.fillMaxSize())
                    }
                    Row(
                        modifier = Modifier.align(Alignment.TopEnd),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        IconButton(
                            onClick = { soundEnabled = !soundEnabled },
                            modifier = Modifier.background(DanteSurfaceElevated, CircleShape),
                        ) {
                            Icon(
                                imageVector = if (soundEnabled) Icons.AutoMirrored.Rounded.VolumeUp else Icons.AutoMirrored.Rounded.VolumeOff,
                                contentDescription = "Suara",
                                tint = if (soundEnabled) DanteCyan else DanteMuted,
                            )
                        }
                        IconButton(
                            onClick = { fullscreenOpen = false },
                            modifier = Modifier.background(DanteSurfaceElevated, CircleShape),
                        ) {
                            Icon(Icons.Rounded.Close, contentDescription = "Tutup layar penuh", tint = DanteText)
                        }
                    }
                    Row(
                        modifier = Modifier.align(Alignment.BottomCenter).padding(bottom = 12.dp),
                        horizontalArrangement = Arrangement.spacedBy(10.dp),
                        verticalAlignment = Alignment.CenterVertically,
                    ) {
                        IconButton(
                            onClick = { isPlaying = !isPlaying },
                            modifier = Modifier.background(DanteSurfaceElevated, CircleShape),
                        ) {
                            Icon(
                                imageVector = if (isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                                contentDescription = if (isPlaying) "Jeda" else "Putar",
                                tint = DanteCyan,
                            )
                        }
                        IconButton(
                            onClick = { jumpToChapter(0) },
                            modifier = Modifier.background(DanteSurfaceElevated, CircleShape),
                        ) {
                            Icon(Icons.Rounded.Replay, contentDescription = "Ulangi", tint = DanteText)
                        }
                    }
                }
            }
        }
    }
}

@Composable
private fun MotionGraphicsCanvas(
    playbackMs: Long,
    mediaBank: TutorialMediaBank?,
    modifier: Modifier = Modifier,
) {
    Canvas(modifier = modifier) {
        drawIntoCanvas { canvas ->
            DanteMotionGraphicsRenderer.drawFrame(
                canvas = canvas.nativeCanvas,
                width = size.width,
                height = size.height,
                globalTimeMs = playbackMs,
                mediaBank = mediaBank,
            )
        }
    }
}

@Composable
private fun TutorialChapterCard(
    chapter: TutorialChapter,
    isActive: Boolean,
    onClick: () -> Unit,
) {
    val accent = Color(chapter.accentHex)
    val startSec = TutorialGuideCatalog.startMsOf(chapter.index) / 1000L
    Surface(
        color = if (isActive) accent.copy(alpha = 0.09f) else DanteSurface,
        shape = RoundedCornerShape(10.dp),
        border = BorderStroke(1.dp, if (isActive) accent.copy(alpha = 0.7f) else DanteLine),
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(10.dp))
            .clickable(onClick = onClick)
            .testTag("tutorial_chapter_${chapter.id}"),
    ) {
        Column(
            modifier = Modifier.padding(14.dp),
            verticalArrangement = Arrangement.spacedBy(8.dp),
        ) {
            Row(
                modifier = Modifier.fillMaxWidth(),
                horizontalArrangement = Arrangement.SpaceBetween,
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Row(
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier.weight(1f),
                ) {
                    Box(
                        modifier = Modifier
                            .size(30.dp)
                            .clip(CircleShape)
                            .background(accent.copy(alpha = 0.22f))
                            .border(1.dp, accent, CircleShape),
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            text = "${chapter.index + 1}",
                            style = MaterialTheme.typography.labelMedium,
                            color = accent,
                            fontWeight = FontWeight.Bold,
                        )
                    }
                    Column(verticalArrangement = Arrangement.spacedBy(1.dp)) {
                        Text(
                            text = chapter.title,
                            style = MaterialTheme.typography.titleSmall,
                            color = DanteText,
                            fontWeight = FontWeight.Bold,
                        )
                        Text(
                            text = chapter.subtitle,
                            style = MaterialTheme.typography.labelSmall,
                            color = accent,
                            maxLines = 1,
                            overflow = TextOverflow.Ellipsis,
                        )
                    }
                }
                Text(
                    text = String.format(Locale.US, "00:%02d", startSec),
                    style = MaterialTheme.typography.labelSmall,
                    color = DanteMuted,
                    fontWeight = FontWeight.Bold,
                )
            }

            Column(verticalArrangement = Arrangement.spacedBy(5.dp)) {
                chapter.steps.forEachIndexed { idx, step ->
                    Row(
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                        verticalAlignment = Alignment.Top,
                    ) {
                        Text(
                            text = "•",
                            color = accent,
                            fontWeight = FontWeight.Bold,
                        )
                        Text(
                            text = step,
                            style = MaterialTheme.typography.bodySmall,
                            color = DanteText.copy(alpha = 0.90f),
                            lineHeight = 18.sp,
                        )
                    }
                }
            }

            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(6.dp))
                    .background(DanteBg)
                    .padding(horizontal = 10.dp, vertical = 8.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                Icon(Icons.Rounded.Lightbulb, contentDescription = null, tint = DanteWarning, modifier = Modifier.size(16.dp))
                Text(
                    text = chapter.tip,
                    style = MaterialTheme.typography.labelSmall,
                    color = DanteMuted,
                )
            }
        }
    }
}

private fun formatGuideTime(ms: Long): String {
    val totalSec = (ms / 1000L).coerceAtLeast(0L)
    val m = totalSec / 60L
    val s = totalSec % 60L
    return String.format(Locale.US, "%02d:%02d", m, s)
}

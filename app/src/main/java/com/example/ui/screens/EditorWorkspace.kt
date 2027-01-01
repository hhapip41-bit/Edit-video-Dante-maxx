package com.example.ui.screens

import android.graphics.Bitmap
import android.graphics.BitmapFactory
import android.net.Uri
import android.os.Build
import android.os.SystemClock
import android.view.TextureView
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.PickVisualMediaRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxWithConstraints
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.aspectRatio
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.navigationBars
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.statusBars
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.layout.windowInsetsPadding
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.rounded.Redo
import androidx.compose.material.icons.automirrored.rounded.Undo
import androidx.compose.material.icons.rounded.AspectRatio
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.ClosedCaption
import androidx.compose.material.icons.rounded.ContentCut
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Diamond
import androidx.compose.material.icons.rounded.EmojiEmotions
import androidx.compose.material.icons.rounded.FileCopy
import androidx.compose.material.icons.rounded.FilterVintage
import androidx.compose.material.icons.rounded.Fullscreen
import androidx.compose.material.icons.rounded.FullscreenExit
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.Layers
import androidx.compose.material.icons.rounded.Mic
import androidx.compose.material.icons.rounded.AutoFixHigh
import androidx.compose.material.icons.rounded.Opacity
import androidx.compose.material.icons.rounded.Pause
import androidx.compose.material.icons.rounded.PlayArrow
import androidx.compose.material.icons.rounded.RecordVoiceOver
import androidx.compose.material.icons.rounded.Speed
import androidx.compose.material.icons.rounded.SwapHoriz
import androidx.compose.material.icons.rounded.TextFields
import androidx.compose.material.icons.rounded.Tune
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.SnackbarHost
import androidx.compose.material3.SnackbarHostState
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.VerticalDivider
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.key
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.ColorMatrix
import androidx.compose.ui.graphics.RenderEffect
import androidx.compose.ui.graphics.StrokeJoin
import androidx.compose.ui.graphics.asComposeRenderEffect
import androidx.compose.ui.graphics.asImageBitmap
import androidx.compose.ui.graphics.drawscope.Stroke
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.platform.LocalLifecycleOwner
import androidx.compose.ui.platform.testTag
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import androidx.compose.ui.viewinterop.AndroidView
import androidx.lifecycle.Lifecycle
import androidx.lifecycle.LifecycleEventObserver
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.media3.common.util.UnstableApi
import coil.compose.AsyncImage
import com.example.data.model.AspectPreset
import com.example.data.model.MediaKind
import com.example.data.model.StickerItem
import com.example.data.model.StudioParams
import com.example.data.model.TextAnimationKind
import com.example.data.model.TrackKind
import com.example.data.model.TransitionKind
import com.example.data.model.evaluateTextAnimation
import com.example.data.model.safeParseColorInt
import com.example.domain.TimelineEngine
import com.example.engine.AudioPreviewSpec
import com.example.engine.DanteChromaKeyEffect
import com.example.engine.DantePreviewEngine
import com.example.engine.OverlayVideoPreviewSpec
import com.example.ui.DanteViewModel
import com.example.ui.EditorTool
import com.example.ui.theme.DanteBg
import com.example.ui.theme.DanteCyan
import com.example.ui.theme.DanteLine
import com.example.ui.theme.DanteMuted
import com.example.ui.theme.DanteOnCyan
import com.example.ui.theme.DanteSurface
import com.example.ui.theme.DanteSurfaceAlt
import com.example.ui.theme.DanteText
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.withContext
import kotlin.math.PI
import kotlin.math.roundToInt
import kotlin.math.sin

@UnstableApi
@Composable
fun EditorWorkspace(viewModel: DanteViewModel) {
    val state by viewModel.editor.collectAsStateWithLifecycle()
    val exportState by viewModel.exportState.collectAsStateWithLifecycle()
    val isBusy by viewModel.isBusy.collectAsStateWithLifecycle()
    val context = LocalContext.current
    val lifecycleOwner = LocalLifecycleOwner.current
    val snackbarHostState = remember { SnackbarHostState() }

    // Single persistent Media3 ExoPlayer instance (no destroy/recreate black flashes!)
    val previewEngine = remember { DantePreviewEngine(context) }

    LaunchedEffect(previewEngine) {
        previewEngine.setOnClipEnded {
            viewModel.onActiveClipPlaybackEnded()
        }
    }

    // Lifecycle-aware pause & full release (fixes background audio leak!)
    DisposableEffect(lifecycleOwner, previewEngine) {
        val observer = LifecycleEventObserver { _, event ->
            if (event == Lifecycle.Event.ON_PAUSE || event == Lifecycle.Event.ON_STOP) {
                viewModel.pausePlayback()
                previewEngine.pause()
            }
        }
        lifecycleOwner.lifecycle.addObserver(observer)
        onDispose {
            lifecycleOwner.lifecycle.removeObserver(observer)
            previewEngine.release()
        }
    }

    // Toast feedback via Snackbar
    LaunchedEffect(state.toastMessage) {
        val msg = state.toastMessage ?: return@LaunchedEffect
        snackbarHostState.showSnackbar(msg)
        viewModel.clearToast()
    }

    // Safe BackHandler hierarchy: Fullscreen -> Tool Sheet -> Home
    BackHandler {
        when {
            state.fullscreenPreview -> viewModel.setFullscreen(false)
            state.activeTool != null -> viewModel.setActiveTool(null)
            else -> viewModel.navigateHome()
        }
    }

    val mediaPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickMultipleVisualMedia(maxItems = 8),
    ) { uris ->
        if (uris.isNotEmpty()) viewModel.addMediaToActiveProject(uris)
    }

    val documentPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenMultipleDocuments(),
    ) { uris ->
        if (uris.isNotEmpty()) viewModel.addMediaToActiveProject(uris)
    }

    val overlayMediaPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.PickMultipleVisualMedia(maxItems = 6),
    ) { uris ->
        if (uris.isNotEmpty()) viewModel.addOverlayMediaToActiveProject(uris)
    }

    val overlayDocPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenMultipleDocuments(),
    ) { uris ->
        if (uris.isNotEmpty()) viewModel.addOverlayMediaToActiveProject(uris)
    }

    val audioNewTrackPicker = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenMultipleDocuments(),
    ) { uris ->
        if (uris.isNotEmpty()) viewModel.addAudioToNewTrack(uris)
    }

    fun launchOverlayPicker() {
        runCatching {
            overlayMediaPicker.launch(PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageAndVideo))
        }.onFailure {
            runCatching {
                overlayDocPicker.launch(arrayOf("video/*", "image/*"))
            }.onFailure {
                viewModel.showToast("Tidak dapat membuka pemilih overlay.")
            }
        }
    }

    val activeVideoClip = remember(state.tracks, state.clips, state.playheadUs) {
        TimelineEngine.activeVideoClip(state.tracks, state.clips, state.playheadUs)
    }
    val activeMedia = activeVideoClip?.mediaAssetId?.let { state.mediaById[it] }
    val activeStudio = remember(activeVideoClip?.studioJson) {
        activeVideoClip?.let { TimelineEngine.parseStudio(it) } ?: StudioParams()
    }
    val activeTrackMuted = activeVideoClip?.let { clip ->
        state.tracks.firstOrNull { it.id == clip.trackId }?.muted ?: false
    } ?: false

    // ALL active audio tracks (multi-track synchronized playback!)
    val activeAudioClips = remember(state.tracks, state.clips, state.playheadUs) {
        TimelineEngine.activeClipsForKind(state.tracks, state.clips, TrackKind.AUDIO, state.playheadUs)
    }
    // ALL active PiP video/photo overlay clips
    val activeOverlayClips = remember(state.tracks, state.clips, state.playheadUs) {
        TimelineEngine.activeClipsForKind(state.tracks, state.clips, TrackKind.OVERLAY, state.playheadUs)
    }

    // Multi-property keyframe interpolation for main video/photo
    val mainLocalUs = activeVideoClip?.let { (state.playheadUs - it.startUs).coerceAtLeast(0L) } ?: 0L
    val keyframeScaleMultiplier = if (activeVideoClip != null) {
        val kfScale = TimelineEngine.evaluateKeyframeProperty(state.keyframes, activeVideoClip.id, "scale", mainLocalUs, activeStudio.scaleX)
        (kfScale / activeStudio.scaleX.coerceAtLeast(0.1f)).coerceIn(0.2f, 4f)
    } else 1f
    val keyframeRotationDelta = if (activeVideoClip != null) {
        TimelineEngine.evaluateKeyframeProperty(state.keyframes, activeVideoClip.id, "rotation", mainLocalUs, activeStudio.rotation) - activeStudio.rotation
    } else 0f
    val keyframeOpacity = if (activeVideoClip != null) {
        TimelineEngine.evaluateKeyframeProperty(state.keyframes, activeVideoClip.id, "opacity", mainLocalUs, activeVideoClip.opacity).coerceIn(0f, 1f)
    } else 1f

    // Live transition preview state matching DanteTransitionEffect shader used in MP4 export
    val transitionVisual = remember(activeVideoClip?.id, state.clips, state.playheadUs) {
        if (activeVideoClip == null) {
            TransitionVisual()
        } else {
            val trackClips = state.clips
                .filter { it.trackId == activeVideoClip.trackId }
                .sortedBy { it.startUs }
            val idx = trackClips.indexOfFirst { it.id == activeVideoClip.id }
            val prevStudio = if (idx > 0) TimelineEngine.parseStudio(trackClips[idx - 1]) else null
            val inKind = prevStudio?.transitionKind ?: TransitionKind.NONE
            val inDur = (prevStudio?.transitionDurationUs ?: 450_000L).coerceIn(100_000L, (activeVideoClip.durationUs / 2L).coerceAtLeast(100_000L))
            val outKind = activeStudio.transitionKind
            val outDur = activeStudio.transitionDurationUs.coerceIn(100_000L, (activeVideoClip.durationUs / 2L).coerceAtLeast(100_000L))
            val localUs = (state.playheadUs - activeVideoClip.startUs).coerceAtLeast(0L)

            var kind = TransitionKind.NONE
            var progress = 1f
            var entering = true
            if (inKind != TransitionKind.NONE && localUs < inDur) {
                kind = inKind
                progress = (localUs.toFloat() / inDur.toFloat()).coerceIn(0f, 1f)
                entering = true
            } else if (outKind != TransitionKind.NONE && localUs > activeVideoClip.durationUs - outDur) {
                kind = outKind
                val elapsed = (localUs - (activeVideoClip.durationUs - outDur)).coerceIn(0L, outDur)
                progress = 1f - (elapsed.toFloat() / outDur.toFloat()).coerceIn(0f, 1f)
                entering = false
            }
            val inv = 1f - progress
            val eased = 1f - inv * inv * inv
            when (kind) {
                TransitionKind.NONE -> TransitionVisual()
                TransitionKind.FADE, TransitionKind.DISSOLVE -> TransitionVisual(alpha = eased)
                TransitionKind.FLASH -> TransitionVisual(
                    alpha = 0.25f + 0.75f * eased,
                    flash = sin((1f - progress) * PI).toFloat().coerceIn(0f, 1f) * 0.92f,
                )
                TransitionKind.SLIDE_LEFT -> TransitionVisual(
                    alpha = 0.15f + 0.85f * eased,
                    shiftFractionX = if (entering) -(1f - eased) * 0.35f else (1f - eased) * 0.35f,
                )
                TransitionKind.SLIDE_RIGHT -> TransitionVisual(
                    alpha = 0.15f + 0.85f * eased,
                    shiftFractionX = if (entering) (1f - eased) * 0.35f else -(1f - eased) * 0.35f,
                )
                TransitionKind.ZOOM_IN -> TransitionVisual(
                    alpha = 0.2f + 0.8f * eased,
                    zoom = 1f + (1f - eased) * 0.22f,
                )
            }
        }
    }

    // Real PCM waveform peak extraction for timeline assets
    var waveformVersion by remember { mutableIntStateOf(0) }
    val mediaIdsKey = remember(state.clips, state.mediaById) {
        state.clips.mapNotNull { it.mediaAssetId }.distinct().sorted().joinToString(",")
    }
    LaunchedEffect(mediaIdsKey) {
        val assets = state.clips
            .mapNotNull { it.mediaAssetId?.let { id -> state.mediaById[id] } }
            .filter { MediaKind.fromName(it.kind) != MediaKind.IMAGE }
            .distinctBy { it.id }
        for (asset in assets) {
            if (viewModel.repo.extractWaveformPeaks(asset)) {
                waveformVersion++
            }
        }
    }

    // Bind active video clip to primary ExoPlayer (avoids 50ms effect churn during steady playback)
    val mainPlayheadBucket = if (state.isPlaying && !activeStudio.speedCurveEnabled) {
        0L
    } else if (state.isPlaying) {
        state.playheadUs / 120_000L
    } else {
        state.playheadUs / 50_000L
    }
    LaunchedEffect(activeVideoClip?.id, activeVideoClip?.studioJson, activeVideoClip?.volume, activeVideoClip?.speed, activeVideoClip?.opacity, activeTrackMuted, state.isPlaying, mainPlayheadBucket) {
        val isVideo = activeMedia != null && MediaKind.fromName(activeMedia.kind) == MediaKind.VIDEO
        if (isVideo && activeVideoClip != null) {
            val sourceSeek = TimelineEngine.sourceTimeUs(activeVideoClip, state.playheadUs)
            previewEngine.bindClip(
                clip = activeVideoClip,
                uriString = activeMedia?.uri,
                sourceSeekUs = sourceSeek,
                playheadUs = state.playheadUs,
                isPlaying = state.isPlaying,
                trackMuted = activeTrackMuted,
                studio = activeStudio,
            )
        } else {
            previewEngine.bindClip(null, null, 0L, 0L, false, false, StudioParams())
        }
    }

    // Bind ALL active audio tracks simultaneously (up to 6 synchronized tracks!)
    val audioPlayheadBucket = if (state.isPlaying) 0L else state.playheadUs / 60_000L
    val audioBindKey = remember(activeAudioClips, state.tracks, state.isPlaying, audioPlayheadBucket) {
        activeAudioClips.joinToString(";") { clip ->
            val muted = state.tracks.firstOrNull { it.id == clip.trackId }?.muted ?: false
            "${clip.id}|${clip.studioJson}|${clip.volume}|${clip.speed}|$muted"
        } + "|${state.isPlaying}|$audioPlayheadBucket"
    }
    LaunchedEffect(audioBindKey) {
        val specs = activeAudioClips.mapNotNull { clip ->
            val asset = clip.mediaAssetId?.let { state.mediaById[it] } ?: return@mapNotNull null
            val muted = state.tracks.firstOrNull { it.id == clip.trackId }?.muted ?: false
            AudioPreviewSpec(
                trackId = clip.trackId,
                clip = clip,
                uriString = asset.uri,
                sourceSeekUs = TimelineEngine.sourceTimeUs(clip, state.playheadUs),
                trackMuted = muted,
                studio = TimelineEngine.parseStudio(clip),
            )
        }
        previewEngine.bindAudioClips(specs, state.playheadUs, state.isPlaying)
    }

    // Bind ALL active video overlay (PiP) clips with live Chroma Key!
    val overlayPlayheadBucket = if (state.isPlaying) 0L else state.playheadUs / 60_000L
    val overlayBindKey = remember(activeOverlayClips, state.tracks, state.isPlaying, overlayPlayheadBucket) {
        activeOverlayClips.joinToString(";") { clip ->
            val muted = state.tracks.firstOrNull { it.id == clip.trackId }?.muted ?: false
            "${clip.id}|${clip.studioJson}|${clip.volume}|${clip.speed}|${clip.opacity}|$muted"
        } + "|${state.isPlaying}|$overlayPlayheadBucket"
    }
    LaunchedEffect(overlayBindKey) {
        val specs = activeOverlayClips.mapNotNull { clip ->
            val asset = clip.mediaAssetId?.let { state.mediaById[it] } ?: return@mapNotNull null
            if (MediaKind.fromName(asset.kind) != MediaKind.VIDEO) return@mapNotNull null
            val muted = state.tracks.firstOrNull { it.id == clip.trackId }?.muted ?: false
            OverlayVideoPreviewSpec(
                clip = clip,
                uriString = asset.uri,
                sourceSeekUs = TimelineEngine.sourceTimeUs(clip, state.playheadUs),
                trackMuted = muted,
                studio = TimelineEngine.parseStudio(clip),
            )
        }
        previewEngine.bindOverlayVideoClips(specs, state.playheadUs, state.isPlaying)
    }

    // SINGLE master-clock poll loop during playback (avoids stale playhead closure on photos/gaps!)
    val latestPlayheadUs by rememberUpdatedState(state.playheadUs)
    val latestDurationUs by rememberUpdatedState(state.durationUs)
    LaunchedEffect(state.isPlaying, activeVideoClip?.id, activeMedia?.kind) {
        if (!state.isPlaying) return@LaunchedEffect
        val isVideo = activeMedia != null && MediaKind.fromName(activeMedia.kind) == MediaKind.VIDEO
        var lastTickMs = SystemClock.elapsedRealtime()
        while (true) {
            delay(33L)
            val nowMs = SystemClock.elapsedRealtime()
            val dtUs = ((nowMs - lastTickMs).coerceIn(1L, 120L)) * 1000L
            lastTickMs = nowMs
            if (isVideo) {
                viewModel.syncPlayheadFromEngine(previewEngine.currentTimelinePositionUs(latestPlayheadUs))
            } else {
                val next = latestPlayheadUs + dtUs
                val totalDur = latestDurationUs
                if (totalDur <= 0L || next >= totalDur) {
                    viewModel.onActiveClipPlaybackEnded()
                    break
                } else {
                    viewModel.syncPlayheadFromEngine(next)
                }
            }
        }
    }

    // Active overlays (FIXED visibleText bug: only shows text clips spanning playheadUs!)
    val activeTexts = remember(state.tracks, state.clips, state.playheadUs) {
        TimelineEngine.activeClipsForKind(state.tracks, state.clips, TrackKind.TEXT, state.playheadUs)
    }
    val activeStickers = remember(state.tracks, state.clips, state.playheadUs) {
        TimelineEngine.activeClipsForKind(state.tracks, state.clips, TrackKind.STICKER, state.playheadUs)
    }

    val project = state.project
    var resolutionMenuOpen by remember { mutableStateOf(false) }

    val dockItems = remember {
        listOf(
            DockItem("Bagi", Icons.Rounded.ContentCut, null) { viewModel.splitSelectedClip() },
            DockItem("Overlay", Icons.Rounded.Layers, null) { launchOverlayPicker() },
            DockItem("Chroma", Icons.Rounded.AutoFixHigh, EditorTool.CHROMA) { viewModel.setActiveTool(EditorTool.CHROMA) },
            DockItem("Keyframe", Icons.Rounded.Diamond, EditorTool.KEYFRAME) { viewModel.setActiveTool(EditorTool.KEYFRAME) },
            DockItem("Pangkas", Icons.Rounded.Tune, EditorTool.TRIM) { viewModel.setActiveTool(EditorTool.TRIM) },
            DockItem("Speed", Icons.Rounded.Speed, EditorTool.SPEED) { viewModel.setActiveTool(EditorTool.SPEED) },
            DockItem("Audio", Icons.Rounded.GraphicEq, EditorTool.AUDIO) { viewModel.setActiveTool(EditorTool.AUDIO) },
            DockItem("Filter", Icons.Rounded.FilterVintage, EditorTool.FILTER) { viewModel.setActiveTool(EditorTool.FILTER) },
            DockItem("Opasitas", Icons.Rounded.Opacity, EditorTool.OPACITY) { viewModel.setActiveTool(EditorTool.OPACITY) },
            DockItem("Teks", Icons.Rounded.TextFields, EditorTool.TEXT) { viewModel.setActiveTool(EditorTool.TEXT) },
            DockItem("Caption", Icons.Rounded.ClosedCaption, EditorTool.CAPTION) { viewModel.setActiveTool(EditorTool.CAPTION) },
            DockItem("Stiker", Icons.Rounded.EmojiEmotions, EditorTool.STICKER) { viewModel.setActiveTool(EditorTool.STICKER) },
            DockItem("Transisi", Icons.Rounded.SwapHoriz, EditorTool.TRANSITION) { viewModel.setActiveTool(EditorTool.TRANSITION) },
            DockItem("Rekam", Icons.Rounded.Mic, EditorTool.VOICEOVER) { viewModel.setActiveTool(EditorTool.VOICEOVER) },
            DockItem("TTS", Icons.Rounded.RecordVoiceOver, EditorTool.TTS) { viewModel.setActiveTool(EditorTool.TTS) },
            DockItem("Rasio", Icons.Rounded.AspectRatio, EditorTool.RATIO) { viewModel.setActiveTool(EditorTool.RATIO) },
            DockItem("Duplikat", Icons.Rounded.FileCopy, null) { viewModel.duplicateSelectedClip() },
            DockItem("Hapus", Icons.Rounded.Delete, null) { viewModel.deleteSelectedClip() },
        )
    }

    val previewStageContent: @Composable () -> Unit = {
        Box(
            modifier = Modifier
                .fillMaxSize()
                .background(Color(0xFF08090B))
                .padding(horizontal = 8.dp, vertical = 6.dp),
            contentAlignment = Alignment.Center,
        ) {
            val aspectRatio = remember(project?.width, project?.height) {
                val w = (project?.width ?: 1080).coerceAtLeast(1).toFloat()
                val h = (project?.height ?: 1920).coerceAtLeast(1).toFloat()
                (w / h).coerceIn(0.45f, 2.4f)
            }

            BoxWithConstraints(
                modifier = Modifier
                    .fillMaxHeight()
                    .aspectRatio(aspectRatio)
                    .background(Color(0xFF040507))
                    .border(1.dp, DanteLine.copy(alpha = 0.7f), RoundedCornerShape(2.dp))
                    .clip(RoundedCornerShape(2.dp)),
            ) {
                    val canvasW = constraints.maxWidth.toFloat().coerceAtLeast(1f)
                    val canvasH = constraints.maxHeight.toFloat().coerceAtLeast(1f)

                    // Single Persistent TextureView (avoids Media3 SurfaceView + setVideoEffects freezes!)
                    val isVideo = activeMedia != null && MediaKind.fromName(activeMedia.kind) == MediaKind.VIDEO
                    if (isVideo) {
                        val mainColorEffect = rememberColorRenderEffect(
                            brightness = activeStudio.brightness,
                            contrast = activeStudio.contrast,
                            saturation = activeStudio.saturation,
                        )
                        val mainScaleX = activeStudio.scaleX * keyframeScaleMultiplier * transitionVisual.zoom * if (activeStudio.flipH) -1f else 1f
                        val mainScaleY = activeStudio.scaleY * keyframeScaleMultiplier * transitionVisual.zoom * if (activeStudio.flipV) -1f else 1f
                        AndroidView(
                            factory = { ctx ->
                                TextureView(ctx).apply {
                                    isOpaque = false
                                    previewEngine.attachMainTexture(this)
                                }
                            },
                            update = { tv ->
                                previewEngine.attachMainTexture(tv)
                            },
                            onRelease = { tv ->
                                previewEngine.detachMainTexture(tv)
                            },
                            modifier = Modifier
                                .fillMaxSize()
                                .graphicsLayer {
                                    scaleX = mainScaleX
                                    scaleY = mainScaleY
                                    translationX = transitionVisual.shiftFractionX * canvasW
                                    rotationZ = activeStudio.rotation + keyframeRotationDelta
                                    alpha = keyframeOpacity * transitionVisual.alpha
                                    renderEffect = mainColorEffect
                                },
                        )
                    } else if (activeMedia != null && MediaKind.fromName(activeMedia.kind) == MediaKind.IMAGE) {
                        val colorFilter = remember(activeStudio.brightness, activeStudio.contrast, activeStudio.saturation) {
                            val satMatrix = ColorMatrix().apply { setToSaturation(activeStudio.saturation.coerceIn(0f, 2f)) }
                            val c = activeStudio.contrast.coerceIn(0.5f, 1.8f)
                            val bOffset = activeStudio.brightness.coerceIn(-1f, 1f) * 255f + (1f - c) * 128f
                            val bcMatrix = ColorMatrix(
                                floatArrayOf(
                                    c, 0f, 0f, 0f, bOffset,
                                    0f, c, 0f, 0f, bOffset,
                                    0f, 0f, c, 0f, bOffset,
                                    0f, 0f, 0f, 1f, 0f,
                                )
                            )
                            bcMatrix.timesAssign(satMatrix)
                            ColorFilter.colorMatrix(bcMatrix)
                        }
                        val imgScaleX = activeStudio.scaleX * keyframeScaleMultiplier * transitionVisual.zoom * if (activeStudio.flipH) -1f else 1f
                        val imgScaleY = activeStudio.scaleY * keyframeScaleMultiplier * transitionVisual.zoom * if (activeStudio.flipV) -1f else 1f
                        AsyncImage(
                            model = activeMedia.uri,
                            contentDescription = activeVideoClip?.name,
                            contentScale = ContentScale.Fit,
                            colorFilter = colorFilter,
                            modifier = Modifier
                                .fillMaxSize()
                                .graphicsLayer {
                                    scaleX = imgScaleX
                                    scaleY = imgScaleY
                                    translationX = transitionVisual.shiftFractionX * canvasW
                                    rotationZ = activeStudio.rotation + keyframeRotationDelta
                                }
                                .alpha(keyframeOpacity * transitionVisual.alpha),
                        )
                    } else {
                        Box(modifier = Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
                            Text("Tidak ada klip di playhead", color = DanteMuted, style = MaterialTheme.typography.bodyMedium)
                        }
                    }

                    // Flash transition overlay matching GL shader
                    if (transitionVisual.flash > 0.01f) {
                        Box(
                            modifier = Modifier
                                .fillMaxSize()
                                .background(Color.White.copy(alpha = transitionVisual.flash.coerceIn(0f, 1f))),
                        )
                    }

                    // Active Video & Photo PiP Overlays with keyed TextureView, smooth drag, & downsampled Chroma Key!
                    activeOverlayClips.forEach { ovClip ->
                        val ovAsset = ovClip.mediaAssetId?.let { state.mediaById[it] } ?: return@forEach
                        key(ovClip.id) {
                            val os = remember(ovClip.studioJson) { TimelineEngine.parseStudio(ovClip) }
                            val latestPosX by rememberUpdatedState(os.posX)
                            val latestPosY by rememberUpdatedState(os.posY)
                            var dragDeltaX by remember { mutableFloatStateOf(0f) }
                            var dragDeltaY by remember { mutableFloatStateOf(0f) }

                            val ovLocalUs = (state.playheadUs - ovClip.startUs).coerceAtLeast(0L)
                            val ovPosX = TimelineEngine.evaluateKeyframeProperty(state.keyframes, ovClip.id, "posX", ovLocalUs, os.posX)
                            val ovPosY = TimelineEngine.evaluateKeyframeProperty(state.keyframes, ovClip.id, "posY", ovLocalUs, os.posY)
                            val ovScale = TimelineEngine.evaluateKeyframeProperty(state.keyframes, ovClip.id, "scale", ovLocalUs, os.scaleX)
                            val ovRot = TimelineEngine.evaluateKeyframeProperty(state.keyframes, ovClip.id, "rotation", ovLocalUs, os.rotation)
                            val ovAlpha = TimelineEngine.evaluateKeyframeProperty(state.keyframes, ovClip.id, "opacity", ovLocalUs, ovClip.opacity).coerceIn(0f, 1f)
                            val isSelected = ovClip.id == state.selectedClipId
                            val boxW = (canvasW * ovScale.coerceIn(0.2f, 2.2f)).roundToInt().coerceAtLeast(48)
                            val boxH = (canvasH * ovScale.coerceIn(0.2f, 2.2f)).roundToInt().coerceAtLeast(48)
                            val offsetX = (ovPosX * canvasW - boxW / 2f + dragDeltaX).roundToInt()
                            val offsetY = (ovPosY * canvasH - boxH / 2f + dragDeltaY).roundToInt()
                            val isOvVideo = MediaKind.fromName(ovAsset.kind) == MediaKind.VIDEO

                            Box(
                                modifier = Modifier
                                    .offset { IntOffset(offsetX, offsetY) }
                                    .size(
                                        width = with(androidx.compose.ui.platform.LocalDensity.current) { boxW.toDp() },
                                        height = with(androidx.compose.ui.platform.LocalDensity.current) { boxH.toDp() },
                                    )
                                    .graphicsLayer {
                                        rotationZ = ovRot
                                        scaleX = if (os.flipH) -1f else 1f
                                        scaleY = if (os.flipV) -1f else 1f
                                    }
                                    .alpha(ovAlpha)
                                    .border(
                                        width = if (isSelected) 2.dp else 0.dp,
                                        color = if (isSelected) DanteCyan else Color.Transparent,
                                        shape = RoundedCornerShape(4.dp),
                                    )
                                    .pointerInput(ovClip.id, canvasW, canvasH) {
                                        detectDragGestures(
                                            onDragEnd = {
                                                val nextX = (latestPosX + dragDeltaX / canvasW).coerceIn(0.05f, 0.95f)
                                                val nextY = (latestPosY + dragDeltaY / canvasH).coerceIn(0.05f, 0.95f)
                                                dragDeltaX = 0f
                                                dragDeltaY = 0f
                                                viewModel.moveOverlayClip(ovClip.id, nextX, nextY)
                                            },
                                            onDragCancel = {
                                                dragDeltaX = 0f
                                                dragDeltaY = 0f
                                            },
                                        ) { change, drag ->
                                            change.consume()
                                            dragDeltaX += drag.x
                                            dragDeltaY += drag.y
                                        }
                                    }
                                    .clickable { viewModel.selectClip(ovClip.id) },
                            ) {
                                if (isOvVideo) {
                                    val ovColorEffect = rememberColorRenderEffect(
                                        brightness = os.brightness,
                                        contrast = os.contrast,
                                        saturation = os.saturation,
                                    )
                                    AndroidView(
                                        factory = { ctx ->
                                            TextureView(ctx).apply {
                                                isOpaque = false
                                                previewEngine.attachOverlayTexture(ovClip.id, this)
                                            }
                                        },
                                        update = { tv ->
                                            previewEngine.attachOverlayTexture(ovClip.id, tv)
                                        },
                                        onRelease = { tv ->
                                            previewEngine.detachOverlayTexture(ovClip.id, tv)
                                        },
                                        modifier = Modifier
                                            .fillMaxSize()
                                            .graphicsLayer {
                                                renderEffect = ovColorEffect
                                            },
                                    )
                                } else if (os.chromaEnabled) {
                                    var keyedBitmap by remember(ovClip.id) { mutableStateOf<Bitmap?>(null) }
                                    val chromaKeySig = "${ovAsset.uri}|${os.chromaColorHex}|${os.chromaSimilarity}|${os.chromaSmoothness}|${os.chromaSpill}"
                                    LaunchedEffect(chromaKeySig) {
                                        keyedBitmap = withContext(Dispatchers.Default) {
                                            decodeDownsampledBitmap(context, ovAsset.uri, maxDimPx = 1080)?.let { raw ->
                                                val result = DanteChromaKeyEffect.applyToBitmap(
                                                    src = raw,
                                                    keyColorHex = os.chromaColorHex,
                                                    similarity = os.chromaSimilarity,
                                                    smoothness = os.chromaSmoothness,
                                                    spill = os.chromaSpill,
                                                )
                                                if (raw !== result && !raw.isRecycled) raw.recycle()
                                                result
                                            }
                                        }
                                    }
                                    val bmp = keyedBitmap
                                    if (bmp != null) {
                                        Image(
                                            bitmap = bmp.asImageBitmap(),
                                            contentDescription = ovClip.name,
                                            contentScale = ContentScale.Fit,
                                            modifier = Modifier.fillMaxSize(),
                                        )
                                    } else {
                                        AsyncImage(
                                            model = ovAsset.uri,
                                            contentDescription = ovClip.name,
                                            contentScale = ContentScale.Fit,
                                            modifier = Modifier.fillMaxSize(),
                                        )
                                    }
                                } else {
                                    AsyncImage(
                                        model = ovAsset.uri,
                                        contentDescription = ovClip.name,
                                        contentScale = ContentScale.Fit,
                                        modifier = Modifier.fillMaxSize(),
                                    )
                                }
                            }
                        }
                    }

                    // Draggable Text Overlays (keyed + local drag delta to avoid stale closures & DB thrashing)
                    activeTexts.forEach { textClip ->
                        key(textClip.id) {
                            val ts = remember(textClip.studioJson) { TimelineEngine.parseStudio(textClip) }
                            val latestPosX by rememberUpdatedState(ts.posX)
                            val latestPosY by rememberUpdatedState(ts.posY)
                            var dragDeltaX by remember { mutableFloatStateOf(0f) }
                            var dragDeltaY by remember { mutableFloatStateOf(0f) }
                            val xPx = (ts.posX * canvasW + dragDeltaX).roundToInt()
                            val yPx = (ts.posY * canvasH + dragDeltaY).roundToInt()
                            val localUs = (state.playheadUs - textClip.startUs).coerceIn(0L, textClip.durationUs)
                            val textAnim = evaluateTextAnimation(
                                kind = ts.textAnimation,
                                localUs = localUs,
                                clipDurationUs = textClip.durationUs,
                                animDurationUs = ts.textAnimDurationUs,
                            )
                            val txtScale = TimelineEngine.evaluateKeyframeProperty(state.keyframes, textClip.id, "scale", localUs, 1f) * textAnim.scale
                            val txtRot = TimelineEngine.evaluateKeyframeProperty(state.keyframes, textClip.id, "rotation", localUs, ts.rotation) + textAnim.rotationDeg
                            val txtAlpha = (TimelineEngine.evaluateKeyframeProperty(state.keyframes, textClip.id, "opacity", localUs, textClip.opacity) * textAnim.alpha).coerceIn(0f, 1f)
                            Box(
                                modifier = Modifier
                                    .offset { IntOffset(xPx - 80, yPx - 28) }
                                    .graphicsLayer {
                                        scaleX = txtScale
                                        scaleY = txtScale
                                        translationX = textAnim.offsetXFraction * canvasW
                                        translationY = textAnim.offsetYFraction * canvasH
                                        rotationZ = txtRot
                                        alpha = txtAlpha
                                    }
                                    .clip(RoundedCornerShape(6.dp))
                                    .background(Color(safeParseColorInt(ts.textBgHex, 0x880A0A0D.toInt())))
                                    .border(
                                        width = if (textClip.id == state.selectedClipId) 1.5.dp else 0.dp,
                                        color = if (textClip.id == state.selectedClipId) DanteCyan else Color.Transparent,
                                        shape = RoundedCornerShape(6.dp),
                                    )
                                    .pointerInput(textClip.id, canvasW, canvasH) {
                                        detectDragGestures(
                                            onDragEnd = {
                                                val nextX = (latestPosX + dragDeltaX / canvasW).coerceIn(0.08f, 0.92f)
                                                val nextY = (latestPosY + dragDeltaY / canvasH).coerceIn(0.08f, 0.92f)
                                                dragDeltaX = 0f
                                                dragDeltaY = 0f
                                                viewModel.moveOverlayClip(textClip.id, nextX, nextY)
                                            },
                                            onDragCancel = {
                                                dragDeltaX = 0f
                                                dragDeltaY = 0f
                                            },
                                        ) { change, drag ->
                                            change.consume()
                                            dragDeltaX += drag.x
                                            dragDeltaY += drag.y
                                        }
                                    }
                                    .clickable { viewModel.selectClip(textClip.id) }
                                    .padding(horizontal = 10.dp, vertical = 4.dp),
                            ) {
                                val fullText = ts.textContent ?: textClip.name
                                val labelText = if (ts.textAnimation == TextAnimationKind.TYPEWRITER) {
                                    val count = (fullText.length * textAnim.visibleCharFraction).roundToInt().coerceIn(1, fullText.length.coerceAtLeast(1))
                                    fullText.take(count)
                                } else {
                                    fullText
                                }
                                val labelSize = (ts.textSizeSp * 0.65f).sp
                                if (!ts.textOutlineHex.isNullOrBlank()) {
                                    Text(
                                        text = labelText,
                                        color = Color(safeParseColorInt(ts.textOutlineHex, 0xFF000000.toInt())),
                                        fontSize = labelSize,
                                        fontWeight = FontWeight.Bold,
                                        softWrap = true,
                                        maxLines = 4,
                                        style = TextStyle(drawStyle = Stroke(width = 6f, join = StrokeJoin.Round)),
                                    )
                                }
                                Text(
                                    text = labelText,
                                    color = Color(safeParseColorInt(ts.textColorHex)),
                                    fontSize = labelSize,
                                    fontWeight = FontWeight.Bold,
                                    softWrap = true,
                                    maxLines = 4,
                                    style = if (textAnim.glowStrength > 0.05f) {
                                        TextStyle(
                                            shadow = androidx.compose.ui.graphics.Shadow(
                                                color = DanteCyan.copy(alpha = textAnim.glowStrength.coerceIn(0f, 1f)),
                                                offset = androidx.compose.ui.geometry.Offset.Zero,
                                                blurRadius = 22f * textAnim.glowStrength,
                                            ),
                                        )
                                    } else {
                                        TextStyle.Default
                                    },
                                )
                            }
                        }
                    }

                    // Draggable Sticker Overlays (keyed + local drag delta)
                    activeStickers.forEach { stClip ->
                        key(stClip.id) {
                            val ss = remember(stClip.studioJson) { TimelineEngine.parseStudio(stClip) }
                            val latestPosX by rememberUpdatedState(ss.posX)
                            val latestPosY by rememberUpdatedState(ss.posY)
                            var dragDeltaX by remember { mutableFloatStateOf(0f) }
                            var dragDeltaY by remember { mutableFloatStateOf(0f) }
                            val stickerInfo = StickerItem.entries.firstOrNull { it.id == ss.stickerId } ?: StickerItem.STAR
                            val bgCol = Color(safeParseColorInt(stickerInfo.colorHex))
                            val xPx = (ss.posX * canvasW + dragDeltaX).roundToInt()
                            val yPx = (ss.posY * canvasH + dragDeltaY).roundToInt()
                            Box(
                                modifier = Modifier
                                    .offset { IntOffset(xPx - 44, yPx - 22) }
                                    .clip(RoundedCornerShape(10.dp))
                                    .background(bgCol)
                                    .border(
                                        width = if (stClip.id == state.selectedClipId) 2.dp else 0.dp,
                                        color = Color.White,
                                        shape = RoundedCornerShape(10.dp),
                                    )
                                    .pointerInput(stClip.id, canvasW, canvasH) {
                                        detectDragGestures(
                                            onDragEnd = {
                                                val nextX = (latestPosX + dragDeltaX / canvasW).coerceIn(0.08f, 0.92f)
                                                val nextY = (latestPosY + dragDeltaY / canvasH).coerceIn(0.08f, 0.92f)
                                                dragDeltaX = 0f
                                                dragDeltaY = 0f
                                                viewModel.moveOverlayClip(stClip.id, nextX, nextY)
                                            },
                                            onDragCancel = {
                                                dragDeltaX = 0f
                                                dragDeltaY = 0f
                                            },
                                        ) { change, drag ->
                                            change.consume()
                                            dragDeltaX += drag.x
                                            dragDeltaY += drag.y
                                        }
                                    }
                                    .clickable { viewModel.selectClip(stClip.id) }
                                    .padding(horizontal = 12.dp, vertical = 6.dp),
                            ) {
                                Text(stickerInfo.label, color = DanteOnCyan, fontWeight = FontWeight.ExtraBold, fontSize = 12.sp)
                            }
                        }
                    }
                }

            if (state.fullscreenPreview) {
                IconButton(
                    onClick = { viewModel.setFullscreen(false) },
                    modifier = Modifier
                        .align(Alignment.TopStart)
                        .windowInsetsPadding(
                            WindowInsets.statusBars.union(
                                WindowInsets.displayCutout.only(WindowInsetsSides.Top + WindowInsetsSides.Start)
                            )
                        )
                        .padding(8.dp),
                ) {
                    Icon(Icons.Rounded.FullscreenExit, contentDescription = "Keluar layar penuh", tint = Color.White)
                }
            }
        }
    }

    val toolSheetContent: @Composable () -> Unit = {
        val tool = state.activeTool
        if (tool != null) {
            EditorToolSheet(
                tool = tool,
                state = state,
                exportState = exportState,
                isBusy = isBusy,
                onClose = { viewModel.setActiveTool(null) },
                onUpdateSelected = { fn -> viewModel.updateSelectedClip(pushHistory = true, transform = fn) },
                onUpdateSelectedLive = { fn -> viewModel.updateSelectedClip(pushHistory = false, transform = fn) },
                onApplyFilter = viewModel::applyFilterToSelected,
                onRemoveBackground = viewModel::removeBackgroundFromSelectedPhoto,
                onSetTransition = viewModel::setClipTransition,
                onAddText = viewModel::addTextOverlay,
                onAddSticker = viewModel::addStickerOverlay,
                onUpdateAspectFps = viewModel::updateProjectAspectAndFps,
                onVoiceOverFinished = viewModel::addVoiceOverClip,
                onTrimStartDelta = { delta ->
                    state.selectedClip?.let { c -> viewModel.trimClipEdge(c.id, true, c.startUs + delta) }
                },
                onTrimEndDelta = { delta ->
                    state.selectedClip?.let { c -> viewModel.trimClipEdge(c.id, false, c.startUs + c.durationUs + delta) }
                },
                onAddOverlayMedia = ::launchOverlayPicker,
                onUpdateSpeedCurve = viewModel::updateSpeedCurve,
                onAddKeyframeProp = viewModel::addKeyframeAtPlayhead,
                onAddAllKeyframes = viewModel::addAllKeyframesAtPlayhead,
                onDeleteKeyframe = viewModel::deleteKeyframe,
                onSeekKeyframe = { t -> viewModel.scrubTo(t); viewModel.endScrub() },
                onTranscribeClipOffline = viewModel::transcribeSelectedClipOffline,
                onAddCaptionSegments = { segs, st -> viewModel.addCaptionSegments(segs, st, toastPrefix = "Dikte") },
                onImportSrt = viewModel::importSrtFile,
                onExportSrt = viewModel::exportCaptionsToSrt,
                onDetectBeats = viewModel::detectBeatsOnSelectedClip,
                onAutoAlignToBeats = viewModel::autoAlignClipsToBeats,
                onRemoveSilence = viewModel::removeSilenceOnSelectedClip,
                onConvertLongToShort = viewModel::convertLongToShort,
                onSynthesizeTts = viewModel::synthesizeTtsToTimeline,
                onAnalyzeVoiceFile = viewModel::analyzeVoiceSampleUri,
                onAnalyzeVoiceRecording = viewModel::analyzeVoiceSampleFile,
                onClearVoiceProfile = viewModel::clearVoiceProfile,
                onUpdateCaptionText = viewModel::updateCaptionClipText,
                onDeleteCaption = viewModel::deleteCaptionClip,
                onStripFillers = viewModel::stripFillerWordsFromCaptions,
                onSeekToTime = viewModel::seekToTimelineUs,
                onStartExport = viewModel::startExport,
                onCancelExport = viewModel::cancelExport,
                onResetExport = viewModel::resetExportState,
            )
        }
    }

    val timelineBoardContent: @Composable () -> Unit = {
        TimelineBoard(
            tracks = state.tracks,
            clips = state.clips,
            markers = state.markers,
            keyframes = state.keyframes,
            mediaById = state.mediaById,
            selectedClipId = state.selectedClipId,
            playheadUs = state.playheadUs,
            durationUs = state.durationUs,
            snapping = state.snapping,
            snapGuideUs = state.activeSnapGuideUs,
            zoomPxPerSec = state.zoomPxPerSec,
            waveformProvider = remember(waveformVersion) { { assetId -> viewModel.repo.getWaveformBars(assetId) } },
            onToggleSnap = viewModel::toggleSnapping,
            onZoomChange = viewModel::setZoom,
            onAddMedia = {
                runCatching {
                    mediaPicker.launch(
                        PickVisualMediaRequest(ActivityResultContracts.PickVisualMedia.ImageAndVideo)
                    )
                }.onFailure {
                    runCatching {
                        documentPicker.launch(arrayOf("video/*", "image/*", "audio/*"))
                    }.onFailure {
                        viewModel.showToast("Tidak dapat membuka pemilih media.")
                    }
                }
            },
            onAddOverlay = ::launchOverlayPicker,
            onAddFile = {
                runCatching {
                    documentPicker.launch(arrayOf("video/*", "image/*", "audio/*"))
                }.onFailure {
                    viewModel.showToast("Tidak dapat membuka pengelola file.")
                }
            },
            onAddText = { viewModel.setActiveTool(EditorTool.TEXT) },
            onAddAudioTrack = {
                runCatching {
                    audioTrackLauncherFallback(audioNewTrackPicker::launch)
                }.onFailure {
                    viewModel.addTrack(TrackKind.AUDIO)
                }
            },
            onToggleTrackMute = viewModel::toggleTrackMute,
            onToggleTrackLock = viewModel::toggleTrackLock,
            onSelectClip = viewModel::selectClip,
            onScrub = viewModel::scrubTo,
            onScrubEnd = viewModel::endScrub,
            onTrim = viewModel::trimClipEdge,
            onReorder = viewModel::reorderClip,
            onUpdateSnapGuide = viewModel::updateSnapGuide,
            onClickTransitionJoin = { clipId -> viewModel.setActiveTool(EditorTool.TRANSITION, transitionClipId = clipId) },
            onSeekKeyframe = { t -> viewModel.scrubTo(t); viewModel.endScrub() },
            onRetimeKeyframe = viewModel::retimeKeyframe,
        )
    }

    val transportBarContent: @Composable (showUndoRedo: Boolean) -> Unit = { showUndoRedo ->
        Column(modifier = Modifier.fillMaxWidth().background(DanteSurface)) {
            HorizontalDivider(thickness = 1.dp, color = DanteLine)
            Row(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(48.dp)
                    .padding(horizontal = 4.dp),
                verticalAlignment = Alignment.CenterVertically,
            ) {
                IconButton(onClick = { viewModel.setFullscreen(true) }) {
                    Icon(Icons.Rounded.Fullscreen, contentDescription = "Layar penuh", tint = DanteMuted, modifier = Modifier.size(20.dp))
                }
                Text(
                    text = "${TimelineEngine.formatTimecode(state.playheadUs)} / ${TimelineEngine.formatDurationShort(state.durationUs)}",
                    style = MaterialTheme.typography.labelSmall,
                    color = DanteText,
                    maxLines = 1,
                )
                Spacer(Modifier.weight(1f))
                IconButton(
                    onClick = { viewModel.togglePlaying() },
                    modifier = Modifier.testTag("transport_play_button"),
                ) {
                    Box(
                        modifier = Modifier
                            .size(32.dp)
                            .clip(RoundedCornerShape(6.dp))
                            .background(DanteCyan),
                        contentAlignment = Alignment.Center,
                    ) {
                        Icon(
                            imageVector = if (state.isPlaying) Icons.Rounded.Pause else Icons.Rounded.PlayArrow,
                            contentDescription = if (state.isPlaying) "Jeda" else "Putar",
                            tint = DanteOnCyan,
                            modifier = Modifier.size(20.dp),
                        )
                    }
                }
                Spacer(Modifier.weight(1f))
                IconButton(onClick = { viewModel.addKeyframeAtPlayhead() }) {
                    Icon(Icons.Rounded.Diamond, contentDescription = "Tambah keyframe", tint = DanteText, modifier = Modifier.size(18.dp))
                }
                if (showUndoRedo) {
                    IconButton(onClick = { viewModel.undo() }, enabled = state.canUndo) {
                        Icon(
                            Icons.AutoMirrored.Rounded.Undo,
                            contentDescription = "Urungkan",
                            tint = if (state.canUndo) DanteText else DanteMuted.copy(alpha = 0.35f),
                            modifier = Modifier.size(19.dp),
                        )
                    }
                    IconButton(onClick = { viewModel.redo() }, enabled = state.canRedo) {
                        Icon(
                            Icons.AutoMirrored.Rounded.Redo,
                            contentDescription = "Ulangi",
                            tint = if (state.canRedo) DanteText else DanteMuted.copy(alpha = 0.35f),
                            modifier = Modifier.size(19.dp),
                        )
                    }
                }
            }
            HorizontalDivider(thickness = 1.dp, color = DanteLine)
        }
    }

    BoxWithConstraints(modifier = Modifier.fillMaxSize().background(DanteBg)) {
        val isDesktopLayout = maxWidth >= 840.dp

        Column(modifier = Modifier.fillMaxSize()) {
            // 1. Concat-style Compact Top Studio Header Bar
            if (!state.fullscreenPreview) {
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(DanteSurface)
                        .windowInsetsPadding(
                            WindowInsets.statusBars.union(
                                WindowInsets.displayCutout.only(WindowInsetsSides.Top + WindowInsetsSides.Horizontal)
                            )
                        )
                        .padding(horizontal = 4.dp, vertical = 2.dp),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    IconButton(
                        onClick = { viewModel.navigateHome() },
                        modifier = Modifier.testTag("editor_close_button"),
                    ) {
                        Icon(Icons.Rounded.Close, contentDescription = "Kembali ke beranda", tint = DanteText, modifier = Modifier.size(20.dp))
                    }
                    Text(
                        text = project?.name ?: "Dante Cut",
                        style = MaterialTheme.typography.titleMedium,
                        color = DanteText,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                        modifier = Modifier.weight(1f).padding(end = 8.dp),
                    )
                    if (isDesktopLayout) {
                        IconButton(onClick = { viewModel.undo() }, enabled = state.canUndo) {
                            Icon(
                                Icons.AutoMirrored.Rounded.Undo,
                                contentDescription = "Urungkan",
                                tint = if (state.canUndo) DanteText else DanteMuted.copy(alpha = 0.35f),
                                modifier = Modifier.size(19.dp),
                            )
                        }
                        IconButton(onClick = { viewModel.redo() }, enabled = state.canRedo) {
                            Icon(
                                Icons.AutoMirrored.Rounded.Redo,
                                contentDescription = "Ulangi",
                                tint = if (state.canRedo) DanteText else DanteMuted.copy(alpha = 0.35f),
                                modifier = Modifier.size(19.dp),
                            )
                        }
                        Spacer(Modifier.width(4.dp))
                    }
                    Box {
                        Surface(
                            shape = RoundedCornerShape(4.dp),
                            color = DanteSurfaceAlt,
                            modifier = Modifier
                                .minimumInteractiveComponentSize()
                                .clip(RoundedCornerShape(4.dp))
                                .border(1.dp, DanteLine, RoundedCornerShape(4.dp))
                                .clickable { resolutionMenuOpen = true },
                        ) {
                            val shortSide = minOf(project?.width ?: 1080, project?.height ?: 1920)
                            Text(
                                text = "${shortSide}p · ${project?.fpsNum ?: 30}fps",
                                style = MaterialTheme.typography.labelSmall,
                                color = DanteText,
                                modifier = Modifier.padding(horizontal = 10.dp, vertical = 7.dp),
                            )
                        }
                        DropdownMenu(
                            expanded = resolutionMenuOpen,
                            onDismissRequest = { resolutionMenuOpen = false },
                            containerColor = DanteSurfaceAlt,
                        ) {
                            listOf(
                                Triple("9:16 • 30fps", AspectPreset.RATIO_9_16, 30),
                                Triple("9:16 • 60fps", AspectPreset.RATIO_9_16, 60),
                                Triple("16:9 • 30fps", AspectPreset.RATIO_16_9, 30),
                                Triple("1:1 • 30fps", AspectPreset.RATIO_1_1, 30),
                            ).forEach { (label, aspect, fps) ->
                                DropdownMenuItem(
                                    text = { Text(label, color = DanteText) },
                                    onClick = {
                                        resolutionMenuOpen = false
                                        viewModel.updateProjectAspectAndFps(aspect, fps)
                                    },
                                )
                            }
                        }
                    }
                    Spacer(Modifier.width(6.dp))
                    Button(
                        onClick = { viewModel.setActiveTool(EditorTool.EXPORT) },
                        colors = ButtonDefaults.buttonColors(containerColor = DanteCyan, contentColor = DanteOnCyan),
                        shape = RoundedCornerShape(6.dp),
                        modifier = Modifier
                            .minimumInteractiveComponentSize()
                            .height(38.dp)
                            .testTag("editor_export_button"),
                    ) {
                        Text("Ekspor", style = MaterialTheme.typography.labelLarge, fontWeight = FontWeight.ExtraBold)
                    }
                    Spacer(Modifier.width(4.dp))
                }
                HorizontalDivider(thickness = 1.dp, color = DanteLine)
            }

            if (state.fullscreenPreview) {
                Box(modifier = Modifier.fillMaxWidth().weight(1f)) {
                    previewStageContent()
                }
            } else if (isDesktopLayout) {
                // TRUE CONCAT 3-PANE DESKTOP NLE LAYOUT: Left Tool Rail | Center Monitor | Right Inspector / Bottom Full-Width Timeline
                Row(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(0.55f),
                ) {
                    // Left Vertical Tool Rail
                    LazyColumn(
                        modifier = Modifier
                            .width(74.dp)
                            .fillMaxHeight()
                            .background(DanteSurface)
                            .padding(vertical = 4.dp),
                        horizontalAlignment = Alignment.CenterHorizontally,
                        verticalArrangement = Arrangement.spacedBy(2.dp),
                    ) {
                        items(dockItems, key = { it.label }) { item ->
                            val isActive = item.tool != null && state.activeTool == item.tool
                            Column(
                                modifier = Modifier
                                    .width(66.dp)
                                    .height(52.dp)
                                    .clip(RoundedCornerShape(6.dp))
                                    .background(if (isActive) DanteCyan.copy(alpha = 0.16f) else Color.Transparent)
                                    .border(
                                        width = if (isActive) 1.dp else 0.dp,
                                        color = if (isActive) DanteCyan.copy(alpha = 0.6f) else Color.Transparent,
                                        shape = RoundedCornerShape(6.dp),
                                    )
                                    .clickable(onClick = item.onClick),
                                horizontalAlignment = Alignment.CenterHorizontally,
                                verticalArrangement = Arrangement.Center,
                            ) {
                                Icon(
                                    item.icon,
                                    contentDescription = item.label,
                                    tint = if (isActive) DanteCyan else DanteText,
                                    modifier = Modifier.size(19.dp),
                                )
                                Spacer(Modifier.height(3.dp))
                                Text(
                                    text = item.label,
                                    style = MaterialTheme.typography.labelMedium,
                                    color = if (isActive) DanteCyan else DanteMuted,
                                    maxLines = 1,
                                    fontSize = 10.sp,
                                )
                            }
                        }
                    }
                    VerticalDivider(thickness = 1.dp, color = DanteLine)

                    // Center Monitor + Transport
                    Column(
                        modifier = Modifier
                            .weight(1f)
                            .fillMaxHeight(),
                    ) {
                        Box(modifier = Modifier.fillMaxWidth().weight(1f)) {
                            previewStageContent()
                        }
                        transportBarContent(false)
                    }
                    VerticalDivider(thickness = 1.dp, color = DanteLine)

                    // Right Contextual Inspector Panel (always visible like Concat!)
                    Box(
                        modifier = Modifier
                            .width(316.dp)
                            .fillMaxHeight()
                            .background(DanteSurface),
                    ) {
                        if (state.activeTool != null) {
                            toolSheetContent()
                        } else {
                            ConcatInspectorSummary(
                                selectedClipName = state.selectedClip?.name,
                                selectedClipDurationUs = state.selectedClip?.durationUs,
                                totalClips = state.clips.size,
                                trackCount = state.tracks.size,
                                aspectLabel = project?.let { "${it.width}×${it.height} · ${it.fpsNum}fps" } ?: "1080×1920 · 30fps",
                                onOpenTool = { viewModel.setActiveTool(it) },
                                onSplit = { viewModel.splitSelectedClip() },
                                onDuplicate = { viewModel.duplicateSelectedClip() },
                                onDelete = { viewModel.deleteSelectedClip() },
                            )
                        }
                    }
                }

                HorizontalDivider(thickness = 1.dp, color = DanteLine)
                // Full-width bottom Multi-Track Timeline
                Box(
                    modifier = Modifier
                        .fillMaxWidth()
                        .weight(0.45f)
                        .windowInsetsPadding(
                            WindowInsets.navigationBars.union(
                                WindowInsets.displayCutout.only(WindowInsetsSides.Bottom + WindowInsetsSides.Horizontal)
                            )
                        ),
                ) {
                    timelineBoardContent()
                }
            } else {
                // COMPACT PHONE NLE LAYOUT: Monitor -> Transport -> Timeline/Inspector -> Flat Tool Dock
                Box(modifier = Modifier.fillMaxWidth().weight(0.43f)) {
                    previewStageContent()
                }
                transportBarContent(true)
                Box(modifier = Modifier.fillMaxWidth().weight(0.57f)) {
                    if (state.activeTool != null) {
                        toolSheetContent()
                    } else {
                        timelineBoardContent()
                    }
                }
                HorizontalDivider(thickness = 1.dp, color = DanteLine)
                LazyRow(
                    modifier = Modifier
                        .fillMaxWidth()
                        .background(DanteSurface)
                        .windowInsetsPadding(
                            WindowInsets.navigationBars.union(
                                WindowInsets.displayCutout.only(WindowInsetsSides.Bottom + WindowInsetsSides.Horizontal)
                            )
                        )
                        .padding(horizontal = 4.dp, vertical = 4.dp),
                    horizontalArrangement = Arrangement.spacedBy(2.dp),
                ) {
                    items(dockItems, key = { it.label }) { item ->
                        val isActive = item.tool != null && state.activeTool == item.tool
                        Column(
                            modifier = Modifier
                                .width(64.dp)
                                .height(56.dp)
                                .clip(RoundedCornerShape(6.dp))
                                .background(if (isActive) DanteCyan.copy(alpha = 0.16f) else Color.Transparent)
                                .border(
                                    width = if (isActive) 1.dp else 0.dp,
                                    color = if (isActive) DanteCyan.copy(alpha = 0.55f) else Color.Transparent,
                                    shape = RoundedCornerShape(6.dp),
                                )
                                .clickable(onClick = item.onClick),
                            horizontalAlignment = Alignment.CenterHorizontally,
                            verticalArrangement = Arrangement.Center,
                        ) {
                            Icon(
                                item.icon,
                                contentDescription = item.label,
                                tint = if (isActive) DanteCyan else DanteText,
                                modifier = Modifier.size(20.dp),
                            )
                            Spacer(Modifier.height(3.dp))
                            Text(
                                item.label,
                                style = MaterialTheme.typography.labelMedium,
                                color = if (isActive) DanteCyan else DanteMuted,
                                maxLines = 1,
                                fontSize = 10.sp,
                            )
                        }
                    }
                }
            }
        }

        if (isBusy) {
            Surface(
                shape = RoundedCornerShape(999.dp),
                color = DanteSurface.copy(alpha = 0.94f),
                modifier = Modifier
                    .align(Alignment.TopCenter)
                    .windowInsetsPadding(WindowInsets.statusBars)
                    .padding(top = 56.dp)
                    .border(1.dp, DanteCyan.copy(alpha = 0.5f), RoundedCornerShape(999.dp)),
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 16.dp, vertical = 10.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(10.dp),
                ) {
                    CircularProgressIndicator(color = DanteCyan, strokeWidth = 2.dp, modifier = Modifier.size(16.dp))
                    Text("Memproses media…", style = MaterialTheme.typography.labelLarge, color = DanteText)
                }
            }
        }

        SnackbarHost(
            hostState = snackbarHostState,
            modifier = Modifier.align(Alignment.TopCenter).windowInsetsPadding(WindowInsets.statusBars).padding(top = 56.dp),
        )
    }
}

@Composable
private fun ConcatInspectorSummary(
    selectedClipName: String?,
    selectedClipDurationUs: Long?,
    totalClips: Int,
    trackCount: Int,
    aspectLabel: String,
    onOpenTool: (EditorTool) -> Unit,
    onSplit: () -> Unit,
    onDuplicate: () -> Unit,
    onDelete: () -> Unit,
) {
    Column(
        modifier = Modifier
            .fillMaxSize()
            .verticalScroll(rememberScrollState()),
    ) {
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .height(42.dp)
                .background(DanteSurfaceAlt)
                .padding(horizontal = 12.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.SpaceBetween,
        ) {
            Text(
                text = "INSPECTOR",
                style = MaterialTheme.typography.labelSmall,
                color = DanteText,
                fontWeight = FontWeight.Bold,
            )
            Text(
                text = if (selectedClipName != null) "KLIP AKTIF" else "PROYEK",
                style = MaterialTheme.typography.labelSmall,
                color = DanteCyan,
                fontWeight = FontWeight.Bold,
            )
        }
        HorizontalDivider(thickness = 1.dp, color = DanteLine)

        Column(
            modifier = Modifier.padding(12.dp),
            verticalArrangement = Arrangement.spacedBy(10.dp),
        ) {
            Column(
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(6.dp))
                    .background(DanteSurfaceAlt)
                    .border(1.dp, DanteLine, RoundedCornerShape(6.dp))
                    .padding(10.dp),
                verticalArrangement = Arrangement.spacedBy(4.dp),
            ) {
                Text(
                    text = selectedClipName ?: "Tidak ada klip dipilih",
                    style = MaterialTheme.typography.titleMedium,
                    color = DanteText,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                )
                Text(
                    text = if (selectedClipDurationUs != null) {
                        "Durasi: ${TimelineEngine.formatTimecode(selectedClipDurationUs)}"
                    } else {
                        "$totalClips klip · $trackCount trek · $aspectLabel"
                    },
                    style = MaterialTheme.typography.labelSmall,
                    color = DanteMuted,
                )
            }

            if (selectedClipName != null) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    Surface(
                        shape = RoundedCornerShape(4.dp),
                        color = DanteSurfaceAlt,
                        modifier = Modifier
                            .weight(1f)
                            .minimumInteractiveComponentSize()
                            .border(1.dp, DanteLine, RoundedCornerShape(4.dp))
                            .clickable(onClick = onSplit),
                    ) {
                        Text(
                            text = "Bagi",
                            style = MaterialTheme.typography.labelMedium,
                            color = DanteText,
                            modifier = Modifier.padding(vertical = 10.dp, horizontal = 8.dp),
                        )
                    }
                    Surface(
                        shape = RoundedCornerShape(4.dp),
                        color = DanteSurfaceAlt,
                        modifier = Modifier
                            .weight(1f)
                            .minimumInteractiveComponentSize()
                            .border(1.dp, DanteLine, RoundedCornerShape(4.dp))
                            .clickable(onClick = onDuplicate),
                    ) {
                        Text(
                            text = "Duplikat",
                            style = MaterialTheme.typography.labelMedium,
                            color = DanteText,
                            modifier = Modifier.padding(vertical = 10.dp, horizontal = 8.dp),
                        )
                    }
                    Surface(
                        shape = RoundedCornerShape(4.dp),
                        color = DanteSurfaceAlt,
                        modifier = Modifier
                            .weight(1f)
                            .minimumInteractiveComponentSize()
                            .border(1.dp, DanteLine, RoundedCornerShape(4.dp))
                            .clickable(onClick = onDelete),
                    ) {
                        Text(
                            text = "Hapus",
                            style = MaterialTheme.typography.labelMedium,
                            color = com.example.ui.theme.DanteDanger,
                            modifier = Modifier.padding(vertical = 10.dp, horizontal = 8.dp),
                        )
                    }
                }
            }

            Text(
                text = "PANEL CEPAT",
                style = MaterialTheme.typography.labelSmall,
                color = DanteMuted,
                fontWeight = FontWeight.Bold,
            )

            val shortcuts = listOf(
                Pair("Filter & Warna", EditorTool.FILTER),
                Pair("Kecepatan", EditorTool.SPEED),
                Pair("Audio & EQ", EditorTool.AUDIO),
                Pair("Auto Caption", EditorTool.CAPTION),
                Pair("Teks Overlay", EditorTool.TEXT),
                Pair("Chroma Key", EditorTool.CHROMA),
                Pair("Transisi", EditorTool.TRANSITION),
                Pair("Suara TTS", EditorTool.TTS),
            )
            shortcuts.chunked(2).forEach { pair ->
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    pair.forEach { (label, tool) ->
                        Surface(
                            shape = RoundedCornerShape(4.dp),
                            color = DanteSurfaceAlt,
                            modifier = Modifier
                                .weight(1f)
                                .minimumInteractiveComponentSize()
                                .border(1.dp, DanteLine, RoundedCornerShape(4.dp))
                                .clickable { onOpenTool(tool) },
                        ) {
                            Text(
                                text = label,
                                style = MaterialTheme.typography.labelMedium,
                                color = DanteText,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis,
                                modifier = Modifier.padding(horizontal = 8.dp, vertical = 10.dp),
                            )
                        }
                    }
                }
            }
        }
    }
}

private data class DockItem(
    val label: String,
    val icon: ImageVector,
    val tool: EditorTool? = null,
    val onClick: () -> Unit,
)

private data class TransitionVisual(
    val alpha: Float = 1f,
    val flash: Float = 0f,
    val shiftFractionX: Float = 0f,
    val zoom: Float = 1f,
)

private fun audioTrackLauncherFallback(launch: (Array<String>) -> Unit) {
    launch(arrayOf("audio/*"))
}

private fun decodeDownsampledBitmap(
    context: android.content.Context,
    uriString: String,
    maxDimPx: Int,
): Bitmap? = runCatching {
    val uri = Uri.parse(uriString)
    val bounds = BitmapFactory.Options().apply { inJustDecodeBounds = true }
    context.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, bounds) }
    val w = bounds.outWidth
    val h = bounds.outHeight
    if (w <= 0 || h <= 0) return@runCatching null
    var sample = 1
    while ((w / sample) > maxDimPx || (h / sample) > maxDimPx) {
        sample *= 2
    }
    val decodeOpts = BitmapFactory.Options().apply {
        inSampleSize = sample
        inPreferredConfig = Bitmap.Config.ARGB_8888
    }
    context.contentResolver.openInputStream(uri)?.use { BitmapFactory.decodeStream(it, null, decodeOpts) }
}.getOrNull()

@Composable
private fun rememberColorRenderEffect(
    brightness: Float,
    contrast: Float,
    saturation: Float,
): RenderEffect? {
    if (Build.VERSION.SDK_INT < Build.VERSION_CODES.S) return null
    return remember(brightness, contrast, saturation) {
        val b = brightness.coerceIn(-1f, 1f)
        val c = contrast.coerceIn(0.5f, 1.8f)
        val s = saturation.coerceIn(0f, 2f)
        if (kotlin.math.abs(b) < 0.005f && kotlin.math.abs(c - 1f) < 0.005f && kotlin.math.abs(s - 1f) < 0.005f) {
            null
        } else {
            val satMatrix = android.graphics.ColorMatrix().apply { setSaturation(s) }
            val bOffset = b * 255f + (1f - c) * 128f
            val bcMatrix = android.graphics.ColorMatrix(
                floatArrayOf(
                    c, 0f, 0f, 0f, bOffset,
                    0f, c, 0f, 0f, bOffset,
                    0f, 0f, c, 0f, bOffset,
                    0f, 0f, 0f, 1f, 0f,
                )
            )
            bcMatrix.preConcat(satMatrix)
            android.graphics.RenderEffect.createColorFilterEffect(
                android.graphics.ColorMatrixColorFilter(bcMatrix)
            ).asComposeRenderEffect()
        }
    }
}

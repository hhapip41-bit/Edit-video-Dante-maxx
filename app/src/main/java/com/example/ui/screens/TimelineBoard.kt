package com.example.ui.screens

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.awaitEachGesture
import androidx.compose.foundation.gestures.awaitFirstDown
import androidx.compose.foundation.gestures.calculateZoom
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.horizontalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.offset
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Add
import androidx.compose.material.icons.rounded.GraphicEq
import androidx.compose.material.icons.rounded.Layers
import androidx.compose.material.icons.rounded.Lock
import androidx.compose.material.icons.rounded.LockOpen
import androidx.compose.material.icons.rounded.CenterFocusStrong
import androidx.compose.material.icons.rounded.SwapHoriz
import androidx.compose.material.icons.rounded.TextFields
import androidx.compose.material.icons.rounded.VolumeOff
import androidx.compose.material.icons.rounded.VolumeUp
import androidx.compose.material.icons.rounded.ZoomIn
import androidx.compose.material.icons.rounded.ZoomOut
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.VerticalDivider
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.testTag
import kotlinx.coroutines.launch
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.Path
import androidx.compose.ui.graphics.PathEffect
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.IntOffset
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import coil.compose.AsyncImage
import com.example.data.db.ClipEntity
import com.example.data.db.KeyframeEntity
import com.example.data.db.MarkerEntity
import com.example.data.db.MediaAssetEntity
import com.example.data.db.TrackEntity
import com.example.data.model.MediaKind
import com.example.data.model.TrackKind
import com.example.data.model.TransitionKind
import com.example.domain.TimelineEngine
import com.example.ui.theme.DanteBg
import com.example.ui.theme.DanteCyan
import com.example.ui.theme.DanteLine
import com.example.ui.theme.DanteMuted
import com.example.ui.theme.DanteOnCyan
import com.example.ui.theme.DanteSnapGreen
import com.example.ui.theme.DanteSurface
import com.example.ui.theme.DanteSurfaceAlt
import com.example.ui.theme.DanteText
import com.example.ui.theme.DanteWarning
import com.example.ui.theme.TrackAudio
import com.example.ui.theme.TrackAudioWave
import com.example.ui.theme.TrackImage
import com.example.ui.theme.TrackOverlay
import com.example.ui.theme.TrackSticker
import com.example.ui.theme.TrackText
import com.example.ui.theme.TrackVideo
import kotlin.math.roundToInt

private val GUTTER_WIDTH = 72.dp
private val TRACK_HEIGHT = 56.dp
private val RULER_HEIGHT = 28.dp

@Composable
fun TimelineBoard(
    tracks: List<TrackEntity>,
    clips: List<ClipEntity>,
    markers: List<MarkerEntity>,
    keyframes: List<KeyframeEntity>,
    mediaById: Map<String, MediaAssetEntity>,
    selectedClipId: String?,
    playheadUs: Long,
    durationUs: Long,
    snapping: Boolean,
    snapGuideUs: Long?,
    zoomPxPerSec: Float,
    waveformProvider: (String) -> List<Float>,
    onToggleSnap: () -> Unit,
    onZoomChange: (Float) -> Unit,
    onAddMedia: () -> Unit,
    onAddOverlay: () -> Unit,
    onAddFile: () -> Unit,
    onAddText: () -> Unit,
    onAddAudioTrack: () -> Unit,
    onToggleTrackMute: (String) -> Unit,
    onToggleTrackLock: (String) -> Unit,
    onSelectClip: (String?) -> Unit,
    onScrub: (Long) -> Unit,
    onScrubEnd: () -> Unit,
    onTrim: (clipId: String, isStartEdge: Boolean, newTimeUs: Long) -> Unit,
    onReorder: (clipId: String, newStartUs: Long) -> Unit,
    onUpdateSnapGuide: (Long?) -> Unit,
    onClickTransitionJoin: (clipId: String) -> Unit,
    onSeekKeyframe: (Long) -> Unit,
    onRetimeKeyframe: (keyframeId: String, newLocalUs: Long) -> Unit,
    modifier: Modifier = Modifier,
) {
    val density = LocalDensity.current
    val hScroll = rememberScrollState()
    val vScroll = rememberScrollState()
    val scope = rememberCoroutineScope()
    val safeDurationUs = maxOf(durationUs, 4_000_000L)
    val dpPerSec = zoomPxPerSec.dp
    val pxPerUs = with(density) { (dpPerSec.toPx()) / 1_000_000f }
    val timelineWidthDp = maxOf(340f, (safeDurationUs / 1_000_000f) * zoomPxPerSec + 120f).dp
    val currentZoom by rememberUpdatedState(zoomPxPerSec)
    val currentPxPerUs by rememberUpdatedState(pxPerUs)
    val currentPlayheadUs by rememberUpdatedState(playheadUs)

    fun applyZoomAnchored(targetZoomRaw: Float) {
        val prevZoom = currentZoom.coerceAtLeast(1f)
        val nextZoom = targetZoomRaw.coerceIn(16f, 320f)
        if (kotlin.math.abs(nextZoom - prevZoom) < 0.05f) return
        val prevPxPerUs = with(density) { prevZoom.dp.toPx() / 1_000_000f }
        val nextPxPerUs = with(density) { nextZoom.dp.toPx() / 1_000_000f }
        val playheadViewportX = currentPlayheadUs * prevPxPerUs - hScroll.value
        val desiredScroll = (currentPlayheadUs * nextPxPerUs - playheadViewportX).roundToInt().coerceAtLeast(0)
        onZoomChange(nextZoom)
        scope.launch {
            hScroll.scrollTo(desiredScroll)
        }
    }

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(DanteSurface),
    ) {
        // Crisp Concat-style Timeline Toolbar
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(DanteSurfaceAlt)
                .padding(horizontal = 8.dp, vertical = 2.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(6.dp),
        ) {
            Row(
                modifier = Modifier
                    .weight(1f)
                    .horizontalScroll(rememberScrollState()),
                verticalAlignment = Alignment.CenterVertically,
                horizontalArrangement = Arrangement.spacedBy(6.dp),
            ) {
                TimelineActionChip(
                    label = "Media",
                    icon = Icons.Rounded.Add,
                    highlighted = true,
                    onClick = onAddMedia,
                )
                TimelineActionChip(
                    label = "Overlay",
                    icon = Icons.Rounded.Layers,
                    onClick = onAddOverlay,
                )
                TimelineActionChip(
                    label = "Audio+",
                    icon = Icons.Rounded.GraphicEq,
                    onClick = onAddAudioTrack,
                )
                TimelineActionChip(
                    label = "File",
                    icon = Icons.Rounded.Add,
                    onClick = onAddFile,
                )
                TimelineActionChip(
                    label = "Teks",
                    icon = Icons.Rounded.TextFields,
                    onClick = onAddText,
                )
            }
            // Interactive Snap Toggle
            Surface(
                shape = RoundedCornerShape(4.dp),
                color = if (snapping) DanteCyan.copy(alpha = 0.16f) else DanteSurface,
                modifier = Modifier
                    .minimumInteractiveComponentSize()
                    .clip(RoundedCornerShape(4.dp))
                    .border(
                        1.dp,
                        if (snapping) DanteCyan else DanteLine,
                        RoundedCornerShape(4.dp),
                    )
                    .clickable(onClick = onToggleSnap),
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 8.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Icon(
                        Icons.Rounded.CenterFocusStrong,
                        contentDescription = "Snap magnetik",
                        tint = if (snapping) DanteCyan else DanteMuted,
                        modifier = Modifier.size(14.dp),
                    )
                    Text(
                        text = if (snapping) "SNAP" else "BEBAS",
                        style = MaterialTheme.typography.labelSmall,
                        color = if (snapping) DanteCyan else DanteMuted,
                        fontWeight = FontWeight.Bold,
                        fontSize = 10.sp,
                    )
                }
            }
        }
        HorizontalDivider(thickness = 1.dp, color = DanteLine)

        // Dedicated Timeline Zoom Bar (Zoom Out / Slider / Zoom In / Reset)
        Row(
            modifier = Modifier
                .fillMaxWidth()
                .background(Color(0xFF0E1117))
                .padding(horizontal = 4.dp),
            verticalAlignment = Alignment.CenterVertically,
        ) {
            IconButton(
                onClick = { applyZoomAnchored(zoomPxPerSec * 0.72f) },
                enabled = zoomPxPerSec > 16.5f,
                modifier = Modifier.testTag("timeline_zoom_out"),
            ) {
                Icon(
                    imageVector = Icons.Rounded.ZoomOut,
                    contentDescription = "Perkecil timeline",
                    tint = if (zoomPxPerSec > 16.5f) DanteText else DanteMuted.copy(alpha = 0.4f),
                    modifier = Modifier.size(18.dp),
                )
            }
            androidx.compose.material3.Slider(
                value = zoomPxPerSec.coerceIn(16f, 320f),
                onValueChange = { applyZoomAnchored(it) },
                valueRange = 16f..320f,
                colors = androidx.compose.material3.SliderDefaults.colors(
                    thumbColor = DanteCyan,
                    activeTrackColor = DanteCyan,
                    inactiveTrackColor = DanteLine,
                ),
                modifier = Modifier
                    .weight(1f)
                    .height(28.dp)
                    .testTag("timeline_zoom_slider"),
            )
            IconButton(
                onClick = { applyZoomAnchored(zoomPxPerSec * 1.38f) },
                enabled = zoomPxPerSec < 319f,
                modifier = Modifier.testTag("timeline_zoom_in"),
            ) {
                Icon(
                    imageVector = Icons.Rounded.ZoomIn,
                    contentDescription = "Perbesar timeline",
                    tint = if (zoomPxPerSec < 319f) DanteText else DanteMuted.copy(alpha = 0.4f),
                    modifier = Modifier.size(18.dp),
                )
            }
            Box(
                modifier = Modifier
                    .minimumInteractiveComponentSize()
                    .clip(RoundedCornerShape(6.dp))
                    .background(DanteCyan.copy(alpha = 0.14f))
                    .border(1.dp, DanteCyan.copy(alpha = 0.55f), RoundedCornerShape(6.dp))
                    .clickable { applyZoomAnchored(64f) }
                    .padding(horizontal = 8.dp, vertical = 4.dp)
                    .testTag("timeline_zoom_reset"),
                contentAlignment = Alignment.Center,
            ) {
                Text(
                    text = String.format(java.util.Locale.US, "%.1fx", zoomPxPerSec / 64f),
                    style = MaterialTheme.typography.labelSmall,
                    color = DanteCyan,
                    fontWeight = FontWeight.Bold,
                    fontSize = 10.sp,
                )
            }
        }
        HorizontalDivider(thickness = 1.dp, color = DanteLine)

        // Scrollable multi-track grid with conflict-free 2-finger pinch-to-zoom
        Box(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .pointerInput(Unit) {
                    awaitEachGesture {
                        awaitFirstDown(requireUnconsumed = false)
                        do {
                            val event = awaitPointerEvent()
                            val pressedCount = event.changes.count { it.pressed }
                            if (pressedCount >= 2) {
                                val zoomChange = event.calculateZoom()
                                if (kotlin.math.abs(zoomChange - 1f) > 0.01f) {
                                    applyZoomAnchored(currentZoom * zoomChange)
                                    event.changes.forEach { it.consume() }
                                }
                            }
                        } while (event.changes.any { it.pressed })
                    }
                }
                .verticalScroll(vScroll),
        ) {
            Row(modifier = Modifier.fillMaxWidth()) {
                // Sticky Track Header Gutter with hairline divider
                Column(
                    modifier = Modifier
                        .width(GUTTER_WIDTH)
                        .background(DanteSurfaceAlt),
                ) {
                    // Corner cell above track headers (tap to reset zoom to 1.0x)
                    Box(
                        modifier = Modifier
                            .fillMaxWidth()
                            .height(RULER_HEIGHT)
                            .background(Color(0xFF101216))
                            .clickable { applyZoomAnchored(64f) },
                        contentAlignment = Alignment.Center,
                    ) {
                        Text(
                            text = String.format(java.util.Locale.US, "%.1fx", zoomPxPerSec / 64f),
                            style = MaterialTheme.typography.labelSmall,
                            color = DanteCyan,
                            fontWeight = FontWeight.Bold,
                            fontSize = 10.sp,
                        )
                    }
                    HorizontalDivider(thickness = 1.dp, color = DanteLine)
                    tracks.sortedBy { it.sortIndex }.forEach { track ->
                        TrackGutterCell(
                            track = track,
                            onToggleMute = { onToggleTrackMute(track.id) },
                            onToggleLock = { onToggleTrackLock(track.id) },
                        )
                        HorizontalDivider(thickness = 1.dp, color = DanteLine)
                    }
                }
                VerticalDivider(thickness = 1.dp, color = DanteLine)

                // Horizontally Scrollable Ruler + Tracks Canvas
                Box(
                    modifier = Modifier
                        .weight(1f)
                        .horizontalScroll(hScroll),
                ) {
                    Column(
                        modifier = Modifier
                            .width(timelineWidthDp)
                            .padding(end = 48.dp, bottom = 12.dp),
                    ) {
                        // Crisp Time Ruler with major & minor tick marks
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(RULER_HEIGHT)
                                .background(Color(0xFF101216))
                                .pointerInput(Unit) {
                                    detectTapGestures { offset ->
                                        onScrub((offset.x / currentPxPerUs.coerceAtLeast(1e-6f)).toLong())
                                        onScrubEnd()
                                    }
                                }
                                .pointerInput(Unit) {
                                    detectDragGestures(
                                        onDragEnd = { onScrubEnd() },
                                        onDragCancel = { onScrubEnd() },
                                    ) { change, _ ->
                                        change.consume()
                                        onScrub((change.position.x / currentPxPerUs.coerceAtLeast(1e-6f)).toLong())
                                    }
                                },
                        ) {
                            val stepUs = when {
                                zoomPxPerSec >= 180f -> 500_000L
                                zoomPxPerSec >= 85f -> 1_000_000L
                                zoomPxPerSec >= 42f -> 2_000_000L
                                zoomPxPerSec >= 24f -> 5_000_000L
                                else -> 10_000_000L
                            }
                            Canvas(modifier = Modifier.fillMaxSize()) {
                                val majorStepPx = (stepUs / 1_000_000f) * zoomPxPerSec.dp.toPx()
                                if (majorStepPx > 6f) {
                                    val subTicks = when {
                                        stepUs == 500_000L -> 5
                                        stepUs == 5_000_000L -> 5
                                        majorStepPx > 50f -> 4
                                        else -> 2
                                    }
                                    val minorPx = majorStepPx / subTicks
                                    var x = 0f
                                    var idx = 0
                                    while (x <= size.width) {
                                        val isMajor = idx % subTicks == 0
                                        drawLine(
                                            color = if (isMajor) DanteMuted.copy(alpha = 0.65f) else DanteLine,
                                            start = Offset(x, size.height - if (isMajor) 10.dp.toPx() else 5.dp.toPx()),
                                            end = Offset(x, size.height),
                                            strokeWidth = if (isMajor) 1.5f else 1f,
                                        )
                                        x += minorPx
                                        idx++
                                    }
                                }
                            }
                            var t = 0L
                            while (t <= safeDurationUs) {
                                val xDp = ((t / 1_000_000f) * zoomPxPerSec).dp
                                val tickLabel = if (stepUs == 500_000L) {
                                    val secs = t / 1_000_000L
                                    val tenths = (t % 1_000_000L) / 100_000L
                                    String.format(java.util.Locale.US, "%d.%ds", secs, tenths)
                                } else {
                                    TimelineEngine.formatDurationShort(t)
                                }
                                Text(
                                    text = tickLabel,
                                    style = MaterialTheme.typography.labelSmall,
                                    color = DanteMuted,
                                    fontSize = 9.sp,
                                    modifier = Modifier.offset(x = xDp + 2.dp, y = 3.dp),
                                )
                                t += stepUs
                            }
                            markers.forEach { marker ->
                                val mx = ((marker.timeUs / 1_000_000f) * zoomPxPerSec).dp
                                Box(
                                    modifier = Modifier
                                        .offset(x = mx - 3.dp, y = 18.dp)
                                        .size(6.dp)
                                        .clip(CircleShape)
                                        .background(DanteWarning)
                                )
                            }
                        }
                        HorizontalDivider(thickness = 1.dp, color = DanteLine)

                        // Track Lanes
                        tracks.sortedBy { it.sortIndex }.forEach { track ->
                            val trackKind = TrackKind.fromName(track.kind)
                            val trackClips = clips.filter { it.trackId == track.id }.sortedBy { it.startUs }
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(TRACK_HEIGHT)
                                    .background(if (trackClips.isEmpty()) DanteBg.copy(alpha = 0.7f) else DanteSurface.copy(alpha = 0.92f))
                                    .pointerInput(track.id) {
                                        detectTapGestures { offset ->
                                            onSelectClip(null)
                                            onScrub((offset.x / currentPxPerUs.coerceAtLeast(1e-6f)).toLong())
                                            onScrubEnd()
                                        }
                                    },
                            ) {
                                trackClips.forEach { clip ->
                                    val asset = clip.mediaAssetId?.let { mediaById[it] }
                                    val isSelected = clip.id == selectedClipId
                                    val clipWidthDp = maxOf(34f, (clip.durationUs / 1_000_000f) * zoomPxPerSec).dp
                                    val clipLeftDp = ((clip.startUs / 1_000_000f) * zoomPxPerSec).dp
                                    val clipKeyframes = keyframes.filter { it.clipId == clip.id }

                                    ClipBlockItem(
                                        clip = clip,
                                        trackKind = trackKind,
                                        trackLocked = track.locked,
                                        asset = asset,
                                        selected = isSelected,
                                        widthDp = clipWidthDp.value,
                                        leftDp = clipLeftDp.value,
                                        pxPerUs = pxPerUs,
                                        waveformBars = asset?.let { waveformProvider(it.id) }.orEmpty(),
                                        keyframes = clipKeyframes,
                                        onSelect = { onSelectClip(clip.id) },
                                        onTrim = onTrim,
                                        onReorder = onReorder,
                                        onUpdateSnapGuide = onUpdateSnapGuide,
                                        onSeekKeyframe = onSeekKeyframe,
                                        onRetimeKeyframe = onRetimeKeyframe,
                                    )
                                }

                                // Interactive Transition Join Badges (replaces dead pointerEvents="none" ⋈!)
                                if (trackKind == TrackKind.VIDEO && trackClips.size > 1) {
                                    trackClips.dropLast(1).forEach { leftClip ->
                                        val joinX = (((leftClip.startUs + leftClip.durationUs) / 1_000_000f) * zoomPxPerSec).dp
                                        val hasTransition = TimelineEngine.parseStudio(leftClip).transitionKind != TransitionKind.NONE
                                        Box(
                                            modifier = Modifier
                                                .offset(x = joinX - 24.dp, y = 6.dp)
                                                .minimumInteractiveComponentSize()
                                                .size(28.dp)
                                                .clip(RoundedCornerShape(8.dp))
                                                .background(if (hasTransition) DanteCyan else DanteText)
                                                .border(1.dp, DanteSurface, RoundedCornerShape(8.dp))
                                                .clickable { onClickTransitionJoin(leftClip.id) },
                                            contentAlignment = Alignment.Center,
                                        ) {
                                            Icon(
                                                Icons.Rounded.SwapHoriz,
                                                contentDescription = "Ubah transisi antar klip",
                                                tint = DanteOnCyan,
                                                modifier = Modifier.size(16.dp),
                                            )
                                        }
                                    }
                                }
                            }
                            HorizontalDivider(thickness = 1.dp, color = DanteLine)
                        }
                    }

                    // Live Magnetic Snap Guide (visible during scrub, trim, AND reorder!)
                    if (snapGuideUs != null) {
                        val guideX = with(density) { ((snapGuideUs / 1_000_000f) * zoomPxPerSec).dp.toPx() }
                        Canvas(modifier = Modifier.matchParentSize()) {
                            drawLine(
                                color = DanteSnapGreen,
                                start = Offset(guideX, 0f),
                                end = Offset(guideX, size.height),
                                strokeWidth = 3f,
                                pathEffect = PathEffect.dashPathEffect(floatArrayOf(10f, 8f)),
                            )
                        }
                    }

                    // Crisp NLE Playhead Line + Inverted Pentagon Handle
                    val playheadX = ((playheadUs / 1_000_000f) * zoomPxPerSec).dp
                    Box(
                        modifier = Modifier
                            .offset(x = playheadX - 1.dp)
                            .width(1.5.dp)
                            .height(((tracks.size * 57) + 40).dp)
                            .background(DanteCyan),
                    )
                    Canvas(
                        modifier = Modifier
                            .offset(x = playheadX - 6.dp, y = 0.dp)
                            .size(width = 12.dp, height = 14.dp),
                    ) {
                        val path = Path().apply {
                            moveTo(0f, 0f)
                            lineTo(size.width, 0f)
                            lineTo(size.width, size.height * 0.58f)
                            lineTo(size.width / 2f, size.height)
                            lineTo(0f, size.height * 0.58f)
                            close()
                        }
                        drawPath(path, color = DanteCyan)
                    }
                }
            }
        }
    }
}

@Composable
private fun TimelineActionChip(
    label: String,
    icon: androidx.compose.ui.graphics.vector.ImageVector,
    highlighted: Boolean = false,
    onClick: () -> Unit,
) {
    Surface(
        shape = RoundedCornerShape(4.dp),
        color = if (highlighted) DanteCyan else DanteSurface,
        modifier = Modifier
            .minimumInteractiveComponentSize()
            .clip(RoundedCornerShape(4.dp))
            .border(1.dp, if (highlighted) DanteCyan else DanteLine, RoundedCornerShape(4.dp))
            .clickable(onClick = onClick),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 8.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Icon(
                icon,
                contentDescription = label,
                tint = if (highlighted) DanteOnCyan else DanteText,
                modifier = Modifier.size(14.dp),
            )
            Text(
                text = label,
                style = MaterialTheme.typography.labelMedium,
                color = if (highlighted) DanteOnCyan else DanteText,
                fontWeight = FontWeight.Bold,
            )
        }
    }
}

@Composable
private fun TrackGutterCell(
    track: TrackEntity,
    onToggleMute: () -> Unit,
    onToggleLock: () -> Unit,
) {
    val trackKind = TrackKind.fromName(track.kind)
    val badgeColor = when (trackKind) {
        TrackKind.VIDEO -> TrackVideo
        TrackKind.AUDIO -> TrackAudio
        TrackKind.TEXT -> TrackText
        TrackKind.STICKER -> TrackSticker
        TrackKind.OVERLAY -> TrackOverlay
    }
    val shortCode = when (trackKind) {
        TrackKind.VIDEO -> "V"
        TrackKind.AUDIO -> "A"
        TrackKind.TEXT -> "T"
        TrackKind.STICKER -> "S"
        TrackKind.OVERLAY -> "O"
    }
    val shortLabel = track.name.ifBlank { trackKind.labelId }
    Column(
        modifier = Modifier
            .width(GUTTER_WIDTH)
            .height(TRACK_HEIGHT)
            .background(DanteSurfaceAlt)
            .padding(horizontal = 4.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Box(
                modifier = Modifier
                    .clip(RoundedCornerShape(2.dp))
                    .background(badgeColor)
                    .padding(horizontal = 3.dp, vertical = 1.dp),
            ) {
                Text(
                    text = shortCode,
                    style = MaterialTheme.typography.labelSmall,
                    color = Color.White,
                    fontSize = 9.sp,
                    fontWeight = FontWeight.Bold,
                )
            }
            Text(
                text = shortLabel,
                style = MaterialTheme.typography.labelMedium,
                color = DanteText,
                fontSize = 10.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
        Row(horizontalArrangement = Arrangement.Center, verticalAlignment = Alignment.CenterVertically) {
            Box(
                modifier = Modifier
                    .minimumInteractiveComponentSize()
                    .size(28.dp)
                    .clickable(onClick = onToggleMute),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = if (track.muted) Icons.Rounded.VolumeOff else Icons.Rounded.VolumeUp,
                    contentDescription = if (track.muted) "Nyalakan audio trek" else "Bisukan trek",
                    tint = if (track.muted) DanteWarning else DanteMuted,
                    modifier = Modifier.size(16.dp),
                )
            }
            Box(
                modifier = Modifier
                    .minimumInteractiveComponentSize()
                    .size(28.dp)
                    .clickable(onClick = onToggleLock),
                contentAlignment = Alignment.Center,
            ) {
                Icon(
                    imageVector = if (track.locked) Icons.Rounded.Lock else Icons.Rounded.LockOpen,
                    contentDescription = if (track.locked) "Buka kunci trek" else "Kunci trek",
                    tint = if (track.locked) DanteCyan else DanteMuted,
                    modifier = Modifier.size(16.dp),
                )
            }
        }
    }
}

@Composable
private fun ClipBlockItem(
    clip: ClipEntity,
    trackKind: TrackKind,
    trackLocked: Boolean,
    asset: MediaAssetEntity?,
    selected: Boolean,
    widthDp: Float,
    leftDp: Float,
    pxPerUs: Float,
    waveformBars: List<Float>,
    keyframes: List<KeyframeEntity>,
    onSelect: () -> Unit,
    onTrim: (clipId: String, isStartEdge: Boolean, newTimeUs: Long) -> Unit,
    onReorder: (clipId: String, newStartUs: Long) -> Unit,
    onUpdateSnapGuide: (Long?) -> Unit,
    onSeekKeyframe: (Long) -> Unit,
    onRetimeKeyframe: (keyframeId: String, newLocalUs: Long) -> Unit,
) {
    val currentClip by rememberUpdatedState(clip)
    val currentPxPerUs by rememberUpdatedState(pxPerUs)
    var dragOffsetPx by remember { mutableFloatStateOf(0f) }

    val baseColor = when (trackKind) {
        TrackKind.VIDEO -> TrackVideo
        TrackKind.AUDIO -> TrackAudio
        TrackKind.TEXT -> TrackText
        TrackKind.STICKER -> TrackSticker
        TrackKind.OVERLAY -> TrackOverlay
    }
    val hasThumb = asset != null && MediaKind.fromName(asset.kind) != MediaKind.AUDIO
    val isShortClip = widthDp < 92f

    Box(
        modifier = Modifier
            .offset(x = leftDp.dp, y = 2.dp)
            .offset { IntOffset(dragOffsetPx.roundToInt(), 0) }
            .width(widthDp.dp)
            .height(TRACK_HEIGHT - 4.dp),
    ) {
        // Sharp NLE Clip Body with subtle top accent stripe
        Box(
            modifier = Modifier
                .fillMaxSize()
                .clip(RoundedCornerShape(4.dp))
                .background(baseColor)
                .border(
                    width = if (selected) 2.dp else 1.dp,
                    color = if (selected) DanteCyan else Color.Black.copy(alpha = 0.55f),
                    shape = RoundedCornerShape(4.dp),
                )
                .clickable(onClick = onSelect)
                .pointerInput(clip.id, trackLocked) {
                    if (trackLocked) return@pointerInput
                    detectDragGestures(
                        onDragEnd = {
                            val deltaUs = (dragOffsetPx / currentPxPerUs.coerceAtLeast(1e-6f)).toLong()
                            dragOffsetPx = 0f
                            onUpdateSnapGuide(null)
                            if (deltaUs != 0L) {
                                onReorder(currentClip.id, (currentClip.startUs + deltaUs).coerceAtLeast(0L))
                            }
                        },
                        onDragCancel = {
                            dragOffsetPx = 0f
                            onUpdateSnapGuide(null)
                        },
                    ) { change, dragAmount ->
                        change.consume()
                        dragOffsetPx += dragAmount.x
                        val tentative = (currentClip.startUs + (dragOffsetPx / currentPxPerUs.coerceAtLeast(1e-6f)).toLong()).coerceAtLeast(0L)
                        onUpdateSnapGuide(tentative)
                    }
                },
        ) {
            if (hasThumb && asset != null) {
                AsyncImage(
                    model = asset.uri,
                    contentDescription = clip.name,
                    contentScale = ContentScale.Crop,
                    modifier = Modifier.fillMaxSize(),
                )
                Box(modifier = Modifier.fillMaxSize().background(Color.Black.copy(alpha = 0.32f)))
            }
            if (trackKind == TrackKind.AUDIO && waveformBars.isNotEmpty()) {
                Canvas(
                    modifier = Modifier
                        .fillMaxSize()
                        .padding(horizontal = 4.dp, vertical = 10.dp),
                ) {
                    val gap = 2f
                    val barW = ((size.width - gap * waveformBars.size) / waveformBars.size).coerceAtLeast(2f)
                    waveformBars.forEachIndexed { idx, amp ->
                        val h = (size.height * amp).coerceAtLeast(4f)
                        drawRoundRect(
                            color = TrackAudioWave,
                            topLeft = Offset(idx * (barW + gap), (size.height - h) / 2f),
                            size = Size(barW, h),
                            cornerRadius = CornerRadius(2f, 2f),
                        )
                    }
                }
            }
            // Subtle top highlight stripe for NLE clip clarity
            Box(
                modifier = Modifier
                    .fillMaxWidth()
                    .height(2.dp)
                    .align(Alignment.TopCenter)
                    .background(Color.White.copy(alpha = if (selected) 0.65f else 0.25f)),
            )
            Text(
                text = "${clip.name} · ${TimelineEngine.formatDurationShort(clip.durationUs)}",
                style = MaterialTheme.typography.labelSmall,
                color = Color.White,
                fontSize = 10.sp,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier
                    .align(Alignment.BottomStart)
                    .padding(horizontal = if (selected) 12.dp else 6.dp, vertical = 4.dp),
            )
            // Keyframe diamonds with accessible touch area (zero stale closures!)
            keyframes.forEach { kf ->
                val ratio = (kf.localUs.toFloat() / maxOf(1L, clip.durationUs)).coerceIn(0f, 1f)
                val xDp = (widthDp * ratio).dp
                var kfDrag by remember { mutableFloatStateOf(0f) }
                Box(
                    modifier = Modifier
                        .offset(x = (xDp - 12.dp).coerceAtLeast(2.dp), y = 2.dp)
                        .offset { IntOffset(kfDrag.roundToInt(), 0) }
                        .minimumInteractiveComponentSize()
                        .size(22.dp)
                        .clickable { onSeekKeyframe(currentClip.startUs + kf.localUs) }
                        .pointerInput(kf.id) {
                            detectDragGestures(
                                onDragEnd = {
                                    val deltaUs = (kfDrag / currentPxPerUs.coerceAtLeast(1e-6f)).toLong()
                                    kfDrag = 0f
                                    onRetimeKeyframe(kf.id, kf.localUs + deltaUs)
                                },
                                onDragCancel = { kfDrag = 0f },
                            ) { change, amt ->
                                change.consume()
                                kfDrag += amt.x
                            }
                        },
                    contentAlignment = Alignment.Center,
                ) {
                    val kfColor = when (kf.property) {
                        "posX", "posY" -> DanteCyan
                        "rotation" -> Color(0xFFC084FC)
                        "opacity" -> Color.White
                        else -> DanteWarning
                    }
                    Box(
                        modifier = Modifier
                            .size(10.dp)
                            .clip(RoundedCornerShape(2.dp))
                            .background(kfColor)
                            .border(1.dp, Color.Black, RoundedCornerShape(2.dp)),
                    )
                }
            }
        }

        // Smart Non-Overlapping Trim Handles (shifts outward slightly on short clips!)
        if (selected && !trackLocked) {
            val outwardShift = if (isShortClip) 12.dp else 0.dp
            TrimEdgeHandle(
                isStart = true,
                modifier = Modifier.align(Alignment.CenterStart).offset(x = -outwardShift),
                onDragDelta = { dxPx, finished ->
                    val deltaUs = (dxPx / currentPxPerUs.coerceAtLeast(1e-6f)).toLong()
                    val newTime = (currentClip.startUs + deltaUs).coerceAtLeast(0L)
                    if (finished) {
                        onUpdateSnapGuide(null)
                        onTrim(currentClip.id, true, newTime)
                    } else {
                        onUpdateSnapGuide(newTime)
                    }
                },
            )
            TrimEdgeHandle(
                isStart = false,
                modifier = Modifier.align(Alignment.CenterEnd).offset(x = outwardShift),
                onDragDelta = { dxPx, finished ->
                    val deltaUs = (dxPx / currentPxPerUs.coerceAtLeast(1e-6f)).toLong()
                    val newEnd = (currentClip.startUs + currentClip.durationUs + deltaUs).coerceAtLeast(currentClip.startUs + TimelineEngine.MIN_CLIP_DURATION_US)
                    if (finished) {
                        onUpdateSnapGuide(null)
                        onTrim(currentClip.id, false, newEnd)
                    } else {
                        onUpdateSnapGuide(newEnd)
                    }
                },
            )
        }
    }
}

@Composable
private fun TrimEdgeHandle(
    isStart: Boolean,
    modifier: Modifier = Modifier,
    onDragDelta: (totalDeltaPx: Float, finished: Boolean) -> Unit,
) {
    var accumPx by remember { mutableFloatStateOf(0f) }
    val latestCallback by rememberUpdatedState(onDragDelta)

    Box(
        modifier = modifier
            .fillMaxHeight()
            .width(24.dp)
            .minimumInteractiveComponentSize()
            .pointerInput(isStart) {
                detectDragGestures(
                    onDragStart = { accumPx = 0f },
                    onDragEnd = {
                        latestCallback(accumPx, true)
                        accumPx = 0f
                    },
                    onDragCancel = {
                        accumPx = 0f
                        latestCallback(0f, true)
                    },
                ) { change, amt ->
                    change.consume()
                    accumPx += amt.x
                    latestCallback(accumPx, false)
                }
            },
        contentAlignment = if (isStart) Alignment.CenterStart else Alignment.CenterEnd,
    ) {
        Box(
            modifier = Modifier
                .width(10.dp)
                .fillMaxHeight()
                .clip(
                    RoundedCornerShape(
                        topStart = if (isStart) 6.dp else 0.dp,
                        bottomStart = if (isStart) 6.dp else 0.dp,
                        topEnd = if (isStart) 0.dp else 6.dp,
                        bottomEnd = if (isStart) 0.dp else 6.dp,
                    )
                )
                .background(Color.White),
            contentAlignment = Alignment.Center,
        ) {
            Box(
                modifier = Modifier
                    .width(2.dp)
                    .height(18.dp)
                    .background(DanteOnCyan),
            )
        }
    }
}

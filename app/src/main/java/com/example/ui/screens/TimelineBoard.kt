package com.example.ui.screens

import androidx.compose.foundation.Canvas
import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.clickable
import androidx.compose.foundation.gestures.detectDragGestures
import androidx.compose.foundation.gestures.detectTapGestures
import androidx.compose.foundation.gestures.detectTransformGestures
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
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.minimumInteractiveComponentSize
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableFloatStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberUpdatedState
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.geometry.CornerRadius
import androidx.compose.ui.geometry.Offset
import androidx.compose.ui.geometry.Size
import androidx.compose.ui.graphics.Color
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

private val GUTTER_WIDTH = 68.dp
private val TRACK_HEIGHT = 60.dp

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
    val safeDurationUs = maxOf(durationUs, 4_000_000L)
    val dpPerSec = zoomPxPerSec.dp
    val pxPerUs = with(density) { (dpPerSec.toPx()) / 1_000_000f }
    val timelineWidthDp = maxOf(340f, (safeDurationUs / 1_000_000f) * zoomPxPerSec + 120f).dp
    val currentZoom by rememberUpdatedState(zoomPxPerSec)
    val currentPxPerUs by rememberUpdatedState(pxPerUs)

    Column(
        modifier = modifier
            .fillMaxSize()
            .background(DanteSurface)
            .pointerInput(Unit) {
                detectTransformGestures { _, _, zoom, _ ->
                    if (zoom != 1f) {
                        onZoomChange(currentZoom * zoom)
                    }
                }
            },
    ) {
        // Control Row: interactive Snap toggle + quick add chips (all >=48dp touch area!)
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
            // Interactive Snap Toggle (fixes Dante-cut static non-clickable "Snap aktif" text!)
            Surface(
                shape = RoundedCornerShape(999.dp),
                color = if (snapping) DanteCyan.copy(alpha = 0.2f) else DanteSurface,
                modifier = Modifier
                    .minimumInteractiveComponentSize()
                    .clip(RoundedCornerShape(999.dp))
                    .border(
                        1.dp,
                        if (snapping) DanteCyan else DanteLine,
                        RoundedCornerShape(999.dp),
                    )
                    .clickable(onClick = onToggleSnap),
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
                    verticalAlignment = Alignment.CenterVertically,
                    horizontalArrangement = Arrangement.spacedBy(4.dp),
                ) {
                    Icon(
                        Icons.Rounded.CenterFocusStrong,
                        contentDescription = "Snap magnetik",
                        tint = if (snapping) DanteCyan else DanteMuted,
                        modifier = Modifier.size(15.dp),
                    )
                    Text(
                        text = if (snapping) "Snap" else "Bebas",
                        style = MaterialTheme.typography.labelMedium,
                        color = if (snapping) DanteCyan else DanteMuted,
                    )
                }
            }
        }

        // Scrollable multi-track grid
        Box(
            modifier = Modifier
                .weight(1f)
                .fillMaxWidth()
                .verticalScroll(vScroll),
        ) {
            Row(modifier = Modifier.fillMaxWidth()) {
                // Sticky Track Header Gutter
                Column(
                    modifier = Modifier
                        .width(GUTTER_WIDTH)
                        .padding(top = 28.dp),
                    verticalArrangement = Arrangement.spacedBy(6.dp),
                ) {
                    tracks.sortedBy { it.sortIndex }.forEach { track ->
                        TrackGutterCell(
                            track = track,
                            onToggleMute = { onToggleTrackMute(track.id) },
                            onToggleLock = { onToggleTrackLock(track.id) },
                        )
                    }
                }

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
                        verticalArrangement = Arrangement.spacedBy(6.dp),
                    ) {
                        // Time Ruler (tap or drag to scrub!)
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .height(28.dp)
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
                            val stepUs = if (safeDurationUs > 30_000_000L) 5_000_000L else 1_000_000L
                            var t = 0L
                            while (t <= safeDurationUs) {
                                val xDp = ((t / 1_000_000f) * zoomPxPerSec).dp
                                Text(
                                    text = TimelineEngine.formatDurationShort(t),
                                    style = MaterialTheme.typography.labelSmall,
                                    color = DanteMuted,
                                    fontSize = 10.sp,
                                    modifier = Modifier.offset(x = xDp, y = 4.dp),
                                )
                                t += stepUs
                            }
                            markers.forEach { marker ->
                                val mx = ((marker.timeUs / 1_000_000f) * zoomPxPerSec).dp
                                Box(
                                    modifier = Modifier
                                        .offset(x = mx, y = 18.dp)
                                        .size(6.dp)
                                        .clip(CircleShape)
                                        .background(DanteWarning)
                                )
                            }
                        }

                        // Track Lanes
                        tracks.sortedBy { it.sortIndex }.forEach { track ->
                            val trackKind = TrackKind.fromName(track.kind)
                            val trackClips = clips.filter { it.trackId == track.id }.sortedBy { it.startUs }
                            Box(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .height(TRACK_HEIGHT)
                                    .clip(RoundedCornerShape(8.dp))
                                    .background(DanteSurfaceAlt.copy(alpha = if (trackClips.isEmpty()) 0.45f else 0.9f))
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

                    // White Playhead Line
                    val playheadX = ((playheadUs / 1_000_000f) * zoomPxPerSec).dp
                    Box(
                        modifier = Modifier
                            .offset(x = playheadX - 1.dp)
                            .width(2.dp)
                            .height(((tracks.size * 66) + 40).dp)
                            .background(Color.White),
                    )
                    Box(
                        modifier = Modifier
                            .offset(x = playheadX - 6.dp, y = 0.dp)
                            .size(12.dp)
                            .clip(RoundedCornerShape(3.dp))
                            .background(Color.White),
                    )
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
        shape = RoundedCornerShape(10.dp),
        color = if (highlighted) DanteCyan else DanteSurface,
        modifier = Modifier
            .minimumInteractiveComponentSize()
            .clip(RoundedCornerShape(10.dp))
            .border(1.dp, if (highlighted) DanteCyan else DanteLine, RoundedCornerShape(10.dp))
            .clickable(onClick = onClick),
    ) {
        Row(
            modifier = Modifier.padding(horizontal = 10.dp, vertical = 6.dp),
            verticalAlignment = Alignment.CenterVertically,
            horizontalArrangement = Arrangement.spacedBy(4.dp),
        ) {
            Icon(
                icon,
                contentDescription = label,
                tint = if (highlighted) DanteOnCyan else DanteText,
                modifier = Modifier.size(15.dp),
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
    val shortLabel = track.name.ifBlank { TrackKind.fromName(track.kind).labelId }
    Column(
        modifier = Modifier
            .width(GUTTER_WIDTH)
            .height(TRACK_HEIGHT)
            .clip(RoundedCornerShape(8.dp))
            .background(DanteSurfaceAlt)
            .padding(horizontal = 2.dp),
        horizontalAlignment = Alignment.CenterHorizontally,
        verticalArrangement = Arrangement.Center,
    ) {
        Text(
            text = shortLabel,
            style = MaterialTheme.typography.labelMedium,
            color = DanteText,
            fontSize = 10.sp,
            maxLines = 1,
            overflow = TextOverflow.Ellipsis,
        )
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
        // Clip Body
        Box(
            modifier = Modifier
                .fillMaxSize()
                .clip(RoundedCornerShape(8.dp))
                .background(baseColor)
                .border(
                    width = if (selected) 2.dp else 1.dp,
                    color = if (selected) Color.White else baseColor.copy(alpha = 0.7f),
                    shape = RoundedCornerShape(8.dp),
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
            Text(
                text = "${clip.name} · ${TimelineEngine.formatDurationShort(clip.durationUs)}",
                style = MaterialTheme.typography.labelMedium,
                color = Color.White,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
                modifier = Modifier
                    .align(Alignment.BottomStart)
                    .padding(horizontal = if (selected) 14.dp else 6.dp, vertical = 4.dp),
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

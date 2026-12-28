package com.example.domain

import com.example.data.db.ClipEntity
import com.example.data.db.KeyframeEntity
import com.example.data.db.MarkerEntity
import com.example.data.db.TrackEntity
import com.example.data.model.StudioParams
import com.example.data.model.TrackKind
import java.util.Locale
import java.util.UUID
import kotlin.math.abs
import kotlin.math.roundToLong

data class SnapResult(
    val timeUs: Long,
    val snapped: Boolean,
    val guideTimeUs: Long?,
)

object TimelineEngine {
    const val MIN_CLIP_DURATION_US = 250_000L
    const val DEFAULT_SNAP_THRESHOLD_US = 140_000L

    fun sequenceDurationUs(clips: List<ClipEntity>): Long =
        clips.maxOfOrNull { it.startUs + it.durationUs } ?: 0L

    fun activeVideoClip(
        tracks: List<TrackEntity>,
        clips: List<ClipEntity>,
        playheadUs: Long,
    ): ClipEntity? {
        val videoTrackIds = tracks
            .filter { TrackKind.fromName(it.kind) == TrackKind.VIDEO && !it.hidden }
            .sortedBy { it.sortIndex }
            .map { it.id }
            .toSet()
        val duration = sequenceDurationUs(clips)
        return clips
            .filter { it.trackId in videoTrackIds }
            .firstOrNull { containsPlayhead(it, playheadUs, duration) }
    }

    /**
     * Fixes the PreviewStage bug where activeClipIds.size == 0 showed ALL text layers simultaneously.
     */
    fun activeClipsForKind(
        tracks: List<TrackEntity>,
        clips: List<ClipEntity>,
        kind: TrackKind,
        playheadUs: Long,
    ): List<ClipEntity> {
        val trackIds = tracks
            .filter { TrackKind.fromName(it.kind) == kind && !it.hidden }
            .map { it.id }
            .toSet()
        if (trackIds.isEmpty()) return emptyList()
        val duration = sequenceDurationUs(clips)
        return clips.filter { it.trackId in trackIds && containsPlayhead(it, playheadUs, duration) }
    }

    fun containsPlayhead(clip: ClipEntity, playheadUs: Long, totalDurationUs: Long): Boolean {
        val endUs = clip.startUs + clip.durationUs
        return if (endUs >= totalDurationUs && totalDurationUs > 0L) {
            playheadUs in clip.startUs..endUs
        } else {
            playheadUs >= clip.startUs && playheadUs < endUs
        }
    }

    fun sourceTimeUs(clip: ClipEntity, playheadUs: Long): Long {
        val localUs = (playheadUs - clip.startUs).coerceAtLeast(0L)
        val scaled = (localUs * clip.speed.coerceIn(0.25f, 8f)).roundToLong()
        val maxEnd = if (clip.outUs > clip.inUs) clip.outUs else clip.inUs + (clip.durationUs * clip.speed).roundToLong()
        return (clip.inUs + scaled).coerceIn(clip.inUs, maxEnd.coerceAtLeast(clip.inUs))
    }

    fun playheadFromSource(clip: ClipEntity, sourcePosUs: Long): Long {
        val relSource = (sourcePosUs - clip.inUs).coerceAtLeast(0L)
        val speed = clip.speed.coerceIn(0.25f, 8f)
        val localUs = (relSource / speed).roundToLong()
        return (clip.startUs + localUs).coerceIn(clip.startUs, clip.startUs + clip.durationUs)
    }

    fun magneticSnap(
        clips: List<ClipEntity>,
        markers: List<MarkerEntity>,
        rawTimeUs: Long,
        enabled: Boolean,
        thresholdUs: Long = DEFAULT_SNAP_THRESHOLD_US,
        excludeClipId: String? = null,
    ): SnapResult {
        val clamped = rawTimeUs.coerceAtLeast(0L)
        if (!enabled) return SnapResult(clamped, snapped = false, guideTimeUs = null)
        val targets = mutableListOf(0L)
        for (clip in clips) {
            if (clip.id == excludeClipId) continue
            targets.add(clip.startUs)
            targets.add(clip.startUs + clip.durationUs)
        }
        for (marker in markers) targets.add(marker.timeUs)

        var bestTarget: Long? = null
        var bestDist = thresholdUs + 1L
        for (t in targets) {
            val d = abs(t - clamped)
            if (d <= thresholdUs && d < bestDist) {
                bestDist = d
                bestTarget = t
            }
        }
        return if (bestTarget != null) {
            SnapResult(bestTarget, snapped = true, guideTimeUs = bestTarget)
        } else {
            SnapResult(clamped, snapped = false, guideTimeUs = null)
        }
    }

    fun splitClip(clips: List<ClipEntity>, clipId: String, splitAtUs: Long): List<ClipEntity> {
        val target = clips.firstOrNull { it.id == clipId } ?: return clips
        if (splitAtUs <= target.startUs + MIN_CLIP_DURATION_US ||
            splitAtUs >= target.startUs + target.durationUs - MIN_CLIP_DURATION_US
        ) {
            return clips
        }
        val firstDur = splitAtUs - target.startUs
        val secondDur = target.durationUs - firstDur
        val splitSourceDelta = (firstDur * target.speed.coerceIn(0.25f, 8f)).roundToLong()
        val splitSourceUs = target.inUs + splitSourceDelta

        val left = target.copy(
            durationUs = firstDur,
            outUs = splitSourceUs,
        )
        val right = target.copy(
            id = UUID.randomUUID().toString(),
            startUs = splitAtUs,
            durationUs = secondDur,
            inUs = splitSourceUs,
            outUs = if (target.outUs > splitSourceUs) target.outUs else splitSourceUs + (secondDur * target.speed).roundToLong(),
        )
        return clips.flatMap { if (it.id == clipId) listOf(left, right) else listOf(it) }
            .sortedBy { it.startUs }
    }

    fun trimClip(
        clips: List<ClipEntity>,
        clipId: String,
        isStartEdge: Boolean,
        newTimeUs: Long,
        sourceDurationUs: Long?,
    ): List<ClipEntity> {
        val target = clips.firstOrNull { it.id == clipId } ?: return clips
        val speed = target.speed.coerceIn(0.25f, 8f)
        val endUs = target.startUs + target.durationUs
        val updated = if (isStartEdge) {
            val safeStart = newTimeUs.coerceIn(0L, endUs - MIN_CLIP_DURATION_US)
            val deltaTimeline = safeStart - target.startUs
            val deltaSource = (deltaTimeline * speed).roundToLong()
            val newIn = (target.inUs + deltaSource).coerceAtLeast(0L)
            val actualStart = target.startUs + ((newIn - target.inUs) / speed).roundToLong()
            target.copy(
                startUs = actualStart.coerceIn(0L, endUs - MIN_CLIP_DURATION_US),
                durationUs = (endUs - actualStart).coerceAtLeast(MIN_CLIP_DURATION_US),
                inUs = newIn,
            )
        } else {
            val safeEnd = newTimeUs.coerceAtLeast(target.startUs + MIN_CLIP_DURATION_US)
            var nextDur = (safeEnd - target.startUs).coerceAtLeast(MIN_CLIP_DURATION_US)
            var nextOut = target.inUs + (nextDur * speed).roundToLong()
            if (sourceDurationUs != null && sourceDurationUs > 0L && nextOut > sourceDurationUs) {
                nextOut = sourceDurationUs
                nextDur = ((nextOut - target.inUs) / speed).roundToLong().coerceAtLeast(MIN_CLIP_DURATION_US)
            }
            target.copy(durationUs = nextDur, outUs = nextOut)
        }
        return clips.map { if (it.id == clipId) updated else it }
    }

    fun deleteClipRipple(clips: List<ClipEntity>, clipId: String, ripple: Boolean = true): List<ClipEntity> {
        val target = clips.firstOrNull { it.id == clipId } ?: return clips
        val remaining = clips.filterNot { it.id == clipId }
        if (!ripple) return remaining
        val gap = target.durationUs
        val cutoff = target.startUs + target.durationUs
        return remaining.map { clip ->
            if (clip.trackId == target.trackId && clip.startUs >= cutoff) {
                clip.copy(startUs = (clip.startUs - gap).coerceAtLeast(0L))
            } else {
                clip
            }
        }
    }

    fun duplicateClip(clips: List<ClipEntity>, clipId: String): List<ClipEntity> {
        val target = clips.firstOrNull { it.id == clipId } ?: return clips
        val copy = target.copy(
            id = UUID.randomUUID().toString(),
            startUs = target.startUs + target.durationUs,
        )
        return (clips.map { clip ->
            if (clip.trackId == target.trackId && clip.startUs >= target.startUs + target.durationUs) {
                clip.copy(startUs = clip.startUs + target.durationUs)
            } else clip
        } + copy).sortedBy { it.startUs }
    }

    fun reorderClipOnTrack(clips: List<ClipEntity>, clipId: String, newStartUs: Long): List<ClipEntity> {
        val target = clips.firstOrNull { it.id == clipId } ?: return clips
        val safeStart = newStartUs.coerceAtLeast(0L)
        return clips.map { if (it.id == clipId) it.copy(startUs = safeStart) else it }
            .sortedBy { it.startUs }
    }

    fun compactTrackSequential(clips: List<ClipEntity>, trackId: String): List<ClipEntity> {
        val trackClips = clips.filter { it.trackId == trackId }.sortedBy { it.startUs }
        var cursor = 0L
        val mapped = trackClips.associate { clip ->
            val updated = clip.copy(startUs = cursor)
            cursor += clip.durationUs
            clip.id to updated
        }
        return clips.map { mapped[it.id] ?: it }
    }

    fun evaluateKeyframeProperty(
        keyframes: List<KeyframeEntity>,
        clipId: String,
        property: String,
        localUs: Long,
        fallback: Float,
    ): Float {
        val pts = keyframes
            .filter { it.clipId == clipId && it.property == property }
            .sortedBy { it.localUs }
        if (pts.isEmpty()) return fallback
        if (localUs <= pts.first().localUs) return pts.first().value
        if (localUs >= pts.last().localUs) return pts.last().value
        for (i in 0 until pts.size - 1) {
            val a = pts[i]
            val b = pts[i + 1]
            if (localUs in a.localUs..b.localUs) {
                val span = (b.localUs - a.localUs).coerceAtLeast(1L).toFloat()
                val t = ((localUs - a.localUs).toFloat() / span).coerceIn(0f, 1f)
                return a.value + (b.value - a.value) * t
            }
        }
        return fallback
    }

    fun speedCurveInterpolate(points: List<Float>, t: Float): Float {
        if (points.isEmpty()) return 1f
        if (points.size == 1) return points.first()
        val scaled = t.coerceIn(0f, 1f) * (points.size - 1)
        val i = scaled.toInt().coerceIn(0, points.size - 2)
        val frac = scaled - i
        return points[i] + (points[i + 1] - points[i]) * frac
    }

    fun effectiveSpeed(clip: ClipEntity, studio: StudioParams, localUs: Long): Float {
        if (!studio.speedCurveEnabled || studio.speedPoints.size < 2) {
            return clip.speed.coerceIn(0.25f, 4f)
        }
        val progress = (localUs.toFloat() / clip.durationUs.coerceAtLeast(1L).toFloat()).coerceIn(0f, 1f)
        return speedCurveInterpolate(studio.speedPoints, progress).coerceIn(0.25f, 4f)
    }

    fun averageSpeed(points: List<Float>, fallback: Float = 1f): Float {
        if (points.size < 2) return fallback.coerceIn(0.25f, 4f)
        val samples = 24
        var sum = 0f
        for (i in 0 until samples) {
            sum += speedCurveInterpolate(points, i.toFloat() / (samples - 1).toFloat()).coerceIn(0.25f, 4f)
        }
        return (sum / samples).coerceIn(0.25f, 4f)
    }

    fun formatTimecode(timeUs: Long): String {
        val totalMs = (timeUs / 1_000L).coerceAtLeast(0L)
        val mins = totalMs / 60_000L
        val secs = (totalMs % 60_000L) / 1_000L
        val tenths = (totalMs % 1_000L) / 100L
        return String.format(Locale.US, "%02d:%02d.%d", mins, secs, tenths)
    }

    fun formatDurationShort(timeUs: Long): String {
        val totalSec = (timeUs / 1_000_000L).coerceAtLeast(0L)
        val mins = totalSec / 60L
        val secs = totalSec % 60L
        return String.format(Locale.US, "%d:%02d", mins, secs)
    }

    fun estimateExportBytes(durationUs: Long, videoBitrateBps: Int, audioBitrateBps: Int = 192_000): Long {
        val secs = (durationUs.coerceAtLeast(1_000_000L)) / 1_000_000.0
        return (((videoBitrateBps + audioBitrateBps) / 8.0) * secs * 1.12).toLong()
    }

    fun formatFileSize(bytes: Long): String {
        if (bytes < 1024L) return "$bytes B"
        val kb = bytes / 1024.0
        if (kb < 1024.0) return String.format(Locale.US, "%.0f KB", kb)
        val mb = kb / 1024.0
        if (mb < 1024.0) return String.format(Locale.US, "%.1f MB", mb)
        return String.format(Locale.US, "%.2f GB", mb / 1024.0)
    }

    fun parseStudio(clip: ClipEntity): StudioParams = StudioParams.fromJsonSafe(clip.studioJson)
}

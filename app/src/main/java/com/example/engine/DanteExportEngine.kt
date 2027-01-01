package com.example.engine

import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.media.MediaCodecInfo
import android.media.MediaCodecList
import android.media.MediaExtractor
import android.media.MediaFormat
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.provider.MediaStore
import android.text.Layout
import android.text.StaticLayout
import android.text.TextPaint
import androidx.media3.common.C
import androidx.media3.common.Effect
import androidx.media3.common.MediaItem
import androidx.media3.common.MimeTypes
import androidx.media3.common.audio.AudioProcessor
import androidx.media3.common.audio.SonicAudioProcessor
import androidx.media3.common.audio.SpeedProvider
import androidx.media3.common.util.Size
import androidx.media3.common.util.UnstableApi
import androidx.media3.effect.AlphaScale
import androidx.media3.effect.BitmapOverlay
import androidx.media3.effect.Brightness
import androidx.media3.effect.Contrast
import androidx.media3.effect.HslAdjustment
import androidx.media3.effect.OverlayEffect
import androidx.media3.effect.OverlaySettings
import androidx.media3.effect.Presentation
import androidx.media3.effect.ScaleAndRotateTransformation
import androidx.media3.effect.TextureOverlay
import androidx.media3.effect.VideoCompositorSettings
import androidx.media3.transformer.Composition
import androidx.media3.transformer.DefaultEncoderFactory
import androidx.media3.transformer.EditedMediaItem
import androidx.media3.transformer.EditedMediaItemSequence
import androidx.media3.transformer.Effects
import androidx.media3.transformer.ExportException
import androidx.media3.transformer.ExportResult
import androidx.media3.transformer.ProgressHolder
import androidx.media3.transformer.Transformer
import androidx.media3.transformer.VideoEncoderSettings
import com.example.data.db.ClipEntity
import com.example.data.db.KeyframeEntity
import com.example.data.db.MediaAssetEntity
import com.example.data.db.TrackEntity
import com.example.data.model.AudioFxPreset
import com.example.data.model.ExportSpeedMode
import com.example.data.model.ExportVideoCodec
import com.example.data.model.MediaKind
import com.example.data.model.StudioParams
import com.example.data.model.TextAnimationKind
import com.example.data.model.TrackKind
import com.example.data.model.TransitionKind
import com.example.data.model.evaluateTextAnimation
import com.example.data.model.safeParseColorInt
import com.example.domain.TimelineEngine
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import java.io.File
import java.io.FileInputStream
import java.util.Locale
import java.util.UUID
import java.util.concurrent.Executors
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.pow
import kotlin.math.roundToLong

sealed class ExportState {
    data object Idle : ExportState()
    data class Running(
        val jobId: String,
        val progress: Float,
        val statusText: String,
        val speedHint: String = "",
    ) : ExportState()
    data class Completed(
        val jobId: String,
        val outputPath: String,
        val galleryUri: String?,
        val elapsedSec: Float = 0f,
        val usedTransmux: Boolean = false,
        val note: String = "",
    ) : ExportState()
    data class Cancelled(val jobId: String) : ExportState()
    data class Failed(val jobId: String, val error: String) : ExportState()
}

data class ExportRequestSpec(
    val jobId: String = UUID.randomUUID().toString(),
    val projectName: String,
    val width: Int,
    val height: Int,
    val fps: Int,
    val videoBitrateBps: Int,
    val codec: ExportVideoCodec = ExportVideoCodec.H264,
    val speedMode: ExportSpeedMode = ExportSpeedMode.TURBO,
    val tracks: List<TrackEntity>,
    val clips: List<ClipEntity>,
    val keyframes: List<KeyframeEntity> = emptyList(),
    val mediaById: Map<String, MediaAssetEntity>,
    val trimAudioToVideo: Boolean = true,
    val outputFile: File,
)

private data class BuiltOverlayTrack(
    val inputId: Int,
    val clips: List<ClipEntity>,
)

private data class BuiltCompositionResult(
    val composition: Composition,
    val canTransmux: Boolean,
    val totalDurationUs: Long,
)

/**
 * Multi-layer, Chroma-Key, Keyframe, Speed-Ramp & Hardware-Turbo Media3 Transformer export engine.
 * - Real Picture-in-Picture compositing for video & photo overlay tracks via VideoCompositorSettings.
 * - OpenGL ES 2.0 Chroma Key with spill suppression + alpha-preserving transitions.
 * - Multi-property keyframes (scale, opacity, rotation, posX, posY).
 * - Multi-point speed ramp via piecewise SpeedProvider.
 * - Turbo hardware encoder scheduling, trim optimization, smart transmux fast-path & live ETA telemetry.
 */
@UnstableApi
object DanteExportEngine {
    private val mainHandler = Handler(Looper.getMainLooper())
    private val ioExecutor = Executors.newSingleThreadExecutor()
    private val _state = MutableStateFlow<ExportState>(ExportState.Idle)
    val state: StateFlow<ExportState> = _state

    private var activeTransformer: Transformer? = null
    private var activeJobId: String? = null
    private var activeOutputFile: File? = null
    private var pollRunnable: Runnable? = null
    private var exportStartElapsedMs: Long = 0L
    private var exportGeneration: Long = 0L
    private val overlayBitmaps = mutableListOf<Bitmap>()

    fun isHevcEncoderAvailable(): Boolean = runCatching {
        MediaCodecList(MediaCodecList.REGULAR_CODECS).codecInfos.any { info ->
            info.isEncoder && info.supportedTypes.any { it.equals(MimeTypes.VIDEO_H265, ignoreCase = true) }
        }
    }.getOrDefault(false)

    fun startExport(context: Context, spec: ExportRequestSpec) {
        if (_state.value is ExportState.Running) return
        val appContext = context.applicationContext
        activeJobId = spec.jobId
        activeOutputFile = spec.outputFile
        exportStartElapsedMs = SystemClock.elapsedRealtime()
        spec.outputFile.parentFile?.mkdirs()
        if (spec.outputFile.exists()) spec.outputFile.delete()

        _state.value = ExportState.Running(
            jobId = spec.jobId,
            progress = 0f,
            statusText = "Menyiapkan komposisi (${spec.speedMode.labelId})…",
        )

        launchAttempt(appContext, spec, attempt = 0, targetWidth = spec.width, targetHeight = spec.height)
    }

    private fun launchAttempt(
        appContext: Context,
        spec: ExportRequestSpec,
        attempt: Int,
        targetWidth: Int,
        targetHeight: Int,
    ) {
        mainHandler.post {
            try {
                exportGeneration++
                recycleOverlayBitmaps()
                if (spec.outputFile.exists()) spec.outputFile.delete()

                val isCompat = attempt >= 1
                val isStepDown = attempt >= 2
                val selectedMime = if (!isCompat && spec.codec == ExportVideoCodec.HEVC && isHevcEncoderAvailable()) {
                    MimeTypes.VIDEO_H265
                } else {
                    MimeTypes.VIDEO_H264
                }
                val isHevc = selectedMime.equals(MimeTypes.VIDEO_H265, ignoreCase = true)
                val effectiveFps = if (isStepDown) spec.fps.coerceAtMost(30) else spec.fps.coerceIn(24, 60)
                val effectiveBitrate = effectiveBitrateBps(
                    width = targetWidth,
                    height = targetHeight,
                    fps = effectiveFps,
                    requestedBitrateBps = spec.videoBitrateBps,
                    isHevc = isHevc,
                )
                val effectiveSpec = spec.copy(
                    width = targetWidth,
                    height = targetHeight,
                    fps = effectiveFps,
                    codec = if (isHevc) ExportVideoCodec.HEVC else ExportVideoCodec.H264,
                    speedMode = if (isCompat) ExportSpeedMode.SEIMBANG else spec.speedMode,
                    videoBitrateBps = effectiveBitrate,
                )

                val built = buildComposition(
                    context = appContext,
                    spec = effectiveSpec,
                    allowTransmux = !isCompat,
                    compatFallback = isCompat,
                )
                // Always provide explicit VideoEncoderSettings (including bitrate) on every attempt
                // so MediaCodec never drops to a blurry 1-2 Mbps default bitrate.
                val encoderFactory = DefaultEncoderFactory.Builder(appContext)
                    .setRequestedVideoEncoderSettings(buildVideoEncoderSettings(effectiveSpec))
                    .setEnableFallback(true)
                    .build()

                val completionNote = if (isStepDown) {
                    val shortSide = minOf(targetWidth, targetHeight)
                    "Perangkat membatasi resolusi encoder; hasil disimpan di ${shortSide}p."
                } else {
                    ""
                }

                val transformerBuilder = Transformer.Builder(appContext)
                    .setVideoMimeType(selectedMime)
                    .setAudioMimeType(MimeTypes.AUDIO_AAC)
                    .setEncoderFactory(encoderFactory)
                    .addListener(object : Transformer.Listener {
                        override fun onCompleted(composition: Composition, exportResult: ExportResult) {
                            stopPolling()
                            activeTransformer = null
                            activeOutputFile = null
                            activeJobId = null
                            recycleOverlayBitmaps()
                            val elapsedSec = ((SystemClock.elapsedRealtime() - exportStartElapsedMs) / 1000f).coerceAtLeast(0.1f)
                            _state.value = ExportState.Running(spec.jobId, 0.99f, "Menyimpan ke galeri…")
                            ioExecutor.execute {
                                val galleryUri = publishToGallery(appContext, spec.outputFile, spec.projectName)
                                if (galleryUri != null) {
                                    runCatching { spec.outputFile.delete() }
                                }
                                mainHandler.post {
                                    _state.value = ExportState.Completed(
                                        jobId = spec.jobId,
                                        outputPath = spec.outputFile.absolutePath,
                                        galleryUri = galleryUri,
                                        elapsedSec = elapsedSec,
                                        usedTransmux = built.canTransmux,
                                        note = completionNote,
                                    )
                                }
                            }
                        }

                        override fun onError(
                            composition: Composition,
                            exportResult: ExportResult,
                            exportException: ExportException,
                        ) {
                            stopPolling()
                            activeTransformer = null
                            runCatching { if (spec.outputFile.exists()) spec.outputFile.delete() }
                            val isFatalIo = exportException.errorCode == ExportException.ERROR_CODE_IO_FILE_NOT_FOUND ||
                                exportException.errorCode == ExportException.ERROR_CODE_IO_NO_PERMISSION
                            val canRetry = activeJobId == spec.jobId && !isFatalIo && attempt < 2
                            if (canRetry) {
                                val nextAttempt = attempt + 1
                                val (retryW, retryH) = if (nextAttempt == 1) {
                                    // Keep full user resolution first when switching to H.264 compatibility mode.
                                    spec.width to spec.height
                                } else {
                                    clampFallbackResolution(targetWidth, targetHeight)
                                }
                                val retryHint = if (nextAttempt == 1) {
                                    "Mencoba mode kompatibilitas H.264 (resolusi tetap)…"
                                } else {
                                    "Menurunkan resolusi ke ${minOf(retryW, retryH)}p agar kompatibel…"
                                }
                                _state.value = ExportState.Running(
                                    jobId = spec.jobId,
                                    progress = 0.02f,
                                    statusText = retryHint,
                                    speedHint = if (nextAttempt == 1) "Fallback H.264" else "Fallback resolusi",
                                )
                                recycleOverlayBitmaps()
                                launchAttempt(
                                    appContext = appContext,
                                    spec = spec,
                                    attempt = nextAttempt,
                                    targetWidth = retryW,
                                    targetHeight = retryH,
                                )
                                return
                            }
                            activeOutputFile = null
                            activeJobId = null
                            recycleOverlayBitmaps()
                            _state.value = ExportState.Failed(
                                jobId = spec.jobId,
                                error = formatExportError(exportException),
                            )
                        }
                    })

                val transformer = transformerBuilder.build()
                activeTransformer = transformer
                transformer.start(built.composition, spec.outputFile.absolutePath)
                startPolling(
                    appContext = appContext,
                    transformer = transformer,
                    jobId = spec.jobId,
                    totalDurationUs = built.totalDurationUs,
                    modeLabel = when {
                        isStepDown -> "Kompatibel ${minOf(targetWidth, targetHeight)}p"
                        isCompat -> "Kompatibel H.264"
                        built.canTransmux -> "Transmux Kilat"
                        else -> effectiveSpec.speedMode.labelId
                    },
                )
            } catch (e: Exception) {
                stopPolling()
                activeTransformer = null
                runCatching { if (spec.outputFile.exists()) spec.outputFile.delete() }
                val canRetry = activeJobId == spec.jobId &&
                    e !is IllegalStateException &&
                    attempt < 2
                if (canRetry) {
                    val nextAttempt = attempt + 1
                    val (retryW, retryH) = if (nextAttempt == 1) {
                        spec.width to spec.height
                    } else {
                        clampFallbackResolution(targetWidth, targetHeight)
                    }
                    _state.value = ExportState.Running(
                        jobId = spec.jobId,
                        progress = 0.02f,
                        statusText = if (nextAttempt == 1) {
                            "Mencoba mode kompatibilitas H.264 (resolusi tetap)…"
                        } else {
                            "Menurunkan resolusi ke ${minOf(retryW, retryH)}p agar kompatibel…"
                        },
                        speedHint = if (nextAttempt == 1) "Fallback H.264" else "Fallback resolusi",
                    )
                    recycleOverlayBitmaps()
                    launchAttempt(
                        appContext = appContext,
                        spec = spec,
                        attempt = nextAttempt,
                        targetWidth = retryW,
                        targetHeight = retryH,
                    )
                    return@post
                }
                activeOutputFile = null
                activeJobId = null
                recycleOverlayBitmaps()
                _state.value = ExportState.Failed(
                    jobId = spec.jobId,
                    error = e.cause?.message ?: e.message ?: "Tidak dapat memulai ekspor video.",
                )
            }
        }
    }

    private fun effectiveBitrateBps(
        width: Int,
        height: Int,
        fps: Int,
        requestedBitrateBps: Int,
        isHevc: Boolean,
    ): Int {
        val shortSide = minOf(width.coerceAtLeast(360), height.coerceAtLeast(360))
        val isHighFps = fps >= 50
        val h264Floor = when {
            shortSide >= 1800 -> if (isHighFps) 36_000_000 else 26_000_000
            shortSide >= 1000 -> if (isHighFps) 15_000_000 else 10_000_000
            shortSide >= 700 -> if (isHighFps) 8_500_000 else 6_500_000
            else -> 4_000_000
        }
        val floor = if (isHevc) (h264Floor * 0.78f).toInt() else h264Floor
        return maxOf(requestedBitrateBps, floor).coerceIn(2_500_000, 60_000_000)
    }

    private fun clampFallbackResolution(w: Int, h: Int): Pair<Int, Int> {
        val shortSide = minOf(w, h)
        if (shortSide <= 720) return ((w / 2) * 2).coerceAtLeast(360) to ((h / 2) * 2).coerceAtLeast(360)
        val targetShort = if (shortSide > 1080) 1080 else 720
        val ratio = w.toFloat() / h.coerceAtLeast(1).toFloat()
        return if (w >= h) {
            val nh = targetShort
            val nw = ((nh * ratio).toInt() / 2) * 2
            nw.coerceAtLeast(360) to nh
        } else {
            val nw = targetShort
            val nh = ((nw / ratio).toInt() / 2) * 2
            nw to nh.coerceAtLeast(360)
        }
    }

    private fun formatExportError(e: ExportException): String {
        val detail = e.cause?.message?.takeIf { it.isNotBlank() } ?: e.message?.takeIf { it.isNotBlank() }
        val codeLabel = when (e.errorCode) {
            ExportException.ERROR_CODE_IO_FILE_NOT_FOUND,
            ExportException.ERROR_CODE_IO_UNSPECIFIED,
            ExportException.ERROR_CODE_IO_NO_PERMISSION -> "File media tidak dapat dibaca. Pilih ulang klip dari galeri/file."
            ExportException.ERROR_CODE_DECODING_FAILED,
            ExportException.ERROR_CODE_DECODING_FORMAT_UNSUPPORTED -> "Format video sumber tidak didukung decoder perangkat."
            ExportException.ERROR_CODE_ENCODING_FAILED,
            ExportException.ERROR_CODE_ENCODING_FORMAT_UNSUPPORTED -> "Encoder perangkat menolak resolusi/codec ini. Coba 720p atau H.264."
            ExportException.ERROR_CODE_MUXING_FAILED -> "Gagal menyusun file MP4 akhir."
            else -> "Ekspor gagal dijalankan."
        }
        return if (detail != null) "$codeLabel (${e.errorCodeName}: $detail)" else "$codeLabel (${e.errorCodeName})"
    }

    fun cancelExport() {
        val jobId = activeJobId ?: return
        activeJobId = null
        mainHandler.post {
            val gen = exportGeneration
            stopPolling()
            runCatching { activeTransformer?.cancel() }
            activeTransformer = null
            activeOutputFile?.let { f -> runCatching { if (f.exists()) f.delete() } }
            activeOutputFile = null
            _state.value = ExportState.Cancelled(jobId)
            // Delay recycle slightly so Transformer GL threads finish shutting down first.
            mainHandler.postDelayed({
                if (exportGeneration == gen) recycleOverlayBitmaps()
            }, 600L)
        }
    }

    fun resetState() {
        if (_state.value !is ExportState.Running) {
            _state.value = ExportState.Idle
        }
    }

    private fun buildVideoEncoderSettings(spec: ExportRequestSpec): VideoEncoderSettings {
        val isHevc = spec.codec == ExportVideoCodec.HEVC && isHevcEncoderAvailable()
        val bitrate = effectiveBitrateBps(spec.width, spec.height, spec.fps, spec.videoBitrateBps, isHevc)
        return VideoEncoderSettings.Builder()
            .setBitrate(bitrate)
            .setiFrameIntervalSeconds(
                when (spec.speedMode) {
                    ExportSpeedMode.TURBO -> 1.5f
                    ExportSpeedMode.SEIMBANG -> 1.0f
                    ExportSpeedMode.TERBAIK -> 1.0f
                }
            )
            .build()
    }

    private fun startPolling(
        appContext: Context,
        transformer: Transformer,
        jobId: String,
        totalDurationUs: Long,
        modeLabel: String,
    ) {
        stopPolling()
        val holder = ProgressHolder()
        var lastNotifiedPercent = -1
        val runnable = object : Runnable {
            override fun run() {
                val res = transformer.getProgress(holder)
                if (res == Transformer.PROGRESS_STATE_AVAILABLE) {
                    val p = (holder.progress / 100f).coerceIn(0f, 1f)
                    val percent = (p * 100).toInt().coerceIn(0, 100)
                    val elapsedSec = ((SystemClock.elapsedRealtime() - exportStartElapsedMs) / 1000f).coerceAtLeast(0.2f)
                    val speedHint = if (p > 0.03f && totalDurationUs > 0L) {
                        val renderedVideoSec = (totalDurationUs / 1_000_000f) * p
                        val ratio = (renderedVideoSec / elapsedSec).coerceIn(0.1f, 99f)
                        val etaSec = ((elapsedSec / p) - elapsedSec).coerceIn(0f, 3600f).toInt()
                        String.format(Locale.US, "%s • %.1fx • sisa ~%ddtk", modeLabel, ratio, etaSec)
                    } else {
                        modeLabel
                    }
                    val statusText = "Mengekspor video… $percent%"
                    _state.value = ExportState.Running(jobId, p, statusText, speedHint)
                    if (percent != lastNotifiedPercent) {
                        lastNotifiedPercent = percent
                        DanteExportService.notifyProgress(appContext, percent, "$statusText ($modeLabel)")
                    }
                }
                if (activeTransformer === transformer) {
                    mainHandler.postDelayed(this, 250L)
                }
            }
        }
        pollRunnable = runnable
        mainHandler.postDelayed(runnable, 200L)
    }

    private fun stopPolling() {
        pollRunnable?.let { mainHandler.removeCallbacks(it) }
        pollRunnable = null
    }

    private fun recycleOverlayBitmaps() {
        overlayBitmaps.forEach { bmp ->
            runCatching { if (!bmp.isRecycled) bmp.recycle() }
        }
        overlayBitmaps.clear()
    }

    private fun buildComposition(
        context: Context,
        spec: ExportRequestSpec,
        allowTransmux: Boolean = true,
        compatFallback: Boolean = false,
    ): BuiltCompositionResult {
        val sequences = mutableListOf<EditedMediaItemSequence>()
        val overlayTrackMeta = mutableMapOf<Int, BuiltOverlayTrack>()
        val sourceInfoCache = mutableMapOf<String, SourceMediaInfo?>()
        val getSourceInfo: (String) -> SourceMediaInfo? = { uri ->
            sourceInfoCache.getOrPut(uri) { inspectSourceMedia(context, uri) }
        }
        val visibleTracks = spec.tracks.filter { !it.hidden }.sortedBy { it.sortIndex }

        // 1. Primary video track sequence (inputId = 0)
        val primaryVideoTrack = visibleTracks.firstOrNull { track ->
            val kind = TrackKind.fromName(track.kind)
            kind == TrackKind.VIDEO && spec.clips.any { it.trackId == track.id && it.mediaAssetId != null }
        } ?: visibleTracks.firstOrNull { track ->
            TrackKind.fromName(track.kind) == TrackKind.OVERLAY &&
                spec.clips.any { it.trackId == track.id && it.mediaAssetId != null }
        }

        var maxVideoEndUs: Long? = null
        var anyVideoEffectsApplied = false
        var anyAudioEffectsApplied = false
        var anySequenceNeedsForceAudio = false
        var anySequenceHasAudioAndMultipleItems = false
        var primaryClipCount = 0

        if (primaryVideoTrack != null) {
            val built = buildSequenceForTrack(
                track = primaryVideoTrack,
                spec = spec,
                audioOnly = false,
                isOverlayTrack = false,
                maxDurationUs = null,
                getSourceInfo = getSourceInfo,
            )
            if (built != null) {
                sequences += built.sequence
                maxVideoEndUs = built.endUs
                anyVideoEffectsApplied = built.hasVideoEffects
                anyAudioEffectsApplied = built.hasAudioEffects
                primaryClipCount = built.clipCount
                if (built.needsForceAudioTrack) anySequenceNeedsForceAudio = true
                if (built.hasAnyAudioItem && (built.clipCount > 1 || built.hasLeadingGap)) {
                    anySequenceHasAudioAndMultipleItems = true
                }
            }
        }

        // 2. Real Picture-in-Picture video & photo overlay sequences (inputId = 1..N)
        val pipTracks = visibleTracks.filter { track ->
            track.id != primaryVideoTrack?.id &&
                TrackKind.fromName(track.kind) == TrackKind.OVERLAY &&
                spec.clips.any { it.trackId == track.id && it.mediaAssetId != null }
        }
        for (track in pipTracks) {
            val built = buildSequenceForTrack(
                track = track,
                spec = spec,
                audioOnly = false,
                isOverlayTrack = true,
                maxDurationUs = maxVideoEndUs,
                getSourceInfo = getSourceInfo,
            )
            if (built != null) {
                val inputId = sequences.size
                sequences += built.sequence
                overlayTrackMeta[inputId] = BuiltOverlayTrack(inputId, built.usedClips)
                anyVideoEffectsApplied = true
                if (built.hasAudioEffects) anyAudioEffectsApplied = true
                if (built.needsForceAudioTrack) anySequenceNeedsForceAudio = true
                if (built.hasAnyAudioItem && (built.clipCount > 1 || built.hasLeadingGap)) {
                    anySequenceHasAudioAndMultipleItems = true
                }
            }
        }

        // 3. ALL unmuted audio tracks (BGM, SFX, voice-over)
        val audioClampUs = if (spec.trimAudioToVideo) maxVideoEndUs else null
        for (track in visibleTracks) {
            if (TrackKind.fromName(track.kind) == TrackKind.AUDIO && !track.muted) {
                val built = buildSequenceForTrack(
                    track = track,
                    spec = spec,
                    audioOnly = true,
                    isOverlayTrack = false,
                    maxDurationUs = audioClampUs,
                    getSourceInfo = getSourceInfo,
                )
                if (built != null) {
                    sequences += built.sequence
                    anyAudioEffectsApplied = true
                    if (built.needsForceAudioTrack) anySequenceNeedsForceAudio = true
                    if (built.hasAnyAudioItem && (built.clipCount > 1 || built.hasLeadingGap)) {
                        anySequenceHasAudioAndMultipleItems = true
                    }
                }
            }
        }

        if (sequences.isEmpty()) {
            throw IllegalStateException("Tambahkan minimal satu klip video atau gambar sebelum ekspor.")
        }

        val overlayEffect = buildOverlayEffect(spec)
        val hasTextOrStickerOverlays = overlayEffect != null

        // Smart Transmux detection: only for SDR 8-bit, unclipped, unrotated, matching codec & AAC audio, and no effects/overlays
        val soleClip = if (primaryVideoTrack != null && primaryClipCount == 1 && sequences.size == 1 && !hasTextOrStickerOverlays) {
            spec.clips.firstOrNull { it.trackId == primaryVideoTrack.id && it.mediaAssetId != null }
        } else {
            null
        }
        val soleVideoAsset = soleClip?.mediaAssetId?.let { spec.mediaById[it] }
        val selectedMime = if (spec.codec == ExportVideoCodec.HEVC && isHevcEncoderAvailable()) {
            MimeTypes.VIDEO_H265
        } else {
            MimeTypes.VIDEO_H264
        }
        val soleClipUnclipped = soleClip != null && soleClip.inUs <= 10_000L &&
            (soleVideoAsset == null || soleVideoAsset.durationUs <= 0L || soleClip.durationUs + 100_000L >= soleVideoAsset.durationUs)
        val sourceInfo = soleVideoAsset?.let { getSourceInfo(it.uri) }
        val sourceW = if (sourceInfo != null && sourceInfo.width > 0) sourceInfo.width else (soleVideoAsset?.width ?: 0)
        val sourceH = if (sourceInfo != null && sourceInfo.height > 0) sourceInfo.height else (soleVideoAsset?.height ?: 0)
        val sourceMatchesCanvas = allowTransmux &&
            soleVideoAsset != null &&
            soleClipUnclipped &&
            MediaKind.fromName(soleVideoAsset.kind) == MediaKind.VIDEO &&
            sourceInfo != null &&
            !sourceInfo.isHdr &&
            sourceInfo.rotationDegrees == 0 &&
            sourceInfo.videoMime.equals(selectedMime, ignoreCase = true) &&
            sourceW > 0 && sourceH > 0 &&
            abs(sourceW - spec.width) <= 16 &&
            abs(sourceH - spec.height) <= 16
        val canTransmuxVideo = sourceMatchesCanvas && !anyVideoEffectsApplied && spec.speedMode == ExportSpeedMode.TURBO
        val canTransmuxAudio = canTransmuxVideo && !anyAudioEffectsApplied &&
            (sourceInfo?.audioMime == null || sourceInfo.audioMime.equals(MimeTypes.AUDIO_AAC, ignoreCase = true))

        val compositionEffects = mutableListOf<Effect>()
        if (!canTransmuxVideo) {
            val safeW = ((spec.width.coerceAtLeast(360)) / 2) * 2
            val safeH = ((spec.height.coerceAtLeast(360)) / 2) * 2
            compositionEffects += Presentation.createForWidthAndHeight(
                safeW,
                safeH,
                Presentation.LAYOUT_SCALE_TO_FIT,
            )
            // Omit FrameDropEffect so VFR phone recordings do not suffer dropped/choppy frames.
            if (overlayEffect != null) compositionEffects += overlayEffect
        }

        val shouldForceAudioTrack = !canTransmuxVideo && !canTransmuxAudio &&
            (anySequenceNeedsForceAudio || (compatFallback && anySequenceHasAudioAndMultipleItems))
        val builder = Composition.Builder(sequences)
            .setTransmuxVideo(canTransmuxVideo)
            .setTransmuxAudio(canTransmuxAudio)
            .experimentalSetForceAudioTrack(shouldForceAudioTrack)

        if (!canTransmuxVideo) {
            builder.setEffects(Effects(emptyList(), compositionEffects))
            // Tone-map 10-bit HDR (HLG/HDR10) clips cleanly to SDR to avoid washed-out or corrupted colors.
            builder.setHdrMode(
                if (compatFallback) {
                    Composition.HDR_MODE_TONE_MAP_HDR_TO_SDR_USING_MEDIACODEC
                } else {
                    Composition.HDR_MODE_TONE_MAP_HDR_TO_SDR_USING_OPEN_GL
                }
            )
        }

        if (overlayTrackMeta.isNotEmpty()) {
            builder.setVideoCompositorSettings(
                buildVideoCompositorSettings(
                    outW = spec.width.coerceAtLeast(360),
                    outH = spec.height.coerceAtLeast(360),
                    overlayTracks = overlayTrackMeta,
                    keyframes = spec.keyframes,
                )
            )
        }

        val totalDurationUs = maxVideoEndUs ?: TimelineEngine.sequenceDurationUs(spec.clips)
        return BuiltCompositionResult(
            composition = builder.build(),
            canTransmux = canTransmuxVideo,
            totalDurationUs = totalDurationUs,
        )
    }

    private fun buildVideoCompositorSettings(
        outW: Int,
        outH: Int,
        overlayTracks: Map<Int, BuiltOverlayTrack>,
        keyframes: List<KeyframeEntity>,
    ): VideoCompositorSettings {
        val defaultOverlay = OverlaySettings.Builder().build()
        val hiddenOverlay = OverlaySettings.Builder().setAlphaScale(0f).build()

        return object : VideoCompositorSettings {
            override fun getOutputSize(inputSizes: List<Size>): Size = Size(outW, outH)

            override fun getOverlaySettings(inputId: Int, presentationTimeUs: Long): OverlaySettings {
                val trackMeta = overlayTracks[inputId] ?: return defaultOverlay
                val clip = trackMeta.clips.firstOrNull {
                    presentationTimeUs >= it.startUs && presentationTimeUs <= (it.startUs + it.durationUs)
                } ?: return hiddenOverlay

                val studio = StudioParams.fromJsonSafe(clip.studioJson)
                val localUs = (presentationTimeUs - clip.startUs).coerceIn(0L, clip.durationUs)
                val posX = TimelineEngine.evaluateKeyframeProperty(keyframes, clip.id, "posX", localUs, studio.posX)
                val posY = TimelineEngine.evaluateKeyframeProperty(keyframes, clip.id, "posY", localUs, studio.posY)
                val scale = TimelineEngine.evaluateKeyframeProperty(keyframes, clip.id, "scale", localUs, studio.scaleX)
                val rot = TimelineEngine.evaluateKeyframeProperty(keyframes, clip.id, "rotation", localUs, studio.rotation)
                val alpha = TimelineEngine.evaluateKeyframeProperty(keyframes, clip.id, "opacity", localUs, clip.opacity)
                val magX = scale.coerceIn(0.05f, 4f)
                val magY = (scale * (studio.scaleY / studio.scaleX.coerceAtLeast(0.1f))).coerceIn(0.05f, 4f)
                val sx = magX * if (studio.flipH) -1f else 1f
                val sy = magY * if (studio.flipV) -1f else 1f

                return OverlaySettings.Builder()
                    .setBackgroundFrameAnchor(posX.coerceIn(0f, 1f) * 2f - 1f, 1f - posY.coerceIn(0f, 1f) * 2f)
                    .setScale(sx, sy)
                    .setRotationDegrees(rot)
                    .setAlphaScale(alpha.coerceIn(0f, 1f))
                    .build()
            }
        }
    }

    private data class BuiltSequence(
        val sequence: EditedMediaItemSequence,
        val endUs: Long,
        val clipCount: Int,
        val usedClips: List<ClipEntity>,
        val hasVideoEffects: Boolean,
        val hasAudioEffects: Boolean,
        val hasAnyAudioItem: Boolean,
        val hasLeadingGap: Boolean,
        val needsForceAudioTrack: Boolean,
    )

    private fun buildSequenceForTrack(
        track: TrackEntity,
        spec: ExportRequestSpec,
        audioOnly: Boolean,
        isOverlayTrack: Boolean,
        maxDurationUs: Long?,
        getSourceInfo: (String) -> SourceMediaInfo?,
    ): BuiltSequence? {
        val trackClips = spec.clips
            .filter { it.trackId == track.id && it.mediaAssetId != null }
            .sortedBy { it.startUs }
        if (trackClips.isEmpty()) return null

        val builder = EditedMediaItemSequence.Builder()
        var cursorUs = 0L
        val usedClips = mutableListOf<ClipEntity>()
        var hasVideoEffects = false
        var hasAudioEffects = false
        var hasAnyAudioItem = false
        var hasItemWithoutAudio = false
        var hasLeadingGap = false
        var prevOutTransitionKind = TransitionKind.NONE
        var prevOutTransitionDurationUs = 450_000L

        for (clip in trackClips) {
            val asset = spec.mediaById[clip.mediaAssetId] ?: continue
            if (asset.uri.isBlank()) continue
            val startUs = clip.startUs.coerceAtLeast(0L)
            if (maxDurationUs != null && startUs >= maxDurationUs) break
            val endUs = startUs + clip.durationUs

            val overlapUs = (cursorUs - startUs).coerceAtLeast(0L)
            if (endUs <= cursorUs) continue
            val rawEffectiveDurationUs = (clip.durationUs - overlapUs).coerceAtLeast(50_000L)
            val clampedEndUs = if (maxDurationUs != null) {
                minOf(maxOf(cursorUs, startUs) + rawEffectiveDurationUs, maxDurationUs)
            } else {
                maxOf(cursorUs, startUs) + rawEffectiveDurationUs
            }
            val effectiveDurationUs = (clampedEndUs - maxOf(cursorUs, startUs)).coerceAtLeast(50_000L)
            val studio = StudioParams.fromJsonSafe(clip.studioJson)
            val avgSpeed = if (studio.speedCurveEnabled && studio.speedPoints.size >= 2) {
                TimelineEngine.averageSpeed(studio.speedPoints, clip.speed)
            } else {
                clip.speed.coerceIn(0.25f, 4f)
            }
            val effectiveInUs = clip.inUs + (overlapUs * avgSpeed).roundToLong()

            if (startUs > cursorUs) {
                if (usedClips.isEmpty()) hasLeadingGap = true
                hasItemWithoutAudio = true
                builder.addGap(startUs - cursorUs)
            }

            val mediaKind = MediaKind.fromName(asset.kind)
            val assetMaxUs = asset.durationUs.takeIf { it > 0L }
            val safeEffectiveInUs = if (assetMaxUs != null && mediaKind != MediaKind.IMAGE) {
                effectiveInUs.coerceIn(0L, (assetMaxUs - 50_000L).coerceAtLeast(0L))
            } else {
                effectiveInUs.coerceAtLeast(0L)
            }
            val calculatedEndSourceUs = safeEffectiveInUs + (effectiveDurationUs * avgSpeed).roundToLong()
            val rawEndSourceUs = if (clip.outUs > safeEffectiveInUs) {
                minOf(clip.outUs, calculatedEndSourceUs)
            } else {
                calculatedEndSourceUs
            }
            val finalEndSourceUs = (if (assetMaxUs != null && mediaKind != MediaKind.IMAGE) {
                minOf(rawEndSourceUs, assetMaxUs)
            } else {
                rawEndSourceUs
            }).coerceAtLeast(safeEffectiveInUs + 50_000L)

            val needsClipping = mediaKind != MediaKind.IMAGE && (
                safeEffectiveInUs > 10_000L ||
                    (assetMaxUs != null && finalEndSourceUs + 50_000L < assetMaxUs)
                )
            val mediaItem = MediaItem.Builder()
                .setUri(Uri.parse(asset.uri))
                .apply {
                    if (needsClipping) {
                        setClippingConfiguration(
                            MediaItem.ClippingConfiguration.Builder()
                                .setStartPositionUs(safeEffectiveInUs)
                                .setEndPositionUs(finalEndSourceUs)
                                .build()
                        )
                    }
                }
                .build()

            val inKind = if (isOverlayTrack) TransitionKind.NONE else prevOutTransitionKind
            val inDur = prevOutTransitionDurationUs
            val outKind = if (isOverlayTrack) TransitionKind.NONE else studio.transitionKind
            val outDur = studio.transitionDurationUs
            prevOutTransitionKind = studio.transitionKind
            prevOutTransitionDurationUs = outDur

            val scaleKfs = if (!audioOnly && !isOverlayTrack) {
                extractKeyframes(spec.keyframes, clip.id, "scale", overlapUs)
            } else emptyList()
            val opacityKfs = if (!audioOnly && !isOverlayTrack) {
                extractKeyframes(spec.keyframes, clip.id, "opacity", overlapUs)
            } else emptyList()
            val rotationKfs = if (!audioOnly && !isOverlayTrack) {
                extractKeyframes(spec.keyframes, clip.id, "rotation", overlapUs)
            } else emptyList()

            val removeAudio = track.muted || clip.volume <= 0.001f || mediaKind == MediaKind.IMAGE
            val audioProcessors = mutableListOf<AudioProcessor>()
            val needsEqOrFade = abs(clip.volume - 1f) > 0.01f ||
                studio.gainDb != 0f ||
                studio.audioFx != AudioFxPreset.NORMAL ||
                studio.eqBandsDb.any { it != 0f } ||
                studio.fadeInUs > 0L ||
                studio.fadeOutUs > 0L
            if (!removeAudio && needsEqOrFade) {
                hasAudioEffects = true
                audioProcessors += DanteEqualizerAudioProcessor().apply {
                    volumeScale = clip.volume.coerceIn(0f, 1f)
                    gainDb = studio.gainDb
                    audioFx = studio.audioFx
                    setBandsDb(studio.eqBandsDb.toFloatArray())
                    fadeInUs = studio.fadeInUs
                    fadeOutUs = studio.fadeOutUs
                    clipDurationUs = (effectiveDurationUs * avgSpeed).roundToLong()
                }
            }
            if (!removeAudio && abs(studio.pitchSemitones) > 0.05f) {
                hasAudioEffects = true
                val pitchRatio = 2.0.pow((studio.pitchSemitones / 12f).toDouble()).toFloat().coerceIn(0.5f, 2f)
                audioProcessors += SonicAudioProcessor().apply {
                    setPitch(pitchRatio)
                }
            }

            val videoEffects = mutableListOf<Effect>()
            if (!audioOnly) {
                if (abs(studio.brightness) > 0.005f) {
                    hasVideoEffects = true
                    videoEffects += Brightness(studio.brightness.coerceIn(-1f, 1f))
                }
                if (abs(studio.contrast - 1f) > 0.005f) {
                    hasVideoEffects = true
                    videoEffects += Contrast((studio.contrast - 1f).coerceIn(-1f, 1f))
                }
                if (abs(studio.saturation - 1f) > 0.005f) {
                    hasVideoEffects = true
                    videoEffects += HslAdjustment.Builder()
                        .adjustSaturation(((studio.saturation - 1f) * 100f).coerceIn(-100f, 100f))
                        .build()
                }
                if (studio.chromaEnabled) {
                    hasVideoEffects = true
                    videoEffects += DanteChromaKeyEffect(
                        enabled = true,
                        keyColorHex = studio.chromaColorHex,
                        similarity = studio.chromaSimilarity,
                        smoothness = studio.chromaSmoothness,
                        spill = studio.chromaSpill,
                    )
                }
                if (!isOverlayTrack) {
                    val sx = studio.scaleX * if (studio.flipH) -1f else 1f
                    val sy = studio.scaleY * if (studio.flipV) -1f else 1f
                    if (sx != 1f || sy != 1f || studio.rotation != 0f) {
                        hasVideoEffects = true
                        videoEffects += ScaleAndRotateTransformation.Builder()
                            .setScale(sx, sy)
                            .setRotationDegrees(studio.rotation)
                            .build()
                    }
                    if (clip.opacity < 0.995f) {
                        hasVideoEffects = true
                        videoEffects += AlphaScale(clip.opacity.coerceIn(0.05f, 1f))
                    }
                }
            }

            // Apply constant speed OR multi-point speed ramp BEFORE DanteTransitionEffect
            val useSpeedCurve = studio.speedCurveEnabled && studio.speedPoints.size >= 2
            val sourceClipSpanUs = (finalEndSourceUs - safeEffectiveInUs).coerceAtLeast(100_000L)
            if (mediaKind != MediaKind.IMAGE && (useSpeedCurve || abs(avgSpeed - 1f) > 0.01f)) {
                if (!removeAudio) hasAudioEffects = true
                if (!audioOnly) hasVideoEffects = true
                val speedProvider = buildSpeedProvider(
                    useSpeedCurve = useSpeedCurve,
                    speedPoints = studio.speedPoints,
                    constantSpeed = clip.speed.coerceIn(0.25f, 4f),
                    sourceDurationUs = sourceClipSpanUs,
                )
                val speedPair = Effects.createExperimentalSpeedChangingEffect(speedProvider)
                if (!removeAudio) audioProcessors += speedPair.first
                if (!audioOnly) videoEffects += speedPair.second
            }

            if (!audioOnly && !isOverlayTrack && (
                    inKind != TransitionKind.NONE ||
                        outKind != TransitionKind.NONE ||
                        scaleKfs.isNotEmpty() ||
                        opacityKfs.isNotEmpty() ||
                        rotationKfs.isNotEmpty()
                    )
            ) {
                hasVideoEffects = true
                videoEffects += DanteTransitionEffect(
                    inKind = inKind,
                    inDurationUs = inDur,
                    outKind = outKind,
                    outDurationUs = outDur,
                    clipDurationUs = effectiveDurationUs,
                    scaleKeyframes = scaleKfs,
                    opacityKeyframes = opacityKfs,
                    rotationKeyframes = rotationKfs,
                    baseScaleX = studio.scaleX,
                    baseOpacity = clip.opacity,
                    baseRotation = studio.rotation,
                    preserveAlpha = studio.chromaEnabled,
                )
            }

            val itemBuilder = EditedMediaItem.Builder(mediaItem)
                .setEffects(Effects(audioProcessors, videoEffects))
                .setRemoveAudio(removeAudio)
                .setRemoveVideo(audioOnly)

            if (mediaKind == MediaKind.IMAGE && !audioOnly) {
                itemBuilder.setDurationUs(effectiveDurationUs)
                itemBuilder.setFrameRate(spec.fps.coerceIn(24, 60))
            }

            val itemHasAudio = !removeAudio && when (mediaKind) {
                MediaKind.IMAGE -> false
                MediaKind.AUDIO -> true
                MediaKind.VIDEO -> getSourceInfo(asset.uri)?.audioMime != null
            }
            if (itemHasAudio) {
                hasAnyAudioItem = true
            } else {
                hasItemWithoutAudio = true
            }

            builder.addItem(itemBuilder.build())
            usedClips += clip
            cursorUs = maxOf(cursorUs, startUs) + effectiveDurationUs
        }

        return if (usedClips.isNotEmpty()) {
            BuiltSequence(
                sequence = builder.build(),
                endUs = cursorUs,
                clipCount = usedClips.size,
                usedClips = usedClips,
                hasVideoEffects = hasVideoEffects,
                hasAudioEffects = hasAudioEffects,
                hasAnyAudioItem = hasAnyAudioItem,
                hasLeadingGap = hasLeadingGap,
                needsForceAudioTrack = hasAnyAudioItem && hasItemWithoutAudio,
            )
        } else {
            null
        }
    }

    private fun extractKeyframes(
        allKeyframes: List<KeyframeEntity>,
        clipId: String,
        property: String,
        overlapUs: Long,
    ): List<Pair<Long, Float>> {
        return allKeyframes
            .filter { it.clipId == clipId && it.property == property }
            .sortedBy { it.localUs }
            .map { (it.localUs - overlapUs).coerceAtLeast(0L) to it.value }
    }

    private fun buildSpeedProvider(
        useSpeedCurve: Boolean,
        speedPoints: List<Float>,
        constantSpeed: Float,
        sourceDurationUs: Long,
    ): SpeedProvider {
        if (!useSpeedCurve || speedPoints.size < 2) {
            return object : SpeedProvider {
                override fun getSpeed(timeUs: Long): Float = constantSpeed
                override fun getNextSpeedChangeTimeUs(timeUs: Long): Long = C.TIME_UNSET
            }
        }
        val segmentCount = 16
        val segDurationUs = (sourceDurationUs / segmentCount).coerceAtLeast(25_000L)
        return object : SpeedProvider {
            override fun getSpeed(timeUs: Long): Float {
                val p = (timeUs.toFloat() / sourceDurationUs.coerceAtLeast(1L).toFloat()).coerceIn(0f, 1f)
                return TimelineEngine.speedCurveInterpolate(speedPoints, p).coerceIn(0.25f, 4f)
            }

            override fun getNextSpeedChangeTimeUs(timeUs: Long): Long {
                val nextIndex = (timeUs / segDurationUs) + 1L
                val nextBoundary = nextIndex * segDurationUs
                return if (nextBoundary < sourceDurationUs) nextBoundary else C.TIME_UNSET
            }
        }
    }

    private fun buildOverlayEffect(spec: ExportRequestSpec): OverlayEffect? {
        val overlayClips = spec.clips.filter { clip ->
            val track = spec.tracks.firstOrNull { it.id == clip.trackId } ?: return@filter false
            val kind = TrackKind.fromName(track.kind)
            !track.hidden && (kind == TrackKind.TEXT || kind == TrackKind.STICKER)
        }
        if (overlayClips.isEmpty()) return null

        val shortSide = minOf(spec.width.coerceAtLeast(360), spec.height.coerceAtLeast(360))
        val scaleFactor = (shortSide / 1080f).coerceIn(0.45f, 2.2f)

        val overlays = mutableListOf<TextureOverlay>()
        for (clip in overlayClips) {
            val studio = StudioParams.fromJsonSafe(clip.studioJson)
            val startUs = clip.startUs
            val endUs = clip.startUs + clip.durationUs
            val hidden = OverlaySettings.Builder().setAlphaScale(0f).build()
            if (studio.textContent != null) {
                val bmp = drawTextBitmap(
                    text = studio.textContent,
                    textColorHex = studio.textColorHex,
                    textBgHex = studio.textBgHex,
                    textOutlineHex = studio.textOutlineHex,
                    textSizeSp = studio.textSizeSp,
                    resolutionScale = scaleFactor,
                    maxFrameWidth = spec.width.coerceAtLeast(360),
                    maxFrameHeight = spec.height.coerceAtLeast(360),
                )
                overlayBitmaps += bmp
                overlays += object : BitmapOverlay() {
                    // Always return the same Bitmap instance so Media3 GL texture size never mutates mid-export.
                    override fun getBitmap(presentationTimeUs: Long): Bitmap = bmp

                    override fun getOverlaySettings(presentationTimeUs: Long): OverlaySettings {
                        if (presentationTimeUs !in startUs..endUs) return hidden
                        val localUs = (presentationTimeUs - startUs).coerceIn(0L, clip.durationUs)
                        val anim = evaluateTextAnimation(
                            kind = studio.textAnimation,
                            localUs = localUs,
                            clipDurationUs = clip.durationUs,
                            animDurationUs = studio.textAnimDurationUs,
                        )
                        val px = (TimelineEngine.evaluateKeyframeProperty(spec.keyframes, clip.id, "posX", localUs, studio.posX) + anim.offsetXFraction).coerceIn(-0.4f, 1.4f)
                        val py = (TimelineEngine.evaluateKeyframeProperty(spec.keyframes, clip.id, "posY", localUs, studio.posY) + anim.offsetYFraction).coerceIn(-0.4f, 1.4f)
                        val sc = (TimelineEngine.evaluateKeyframeProperty(spec.keyframes, clip.id, "scale", localUs, 1f) * anim.scale).coerceIn(0.2f, 4f)
                        val typeRevealScaleX = if (studio.textAnimation == TextAnimationKind.TYPEWRITER) {
                            (anim.visibleCharFraction).coerceIn(0.12f, 1f)
                        } else {
                            1f
                        }
                        val rot = TimelineEngine.evaluateKeyframeProperty(spec.keyframes, clip.id, "rotation", localUs, studio.rotation) + anim.rotationDeg
                        val op = (TimelineEngine.evaluateKeyframeProperty(spec.keyframes, clip.id, "opacity", localUs, clip.opacity) * anim.alpha).coerceIn(0f, 1f)
                        return OverlaySettings.Builder()
                            .setBackgroundFrameAnchor(px * 2f - 1f, 1f - py * 2f)
                            .setScale((sc * typeRevealScaleX).coerceIn(0.12f, 4f), sc)
                            .setRotationDegrees(rot)
                            .setAlphaScale(op)
                            .build()
                    }
                }
            } else if (studio.stickerId != null) {
                val bmp = drawStickerBitmap(studio.stickerId, scaleFactor)
                overlayBitmaps += bmp
                overlays += object : BitmapOverlay() {
                    override fun getBitmap(presentationTimeUs: Long): Bitmap = bmp

                    override fun getOverlaySettings(presentationTimeUs: Long): OverlaySettings {
                        if (presentationTimeUs !in startUs..endUs) return hidden
                        val localUs = (presentationTimeUs - startUs).coerceIn(0L, clip.durationUs)
                        val px = TimelineEngine.evaluateKeyframeProperty(spec.keyframes, clip.id, "posX", localUs, studio.posX)
                        val py = TimelineEngine.evaluateKeyframeProperty(spec.keyframes, clip.id, "posY", localUs, studio.posY)
                        val sc = TimelineEngine.evaluateKeyframeProperty(spec.keyframes, clip.id, "scale", localUs, studio.stickerScale)
                        val rot = TimelineEngine.evaluateKeyframeProperty(spec.keyframes, clip.id, "rotation", localUs, studio.stickerRotation)
                        val op = TimelineEngine.evaluateKeyframeProperty(spec.keyframes, clip.id, "opacity", localUs, clip.opacity)
                        return OverlaySettings.Builder()
                            .setBackgroundFrameAnchor(px * 2f - 1f, 1f - py * 2f)
                            .setScale(sc.coerceIn(0.2f, 4f), sc.coerceIn(0.2f, 4f))
                            .setRotationDegrees(rot)
                            .setAlphaScale(op.coerceIn(0f, 1f))
                            .build()
                    }
                }
            }
        }
        return if (overlays.isNotEmpty()) OverlayEffect(overlays) else null
    }

    private fun drawTextBitmap(
        text: String,
        textColorHex: String,
        textBgHex: String?,
        textOutlineHex: String?,
        textSizeSp: Float,
        resolutionScale: Float,
        maxFrameWidth: Int,
        maxFrameHeight: Int,
    ): Bitmap {
        val safeText = text.ifBlank { " " }
        val safeMaxFrameW = maxFrameWidth.coerceAtLeast(64)
        val safeMaxFrameH = maxFrameHeight.coerceIn(360, 3840)
        val fontSizePx = (textSizeSp.coerceIn(12f, 64f) * 2.2f * resolutionScale).coerceAtLeast(18f)
        val padH = (fontSizePx * 0.55f).toInt().coerceAtLeast(12)
        val padV = (fontSizePx * 0.30f).toInt().coerceAtLeast(8)
        val textPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = safeParseColorInt(textColorHex)
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            textSize = fontSizePx
        }
        val maxTextWidth = ((safeMaxFrameW * 0.84f).toInt() - padH * 2).coerceAtLeast(80)
        val desiredLineWidth = textPaint.measureText(safeText).toInt().coerceIn(24, maxTextWidth)
        val layout = StaticLayout.Builder.obtain(safeText, 0, safeText.length, textPaint, desiredLineWidth)
            .setAlignment(Layout.Alignment.ALIGN_CENTER)
            .setIncludePad(false)
            .build()

        var maxLineW = 0f
        for (i in 0 until layout.lineCount) {
            maxLineW = max(maxLineW, layout.getLineWidth(i))
        }
        val width = (maxLineW + padH * 2f).toInt().coerceIn(32, safeMaxFrameW)
        val height = (layout.height + padV * 2f).toInt().coerceIn(24, safeMaxFrameH)
        val bmp = Bitmap.createBitmap(width, height, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)

        if (!textBgHex.isNullOrBlank()) {
            val bgPaint = Paint(Paint.ANTI_ALIAS_FLAG).apply {
                color = safeParseColorInt(textBgHex, 0x880A0A0D.toInt())
            }
            val radius = fontSizePx * 0.28f
            canvas.drawRoundRect(RectF(0f, 0f, width.toFloat(), height.toFloat()), radius, radius, bgPaint)
        }
        canvas.save()
        canvas.translate((width - layout.width) / 2f, padV.toFloat())
        if (!textOutlineHex.isNullOrBlank()) {
            val strokePaint = TextPaint(textPaint).apply {
                style = Paint.Style.STROKE
                strokeWidth = (fontSizePx * 0.14f).coerceIn(2f, 10f)
                strokeJoin = Paint.Join.ROUND
                color = safeParseColorInt(textOutlineHex, 0xFF000000.toInt())
            }
            val outlineLayout = StaticLayout.Builder.obtain(safeText, 0, safeText.length, strokePaint, desiredLineWidth)
                .setAlignment(Layout.Alignment.ALIGN_CENTER)
                .setIncludePad(false)
                .build()
            outlineLayout.draw(canvas)
        }
        layout.draw(canvas)
        canvas.restore()
        return bmp
    }

    private fun drawStickerBitmap(stickerId: String, resolutionScale: Float): Bitmap {
        val size = max(96, (200f * resolutionScale).toInt())
        val bmp = Bitmap.createBitmap(size, size, Bitmap.Config.ARGB_8888)
        val canvas = Canvas(bmp)
        val paint = Paint(Paint.ANTI_ALIAS_FLAG)
        val label = when (stickerId) {
            "lencana" -> "BARU"
            "bingkai-rec" -> "REC"
            "subscribe" -> "FOLLOW"
            "like" -> "LIKE"
            "label-harga" -> "Rp"
            "bintang" -> "★"
            "hati" -> "♥"
            "kilau" -> "✦"
            "centang" -> "✓"
            else -> "►"
        }
        paint.color = when (stickerId) {
            "bingkai-rec", "subscribe" -> safeParseColorInt("#EF4444")
            "hati" -> safeParseColorInt("#FF5A7A")
            "centang" -> safeParseColorInt("#4ADE80")
            "bintang", "kilau", "label-harga" -> safeParseColorInt("#F59E0B")
            else -> safeParseColorInt("#06B6D4")
        }
        val pad = size * 0.07f
        canvas.drawRoundRect(RectF(pad, size * 0.23f, size - pad, size * 0.77f), size * 0.14f, size * 0.14f, paint)
        paint.color = safeParseColorInt("#0A0A0D")
        paint.typeface = Typeface.DEFAULT_BOLD
        paint.textAlign = Paint.Align.CENTER
        paint.textSize = if (label.length > 2) size * 0.19f else size * 0.36f
        val fm = paint.fontMetrics
        val baseline = (size / 2f) - (fm.ascent + fm.descent) / 2f
        canvas.drawText(label, size / 2f, baseline, paint)
        return bmp
    }

    private data class SourceMediaInfo(
        val videoMime: String?,
        val audioMime: String?,
        val rotationDegrees: Int,
        val width: Int,
        val height: Int,
        val isHdr: Boolean,
    )

    private fun inspectSourceMedia(context: Context, uriString: String): SourceMediaInfo? {
        val extractor = MediaExtractor()
        return try {
            extractor.setDataSource(context, Uri.parse(uriString), null)
            var videoMime: String? = null
            var audioMime: String? = null
            var rotation = 0
            var width = 0
            var height = 0
            var isHdr = false
            for (i in 0 until extractor.trackCount) {
                val fmt = extractor.getTrackFormat(i)
                val mime = fmt.getString(MediaFormat.KEY_MIME).orEmpty()
                if (mime.startsWith("video/") && videoMime == null) {
                    videoMime = mime
                    if (fmt.containsKey(MediaFormat.KEY_ROTATION)) {
                        rotation = ((fmt.getInteger(MediaFormat.KEY_ROTATION) % 360) + 360) % 360
                    }
                    if (fmt.containsKey(MediaFormat.KEY_WIDTH)) {
                        width = fmt.getInteger(MediaFormat.KEY_WIDTH)
                    }
                    if (fmt.containsKey(MediaFormat.KEY_HEIGHT)) {
                        height = fmt.getInteger(MediaFormat.KEY_HEIGHT)
                    }
                    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N && fmt.containsKey(MediaFormat.KEY_COLOR_TRANSFER)) {
                        val transfer = fmt.getInteger(MediaFormat.KEY_COLOR_TRANSFER)
                        isHdr = transfer == MediaFormat.COLOR_TRANSFER_ST2084 || transfer == MediaFormat.COLOR_TRANSFER_HLG
                    }
                } else if (mime.startsWith("audio/") && audioMime == null) {
                    audioMime = mime
                }
            }
            SourceMediaInfo(videoMime, audioMime, rotation, width, height, isHdr)
        } catch (_: Exception) {
            null
        } finally {
            runCatching { extractor.release() }
        }
    }

    private fun publishToGallery(context: Context, file: File, projectName: String): String? {
        if (!file.exists()) return null
        val safeName = projectName.replace(Regex("[^a-zA-Z0-9_-]"), "_").take(32).ifBlank { "DanteCut" }
        val displayName = "${safeName}_${System.currentTimeMillis()}.mp4"
        val nowSec = System.currentTimeMillis() / 1000L
        val values = ContentValues().apply {
            put(MediaStore.Video.Media.DISPLAY_NAME, displayName)
            put(MediaStore.Video.Media.MIME_TYPE, "video/mp4")
            put(MediaStore.Video.Media.DATE_ADDED, nowSec)
            put(MediaStore.Video.Media.DATE_MODIFIED, nowSec)
            put(MediaStore.Video.Media.SIZE, file.length())
            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
                put(MediaStore.Video.Media.RELATIVE_PATH, "${Environment.DIRECTORY_MOVIES}/DanteCut")
                put(MediaStore.Video.Media.IS_PENDING, 1)
            }
        }
        val uri = runCatching {
            context.contentResolver.insert(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, values)
        }.getOrNull() ?: return null

        val copied = runCatching {
            val out = context.contentResolver.openOutputStream(uri) ?: error("Tidak dapat membuka output galeri")
            out.use { stream ->
                FileInputStream(file).use { input -> input.copyTo(stream) }
                stream.flush()
            }
            true
        }.getOrDefault(false)

        if (!copied) {
            runCatching { context.contentResolver.delete(uri, null, null) }
            return null
        }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            values.clear()
            values.put(MediaStore.Video.Media.IS_PENDING, 0)
            values.put(MediaStore.Video.Media.DATE_MODIFIED, System.currentTimeMillis() / 1000L)
            runCatching { context.contentResolver.update(uri, values, null, null) }
        }
        return uri.toString()
    }
}

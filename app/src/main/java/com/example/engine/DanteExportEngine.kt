package com.example.engine

import android.content.ContentValues
import android.content.Context
import android.graphics.Bitmap
import android.graphics.Canvas
import android.graphics.Paint
import android.graphics.RectF
import android.graphics.Typeface
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.os.Handler
import android.os.Looper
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
import androidx.media3.common.util.UnstableApi
import androidx.media3.effect.AlphaScale
import androidx.media3.effect.BitmapOverlay
import androidx.media3.effect.Brightness
import androidx.media3.effect.Contrast
import androidx.media3.effect.FrameDropEffect
import androidx.media3.effect.HslAdjustment
import androidx.media3.effect.OverlayEffect
import androidx.media3.effect.OverlaySettings
import androidx.media3.effect.Presentation
import androidx.media3.effect.ScaleAndRotateTransformation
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
import com.example.data.model.MediaKind
import com.example.data.model.StudioParams
import com.example.data.model.TrackKind
import com.example.data.model.TransitionKind
import com.example.data.model.safeParseColorInt
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import java.io.File
import java.io.FileInputStream
import java.util.UUID
import java.util.concurrent.Executors
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.pow
import kotlin.math.roundToLong

sealed class ExportState {
    data object Idle : ExportState()
    data class Running(val jobId: String, val progress: Float, val statusText: String) : ExportState()
    data class Completed(val jobId: String, val outputPath: String, val galleryUri: String?) : ExportState()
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
    val tracks: List<TrackEntity>,
    val clips: List<ClipEntity>,
    val keyframes: List<KeyframeEntity> = emptyList(),
    val mediaById: Map<String, MediaAssetEntity>,
    val trimAudioToVideo: Boolean = true,
    val outputFile: File,
)

/**
 * Overlap-safe, speed-aware, keyframe-aware Media3 Transformer export engine.
 * Fixes all audited export bugs:
 * 1. Publishes MP4 to MediaStore off the Main Thread (prevents ANR), deletes incomplete rows on failure, and removes temp file after gallery save.
 * 2. Applies per-clip volumeScale and SonicAudioProcessor pitch shifting.
 * 3. Enforces requested export FPS for video clips via FrameDropEffect.
 * 4. Runs DanteTransitionEffect (transitions + scale keyframes) AFTER speed change so timings follow timeline duration.
 * 5. Renders text (with textBgHex pill & scaled textSizeSp) and stickers as pre-baked BitmapOverlays with zero per-frame allocation and full bitmap cleanup.
 * 6. Safely picks one primary video sequence + all unmuted audio sequences for Media3 1.5.1 stability.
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
    private val overlayBitmaps = mutableListOf<Bitmap>()

    fun startExport(context: Context, spec: ExportRequestSpec) {
        if (_state.value is ExportState.Running) return
        val appContext = context.applicationContext
        activeJobId = spec.jobId
        activeOutputFile = spec.outputFile
        spec.outputFile.parentFile?.mkdirs()
        if (spec.outputFile.exists()) spec.outputFile.delete()

        _state.value = ExportState.Running(spec.jobId, 0f, "Menyiapkan komposisi video…")

        mainHandler.post {
            try {
                recycleOverlayBitmaps()
                val composition = buildComposition(spec)
                val encoderFactory = DefaultEncoderFactory.Builder(appContext)
                    .setRequestedVideoEncoderSettings(
                        VideoEncoderSettings.Builder().setBitrate(spec.videoBitrateBps).build()
                    )
                    .setEnableFallback(true)
                    .build()

                val transformer = Transformer.Builder(appContext)
                    .setVideoMimeType(MimeTypes.VIDEO_H264)
                    .setAudioMimeType(MimeTypes.AUDIO_AAC)
                    .setEncoderFactory(encoderFactory)
                    .addListener(object : Transformer.Listener {
                        override fun onCompleted(composition: Composition, exportResult: ExportResult) {
                            stopPolling()
                            activeTransformer = null
                            activeOutputFile = null
                            recycleOverlayBitmaps()
                            _state.value = ExportState.Running(spec.jobId, 0.99f, "Menyimpan ke galeri…")
                            ioExecutor.execute {
                                val galleryUri = publishToGallery(appContext, spec.outputFile, spec.projectName)
                                // Remove internal temp copy once safely published to Movies/DanteCut
                                if (galleryUri != null) {
                                    runCatching { spec.outputFile.delete() }
                                }
                                mainHandler.post {
                                    _state.value = ExportState.Completed(
                                        jobId = spec.jobId,
                                        outputPath = spec.outputFile.absolutePath,
                                        galleryUri = galleryUri,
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
                            activeOutputFile = null
                            recycleOverlayBitmaps()
                            runCatching { if (spec.outputFile.exists()) spec.outputFile.delete() }
                            _state.value = ExportState.Failed(
                                jobId = spec.jobId,
                                error = exportException.message ?: "Ekspor gagal dijalankan.",
                            )
                        }
                    })
                    .build()

                activeTransformer = transformer
                transformer.start(composition, spec.outputFile.absolutePath)
                startPolling(appContext, transformer, spec.jobId)
            } catch (e: Exception) {
                stopPolling()
                activeTransformer = null
                activeOutputFile = null
                recycleOverlayBitmaps()
                runCatching { if (spec.outputFile.exists()) spec.outputFile.delete() }
                _state.value = ExportState.Failed(
                    jobId = spec.jobId,
                    error = e.message ?: "Tidak dapat memulai ekspor video.",
                )
            }
        }
    }

    fun cancelExport() {
        val jobId = activeJobId ?: return
        mainHandler.post {
            stopPolling()
            runCatching { activeTransformer?.cancel() }
            activeTransformer = null
            activeOutputFile?.let { f -> runCatching { if (f.exists()) f.delete() } }
            activeOutputFile = null
            _state.value = ExportState.Cancelled(jobId)
        }
    }

    fun resetState() {
        if (_state.value !is ExportState.Running) {
            _state.value = ExportState.Idle
        }
    }

    private fun startPolling(appContext: Context, transformer: Transformer, jobId: String) {
        stopPolling()
        val holder = ProgressHolder()
        var lastNotifiedPercent = -1
        val runnable = object : Runnable {
            override fun run() {
                val res = transformer.getProgress(holder)
                if (res == Transformer.PROGRESS_STATE_AVAILABLE) {
                    val p = (holder.progress / 100f).coerceIn(0f, 1f)
                    val percent = (p * 100).toInt().coerceIn(0, 100)
                    val statusText = "Mengekspor video… $percent%"
                    _state.value = ExportState.Running(jobId, p, statusText)
                    if (percent != lastNotifiedPercent) {
                        lastNotifiedPercent = percent
                        DanteExportService.notifyProgress(appContext, percent, statusText)
                    }
                }
                if (activeTransformer === transformer) {
                    mainHandler.postDelayed(this, 300L)
                }
            }
        }
        pollRunnable = runnable
        mainHandler.postDelayed(runnable, 250L)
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

    private fun buildComposition(spec: ExportRequestSpec): Composition {
        val sequences = mutableListOf<EditedMediaItemSequence>()
        val visibleTracks = spec.tracks.filter { !it.hidden }.sortedBy { it.sortIndex }

        // Media3 1.5.1 Transformer reliably composites one primary video sequence + N audio sequences.
        val primaryVideoTrack = visibleTracks.firstOrNull { track ->
            val kind = TrackKind.fromName(track.kind)
            (kind == TrackKind.VIDEO || kind == TrackKind.OVERLAY) &&
                spec.clips.any { it.trackId == track.id && it.mediaAssetId != null }
        }
        var maxVideoEndUs: Long? = null
        if (primaryVideoTrack != null) {
            val built = buildSequenceForTrack(primaryVideoTrack, spec, audioOnly = false, maxDurationUs = null)
            if (built != null) {
                sequences += built.first
                maxVideoEndUs = built.second
            }
        }

        val audioClampUs = if (spec.trimAudioToVideo) maxVideoEndUs else null
        for (track in visibleTracks) {
            if (TrackKind.fromName(track.kind) == TrackKind.AUDIO && !track.muted) {
                buildSequenceForTrack(track, spec, audioOnly = true, maxDurationUs = audioClampUs)?.let {
                    sequences += it.first
                }
            }
        }

        if (sequences.isEmpty()) {
            throw IllegalStateException("Tambahkan minimal satu klip video atau gambar sebelum ekspor.")
        }

        val targetFps = spec.fps.coerceIn(24, 60).toFloat()
        val compositionEffects = mutableListOf<Effect>(
            Presentation.createForWidthAndHeight(
                spec.width.coerceAtLeast(360),
                spec.height.coerceAtLeast(360),
                Presentation.LAYOUT_SCALE_TO_FIT,
            ),
            FrameDropEffect.createDefaultFrameDropEffect(targetFps),
        )

        val overlayEffect = buildOverlayEffect(spec)
        if (overlayEffect != null) compositionEffects += overlayEffect

        return Composition.Builder(sequences)
            .setEffects(Effects(emptyList(), compositionEffects))
            .build()
    }

    private fun buildSequenceForTrack(
        track: TrackEntity,
        spec: ExportRequestSpec,
        audioOnly: Boolean,
        maxDurationUs: Long?,
    ): Pair<EditedMediaItemSequence, Long>? {
        val trackClips = spec.clips
            .filter { it.trackId == track.id && it.mediaAssetId != null }
            .sortedBy { it.startUs }
        if (trackClips.isEmpty()) return null

        val builder = EditedMediaItemSequence.Builder()
        var cursorUs = 0L
        var addedCount = 0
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
            val clampedEndUs = if (maxDurationUs != null) minOf(maxOf(cursorUs, startUs) + rawEffectiveDurationUs, maxDurationUs) else maxOf(cursorUs, startUs) + rawEffectiveDurationUs
            val effectiveDurationUs = (clampedEndUs - maxOf(cursorUs, startUs)).coerceAtLeast(50_000L)
            val speed = clip.speed.coerceIn(0.25f, 8f)
            val effectiveInUs = clip.inUs + (overlapUs * speed).roundToLong()

            if (startUs > cursorUs) {
                builder.addGap(startUs - cursorUs)
            }

            val mediaKind = MediaKind.fromName(asset.kind)
            val calculatedEndSourceUs = effectiveInUs + (effectiveDurationUs * speed).roundToLong()
            val finalEndSourceUs = if (clip.outUs > effectiveInUs) {
                minOf(clip.outUs, calculatedEndSourceUs)
            } else {
                calculatedEndSourceUs
            }.coerceAtLeast(effectiveInUs + 50_000L)

            val mediaItem = MediaItem.Builder()
                .setUri(Uri.parse(asset.uri))
                .apply {
                    if (mediaKind != MediaKind.IMAGE) {
                        setClippingConfiguration(
                            MediaItem.ClippingConfiguration.Builder()
                                .setStartPositionUs(effectiveInUs)
                                .setEndPositionUs(finalEndSourceUs)
                                .build()
                        )
                    }
                }
                .build()

            val studio = StudioParams.fromJsonSafe(clip.studioJson)
            val inKind = prevOutTransitionKind
            val inDur = prevOutTransitionDurationUs
            val outKind = studio.transitionKind
            val outDur = studio.transitionDurationUs
            prevOutTransitionKind = outKind
            prevOutTransitionDurationUs = outDur

            val scaleKeyframes = if (!audioOnly) {
                spec.keyframes
                    .filter { it.clipId == clip.id && it.property == "scale" }
                    .sortedBy { it.localUs }
                    .map { (it.localUs - overlapUs).coerceAtLeast(0L) to it.value }
            } else {
                emptyList()
            }

            val removeAudio = track.muted || clip.volume <= 0.001f || mediaKind == MediaKind.IMAGE
            val audioProcessors = mutableListOf<AudioProcessor>()
            val needsEqOrFade = abs(clip.volume - 1f) > 0.01f ||
                studio.gainDb != 0f ||
                studio.eqBandsDb.any { it != 0f } ||
                studio.fadeInUs > 0L ||
                studio.fadeOutUs > 0L
            if (!removeAudio && needsEqOrFade) {
                audioProcessors += DanteEqualizerAudioProcessor().apply {
                    volumeScale = clip.volume.coerceIn(0f, 1f)
                    gainDb = studio.gainDb
                    setBandsDb(studio.eqBandsDb.toFloatArray())
                    fadeInUs = studio.fadeInUs
                    fadeOutUs = studio.fadeOutUs
                    clipDurationUs = (effectiveDurationUs * speed).roundToLong()
                }
            }
            if (!removeAudio && abs(studio.pitchSemitones) > 0.05f) {
                val pitchRatio = 2.0.pow((studio.pitchSemitones / 12f).toDouble()).toFloat().coerceIn(0.5f, 2f)
                audioProcessors += SonicAudioProcessor().apply {
                    setPitch(pitchRatio)
                }
            }

            val videoEffects = mutableListOf<Effect>()
            if (!audioOnly) {
                if (abs(studio.brightness) > 0.005f) {
                    videoEffects += Brightness(studio.brightness.coerceIn(-1f, 1f))
                }
                if (abs(studio.contrast - 1f) > 0.005f) {
                    videoEffects += Contrast((studio.contrast - 1f).coerceIn(-1f, 1f))
                }
                if (abs(studio.saturation - 1f) > 0.005f) {
                    videoEffects += HslAdjustment.Builder()
                        .adjustSaturation(((studio.saturation - 1f) * 100f).coerceIn(-100f, 100f))
                        .build()
                }
                val sx = studio.scaleX * if (studio.flipH) -1f else 1f
                val sy = studio.scaleY * if (studio.flipV) -1f else 1f
                if (sx != 1f || sy != 1f || studio.rotation != 0f) {
                    videoEffects += ScaleAndRotateTransformation.Builder()
                        .setScale(sx, sy)
                        .setRotationDegrees(studio.rotation)
                        .build()
                }
                if (clip.opacity < 0.995f) {
                    videoEffects += AlphaScale(clip.opacity.coerceIn(0.05f, 1f))
                }
            }

            // Apply speed BEFORE DanteTransitionEffect so transition & keyframe timestamps match output timeline time!
            if (mediaKind != MediaKind.IMAGE && abs(speed - 1f) > 0.01f) {
                val speedPair = Effects.createExperimentalSpeedChangingEffect(
                    object : SpeedProvider {
                        override fun getSpeed(timeUs: Long): Float = speed
                        override fun getNextSpeedChangeTimeUs(timeUs: Long): Long = C.TIME_UNSET
                    }
                )
                if (!removeAudio) {
                    audioProcessors += speedPair.first
                }
                if (!audioOnly) {
                    videoEffects += speedPair.second
                }
            }

            if (!audioOnly && (inKind != TransitionKind.NONE || outKind != TransitionKind.NONE || scaleKeyframes.isNotEmpty())) {
                videoEffects += DanteTransitionEffect(
                    inKind = inKind,
                    inDurationUs = inDur,
                    outKind = outKind,
                    outDurationUs = outDur,
                    clipDurationUs = effectiveDurationUs,
                    scaleKeyframes = scaleKeyframes,
                    baseScaleX = studio.scaleX,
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

            builder.addItem(itemBuilder.build())
            cursorUs = maxOf(cursorUs, startUs) + effectiveDurationUs
            addedCount++
        }
        return if (addedCount > 0) builder.build() to cursorUs else null
    }

    private fun buildOverlayEffect(spec: ExportRequestSpec): OverlayEffect? {
        val overlayClips = spec.clips.filter { clip ->
            val track = spec.tracks.firstOrNull { it.id == clip.trackId } ?: return@filter false
            val kind = TrackKind.fromName(track.kind)
            !track.hidden && (kind == TrackKind.TEXT || kind == TrackKind.STICKER)
        }
        if (overlayClips.isEmpty()) return null

        val emptyBitmap = Bitmap.createBitmap(2, 2, Bitmap.Config.ARGB_8888)
        overlayBitmaps += emptyBitmap
        val scaleFactor = (spec.height.coerceAtLeast(360) / 1080f).coerceIn(0.35f, 2.0f)

        val overlays = mutableListOf<androidx.media3.effect.TextureOverlay>()
        for (clip in overlayClips) {
            val studio = StudioParams.fromJsonSafe(clip.studioJson)
            val startUs = clip.startUs
            val endUs = clip.startUs + clip.durationUs
            if (studio.textContent != null) {
                val bmp = drawTextBitmap(
                    text = studio.textContent,
                    textColorHex = studio.textColorHex,
                    textBgHex = studio.textBgHex,
                    textSizeSp = studio.textSizeSp,
                    resolutionScale = scaleFactor,
                    maxFrameWidth = spec.width.coerceAtLeast(360),
                )
                overlayBitmaps += bmp
                val settingsVisible = OverlaySettings.Builder()
                    .setBackgroundFrameAnchor(studio.posX * 2f - 1f, 1f - studio.posY * 2f)
                    .setAlphaScale(clip.opacity.coerceIn(0.05f, 1f))
                    .build()
                val settingsHidden = OverlaySettings.Builder()
                    .setAlphaScale(0f)
                    .build()
                overlays += object : BitmapOverlay() {
                    override fun getBitmap(presentationTimeUs: Long): Bitmap =
                        if (presentationTimeUs in startUs..endUs) bmp else emptyBitmap

                    override fun getOverlaySettings(presentationTimeUs: Long): OverlaySettings =
                        if (presentationTimeUs in startUs..endUs) settingsVisible else settingsHidden
                }
            } else if (studio.stickerId != null) {
                val bmp = drawStickerBitmap(studio.stickerId, scaleFactor)
                overlayBitmaps += bmp
                val settingsVisible = OverlaySettings.Builder()
                    .setBackgroundFrameAnchor(studio.posX * 2f - 1f, 1f - studio.posY * 2f)
                    .setScale(studio.stickerScale, studio.stickerScale)
                    .setRotationDegrees(studio.stickerRotation)
                    .setAlphaScale(clip.opacity.coerceIn(0.05f, 1f))
                    .build()
                val settingsHidden = OverlaySettings.Builder()
                    .setAlphaScale(0f)
                    .build()
                overlays += object : BitmapOverlay() {
                    override fun getBitmap(presentationTimeUs: Long): Bitmap =
                        if (presentationTimeUs in startUs..endUs) bmp else emptyBitmap

                    override fun getOverlaySettings(presentationTimeUs: Long): OverlaySettings =
                        if (presentationTimeUs in startUs..endUs) settingsVisible else settingsHidden
                }
            }
        }
        return if (overlays.isNotEmpty()) OverlayEffect(overlays) else null
    }

    private fun drawTextBitmap(
        text: String,
        textColorHex: String,
        textBgHex: String?,
        textSizeSp: Float,
        resolutionScale: Float,
        maxFrameWidth: Int,
    ): Bitmap {
        val fontSizePx = (textSizeSp.coerceIn(12f, 64f) * 2.2f * resolutionScale).coerceAtLeast(18f)
        val padH = (fontSizePx * 0.55f).toInt().coerceAtLeast(10)
        val padV = (fontSizePx * 0.30f).toInt().coerceAtLeast(6)
        val textPaint = TextPaint(Paint.ANTI_ALIAS_FLAG).apply {
            color = safeParseColorInt(textColorHex)
            typeface = Typeface.create(Typeface.DEFAULT, Typeface.BOLD)
            textSize = fontSizePx
        }
        val maxTextWidth = ((maxFrameWidth * 0.84f).toInt() - padH * 2).coerceAtLeast(80)
        val desiredLineWidth = textPaint.measureText(text).toInt().coerceIn(24, maxTextWidth)
        val layout = StaticLayout.Builder.obtain(text, 0, text.length, textPaint, desiredLineWidth)
            .setAlignment(Layout.Alignment.ALIGN_CENTER)
            .setIncludePad(false)
            .build()

        var maxLineW = 0f
        for (i in 0 until layout.lineCount) {
            maxLineW = max(maxLineW, layout.getLineWidth(i))
        }
        val width = (maxLineW + padH * 2f).toInt().coerceIn(32, maxFrameWidth)
        val height = (layout.height + padV * 2f).toInt().coerceIn(24, 1920)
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

    private fun publishToGallery(context: Context, file: File, projectName: String): String? {
        if (!file.exists()) return null
        val safeName = projectName.replace(Regex("[^a-zA-Z0-9_-]"), "_").take(32).ifBlank { "DanteCut" }
        val displayName = "${safeName}_${System.currentTimeMillis()}.mp4"
        val values = ContentValues().apply {
            put(MediaStore.Video.Media.DISPLAY_NAME, displayName)
            put(MediaStore.Video.Media.MIME_TYPE, "video/mp4")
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
            }
            true
        }.getOrDefault(false)

        if (!copied) {
            // Delete incomplete IS_PENDING MediaStore entry so no ghost file remains in Gallery
            runCatching { context.contentResolver.delete(uri, null, null) }
            return null
        }

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            values.clear()
            values.put(MediaStore.Video.Media.IS_PENDING, 0)
            runCatching { context.contentResolver.update(uri, values, null, null) }
        }
        return uri.toString()
    }
}

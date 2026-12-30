package com.example.engine

import android.content.Context
import android.net.Uri
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.view.TextureView
import androidx.media3.common.AudioAttributes
import androidx.media3.common.C
import androidx.media3.common.Effect
import androidx.media3.common.MediaItem
import androidx.media3.common.PlaybackException
import androidx.media3.common.PlaybackParameters
import androidx.media3.common.Player
import androidx.media3.common.audio.AudioProcessor
import androidx.media3.common.util.UnstableApi
import androidx.media3.effect.AlphaScale
import androidx.media3.effect.Brightness
import androidx.media3.effect.Contrast
import androidx.media3.effect.HslAdjustment
import androidx.media3.effect.ScaleAndRotateTransformation
import androidx.media3.exoplayer.DefaultRenderersFactory
import androidx.media3.exoplayer.ExoPlayer
import androidx.media3.exoplayer.audio.AudioSink
import androidx.media3.exoplayer.audio.DefaultAudioSink
import com.example.data.db.ClipEntity
import com.example.data.model.StudioParams
import com.example.domain.TimelineEngine
import java.lang.ref.WeakReference
import kotlin.math.abs
import kotlin.math.pow
import kotlin.math.roundToInt

data class AudioPreviewSpec(
    val trackId: String,
    val clip: ClipEntity,
    val uriString: String,
    val sourceSeekUs: Long,
    val trackMuted: Boolean,
    val studio: StudioParams,
)

data class OverlayVideoPreviewSpec(
    val clip: ClipEntity,
    val uriString: String,
    val sourceSeekUs: Long,
    val trackMuted: Boolean,
    val studio: StudioParams,
)

private class ManagedAudioSlot(
    val eqProcessor: DanteEqualizerAudioProcessor,
    val player: ExoPlayer,
    var clipId: String? = null,
    var uri: String? = null,
    var lastSig: String = "",
)

private class ManagedOverlaySlot(
    val eqProcessor: DanteEqualizerAudioProcessor,
    val player: ExoPlayer,
    var clipId: String? = null,
    var uri: String? = null,
    var lastAudioSig: String = "",
    var lastEffectSig: String = "",
    var hasActiveEffects: Boolean = false,
    var pendingFxRunnable: Runnable? = null,
    var attachedTextureRef: WeakReference<TextureView>? = null,
)

/**
 * Multi-track synchronized Media3 ExoPlayer engine:
 * - Single persistent master-clock player (TextureView-backed for zero-freeze GPU effects on API 31+).
 * - Dynamic audio pool (up to 6 simultaneous tracks, audio-focus safe).
 * - Dynamic video overlay pool (up to 3 simultaneous PiP layers, idempotent TextureView attach).
 * - Debounces GL effect pipeline rebuilds (Chroma Key / API 24-30 color effects) to prevent
 *   Media3 VideoFrameProcessor crashes and stalls while dragging sliders!
 */
@UnstableApi
class DantePreviewEngine(private val context: Context) {
    private val mainHandler = Handler(Looper.getMainLooper())
    val eqProcessor = DanteEqualizerAudioProcessor()
    val player: ExoPlayer = buildPlayer(eqProcessor, isMaster = true)

    private val audioSlots = linkedMapOf<String, ManagedAudioSlot>()
    private val overlaySlots = linkedMapOf<String, ManagedOverlaySlot>()
    private val pendingOverlayTextures = mutableMapOf<String, WeakReference<TextureView>>()

    private var mainTextureRef: WeakReference<TextureView>? = null
    private var mainPendingFxRunnable: Runnable? = null

    private var currentClipId: String? = null
    private var currentUri: String? = null
    private var lastEffectSignature: String = ""
    private var mainHasActiveEffects: Boolean = false
    private var lastAudioSignature: String = ""
    private var activeClip: ClipEntity? = null
    private var activeSpeed: Float = 1f

    private var onEndedCallback: (() -> Unit)? = null

    private val listener = object : Player.Listener {
        override fun onPlaybackStateChanged(playbackState: Int) {
            if (playbackState == Player.STATE_ENDED) {
                onEndedCallback?.invoke()
            }
        }

        override fun onPlayerError(error: PlaybackException) {
            // Avoid wedging or crashing if an effect shader or vendor codec fails.
            runCatching {
                player.pause()
                if (mainHasActiveEffects) {
                    mainHasActiveEffects = false
                    lastEffectSignature = ""
                    player.setVideoEffects(emptyList())
                }
            }
        }
    }

    init {
        player.addListener(listener)
    }

    fun setOnClipEnded(callback: () -> Unit) {
        onEndedCallback = callback
    }

    fun attachMainTexture(textureView: TextureView) {
        if (mainTextureRef?.get() === textureView) return
        mainTextureRef = WeakReference(textureView)
        runCatching { player.setVideoTextureView(textureView) }
    }

    fun detachMainTexture(textureView: TextureView) {
        if (mainTextureRef?.get() === textureView) {
            mainTextureRef = null
            runCatching { player.clearVideoTextureView(textureView) }
        }
    }

    private fun buildPlayer(eq: DanteEqualizerAudioProcessor, isMaster: Boolean): ExoPlayer {
        val renderersFactory = object : DefaultRenderersFactory(context) {
            override fun buildAudioSink(
                context: Context,
                enableFloatOutput: Boolean,
                enableAudioTrackPlaybackParams: Boolean,
            ): AudioSink {
                return DefaultAudioSink.Builder(context)
                    .setAudioProcessors(arrayOf<AudioProcessor>(eq))
                    .build()
            }
        }.setEnableDecoderFallback(true)

        val audioAttributes = AudioAttributes.Builder()
            .setUsage(C.USAGE_MEDIA)
            .setContentType(C.AUDIO_CONTENT_TYPE_MOVIE)
            .build()

        return ExoPlayer.Builder(context, renderersFactory)
            .setAudioAttributes(audioAttributes, /* handleAudioFocus = */ isMaster)
            .build()
            .apply {
                addListener(object : Player.Listener {
                    override fun onPlayerError(error: PlaybackException) {
                        if (!isMaster) {
                            runCatching { pause() }
                        }
                    }
                })
            }
    }

    fun bindClip(
        clip: ClipEntity?,
        uriString: String?,
        sourceSeekUs: Long,
        playheadUs: Long,
        isPlaying: Boolean,
        trackMuted: Boolean,
        studio: StudioParams,
    ) {
        if (clip == null || uriString.isNullOrBlank()) {
            if (currentUri != null) {
                currentUri = null
                currentClipId = null
                activeClip = null
                lastEffectSignature = ""
                cancelMainPendingFx()
                runCatching {
                    player.pause()
                    player.clearMediaItems()
                }
            }
            return
        }

        val uriChanged = uriString != currentUri
        val clipChanged = clip.id != currentClipId
        activeClip = clip

        if (uriChanged || clipChanged) {
            currentUri = uriString
            currentClipId = clip.id
            cancelMainPendingFx()
            val endUs = computeSourceEndUs(clip, studio)
            val item = MediaItem.Builder()
                .setUri(Uri.parse(uriString))
                .setClippingConfiguration(
                    MediaItem.ClippingConfiguration.Builder()
                        .setStartPositionMs((clip.inUs / 1000L).coerceAtLeast(0L))
                        .setEndPositionMs((endUs / 1000L).coerceAtLeast(100L))
                        .build()
                )
                .build()
            runCatching {
                player.setMediaItem(item, (sourceSeekUs - clip.inUs).coerceAtLeast(0L) / 1000L)
                player.prepare()
            }
            lastEffectSignature = ""
            // Apply initial GL effects immediately on clip change only if needed (e.g. chroma or legacy color).
            scheduleMainEffects(clip, studio, immediate = true)
        } else if (!isPlaying) {
            val relMs = (sourceSeekUs - clip.inUs).coerceAtLeast(0L) / 1000L
            if (abs(player.currentPosition - relMs) > 45L) {
                player.seekTo(relMs)
            }
            scheduleMainEffects(clip, studio, immediate = false)
        } else {
            scheduleMainEffects(clip, studio, immediate = false)
        }

        val localUs = (playheadUs - clip.startUs).coerceIn(0L, clip.durationUs)
        val liveSpeed = TimelineEngine.effectiveSpeed(clip, studio, localUs)
        activeSpeed = liveSpeed
        applyAudioIfChanged(clip, liveSpeed, trackMuted, studio)
        player.playWhenReady = isPlaying
    }

    /**
     * Synchronizes ALL active audio tracks simultaneously (up to 6 tracks) without fighting for audio focus.
     */
    fun bindAudioClips(specs: List<AudioPreviewSpec>, playheadUs: Long, isPlaying: Boolean) {
        val limited = specs.take(MAX_AUDIO_SLOTS)
        val activeKeys = limited.map { it.trackId }.toSet()

        for ((trackId, slot) in audioSlots) {
            if (trackId !in activeKeys && slot.uri != null) {
                slot.uri = null
                slot.clipId = null
                runCatching {
                    slot.player.pause()
                    slot.player.clearMediaItems()
                }
            }
        }

        for (spec in limited) {
            val slot = audioSlots.getOrPut(spec.trackId) {
                val eq = DanteEqualizerAudioProcessor()
                ManagedAudioSlot(eq, buildPlayer(eq, isMaster = false))
            }
            val clip = spec.clip
            val uriChanged = spec.uriString != slot.uri
            val clipChanged = clip.id != slot.clipId

            if (uriChanged || clipChanged) {
                slot.uri = spec.uriString
                slot.clipId = clip.id
                val endUs = computeSourceEndUs(clip, spec.studio)
                val item = MediaItem.Builder()
                    .setUri(Uri.parse(spec.uriString))
                    .setClippingConfiguration(
                        MediaItem.ClippingConfiguration.Builder()
                            .setStartPositionMs((clip.inUs / 1000L).coerceAtLeast(0L))
                            .setEndPositionMs((endUs / 1000L).coerceAtLeast(100L))
                            .build()
                    )
                    .build()
                runCatching {
                    slot.player.setMediaItem(item, (spec.sourceSeekUs - clip.inUs).coerceAtLeast(0L) / 1000L)
                    slot.player.prepare()
                }
                slot.lastSig = ""
            } else if (!isPlaying) {
                val relMs = (spec.sourceSeekUs - clip.inUs).coerceAtLeast(0L) / 1000L
                if (abs(slot.player.currentPosition - relMs) > 65L) {
                    slot.player.seekTo(relMs)
                }
            }

            val localUs = (playheadUs - clip.startUs).coerceIn(0L, clip.durationUs)
            val liveSpeed = TimelineEngine.effectiveSpeed(clip, spec.studio, localUs)
            val quantizedSpeed = (liveSpeed * 20f).roundToInt() / 20f
            val sig = "${clip.volume}|$quantizedSpeed|${spec.trackMuted}|${spec.studio.audioFx.name}|${spec.studio.pitchSemitones}|${spec.studio.gainDb}|${spec.studio.fadeInUs}|${spec.studio.fadeOutUs}|${clip.durationUs}|${spec.studio.eqBandsDb.joinToString(",")}"
            if (sig != slot.lastSig) {
                slot.lastSig = sig
                val pitch = 2.0.pow((spec.studio.pitchSemitones / 12f).toDouble()).toFloat().coerceIn(0.5f, 2f)
                runCatching {
                    slot.player.playbackParameters = PlaybackParameters(quantizedSpeed.coerceIn(0.25f, 4f), pitch)
                    slot.player.volume = if (spec.trackMuted) 0f else clip.volume.coerceIn(0f, 1f)
                }
                slot.eqProcessor.audioFx = spec.studio.audioFx
                slot.eqProcessor.gainDb = spec.studio.gainDb.coerceIn(-18f, 18f)
                slot.eqProcessor.fadeInUs = spec.studio.fadeInUs
                slot.eqProcessor.fadeOutUs = spec.studio.fadeOutUs
                slot.eqProcessor.clipDurationUs = (clip.durationUs * quantizedSpeed).toLong()
                slot.eqProcessor.setBandsDb(spec.studio.eqBandsDb.toFloatArray())
            }
            slot.player.playWhenReady = isPlaying
        }

        if (audioSlots.size > MAX_AUDIO_SLOTS) {
            val toRemove = audioSlots.keys.filter { it !in activeKeys }
            for (key in toRemove) {
                audioSlots.remove(key)?.let { runCatching { it.player.release() } }
            }
        }
    }

    fun attachOverlayTexture(clipId: String, textureView: TextureView) {
        val slot = overlaySlots[clipId]
        if (slot == null) {
            pendingOverlayTextures[clipId] = WeakReference(textureView)
            return
        }
        pendingOverlayTextures.remove(clipId)
        val current = slot.attachedTextureRef?.get()
        if (current === textureView) return
        slot.attachedTextureRef = WeakReference(textureView)
        runCatching { slot.player.setVideoTextureView(textureView) }
    }

    fun detachOverlayTexture(clipId: String, textureView: TextureView) {
        if (pendingOverlayTextures[clipId]?.get() === textureView) {
            pendingOverlayTextures.remove(clipId)
        }
        val slot = overlaySlots[clipId] ?: return
        if (slot.attachedTextureRef?.get() === textureView) {
            slot.attachedTextureRef = null
            runCatching { slot.player.clearVideoTextureView(textureView) }
        }
    }

    fun bindOverlayVideoClips(specs: List<OverlayVideoPreviewSpec>, playheadUs: Long, isPlaying: Boolean) {
        val limited = specs.take(MAX_OVERLAY_SLOTS)
        val activeIds = limited.map { it.clip.id }.toSet()

        val staleIds = overlaySlots.keys.filter { it !in activeIds }
        for (staleId in staleIds) {
            overlaySlots.remove(staleId)?.let { slot ->
                slot.pendingFxRunnable?.let { mainHandler.removeCallbacks(it) }
                slot.pendingFxRunnable = null
                val tv = slot.attachedTextureRef?.get()
                slot.attachedTextureRef = null
                runCatching {
                    if (tv != null) slot.player.clearVideoTextureView(tv)
                    slot.player.pause()
                    slot.player.release()
                }
            }
            pendingOverlayTextures.remove(staleId)
        }

        for (spec in limited) {
            val clip = spec.clip
            val slot = overlaySlots.getOrPut(clip.id) {
                val eq = DanteEqualizerAudioProcessor()
                ManagedOverlaySlot(eq, buildPlayer(eq, isMaster = false))
            }

            val pendingTv = pendingOverlayTextures.remove(clip.id)?.get()
            if (pendingTv != null && slot.attachedTextureRef?.get() !== pendingTv) {
                slot.attachedTextureRef = WeakReference(pendingTv)
                runCatching { slot.player.setVideoTextureView(pendingTv) }
            }

            val uriChanged = spec.uriString != slot.uri || clip.id != slot.clipId
            if (uriChanged) {
                slot.uri = spec.uriString
                slot.clipId = clip.id
                slot.pendingFxRunnable?.let { mainHandler.removeCallbacks(it) }
                slot.pendingFxRunnable = null
                val endUs = computeSourceEndUs(clip, spec.studio)
                val item = MediaItem.Builder()
                    .setUri(Uri.parse(spec.uriString))
                    .setClippingConfiguration(
                        MediaItem.ClippingConfiguration.Builder()
                            .setStartPositionMs((clip.inUs / 1000L).coerceAtLeast(0L))
                            .setEndPositionMs((endUs / 1000L).coerceAtLeast(100L))
                            .build()
                    )
                    .build()
                runCatching {
                    slot.player.setMediaItem(item, (spec.sourceSeekUs - clip.inUs).coerceAtLeast(0L) / 1000L)
                    slot.player.prepare()
                }
                slot.lastEffectSig = ""
                scheduleOverlayEffects(slot, spec.studio, immediate = true)
            } else {
                if (!isPlaying) {
                    val relMs = (spec.sourceSeekUs - clip.inUs).coerceAtLeast(0L) / 1000L
                    if (abs(slot.player.currentPosition - relMs) > 65L) {
                        slot.player.seekTo(relMs)
                    }
                }
                scheduleOverlayEffects(slot, spec.studio, immediate = false)
            }

            val localUs = (playheadUs - clip.startUs).coerceIn(0L, clip.durationUs)
            val liveSpeed = TimelineEngine.effectiveSpeed(clip, spec.studio, localUs)
            val quantizedSpeed = (liveSpeed * 20f).roundToInt() / 20f
            val audioSig = "${clip.volume}|$quantizedSpeed|${spec.trackMuted}|${spec.studio.audioFx.name}|${spec.studio.pitchSemitones}|${spec.studio.gainDb}|${spec.studio.fadeInUs}|${spec.studio.fadeOutUs}|${spec.studio.eqBandsDb.joinToString(",")}"
            if (audioSig != slot.lastAudioSig) {
                slot.lastAudioSig = audioSig
                val pitch = 2.0.pow((spec.studio.pitchSemitones / 12f).toDouble()).toFloat().coerceIn(0.5f, 2f)
                runCatching {
                    slot.player.playbackParameters = PlaybackParameters(quantizedSpeed.coerceIn(0.25f, 4f), pitch)
                    slot.player.volume = if (spec.trackMuted) 0f else clip.volume.coerceIn(0f, 1f)
                }
                slot.eqProcessor.audioFx = spec.studio.audioFx
                slot.eqProcessor.gainDb = spec.studio.gainDb.coerceIn(-18f, 18f)
                slot.eqProcessor.fadeInUs = spec.studio.fadeInUs
                slot.eqProcessor.fadeOutUs = spec.studio.fadeOutUs
                slot.eqProcessor.clipDurationUs = (clip.durationUs * quantizedSpeed).toLong()
                slot.eqProcessor.setBandsDb(spec.studio.eqBandsDb.toFloatArray())
            }
            slot.player.playWhenReady = isPlaying
        }
    }

    fun currentTimelinePositionUs(fallbackUs: Long): Long {
        val clip = activeClip ?: return fallbackUs
        val speed = activeSpeed.coerceIn(0.25f, 4f)
        val posMs = player.currentPosition.coerceAtLeast(0L)
        val localUs = ((posMs * 1000L) / speed).toLong()
        return (clip.startUs + localUs).coerceIn(clip.startUs, clip.startUs + clip.durationUs)
    }

    fun pause() {
        player.playWhenReady = false
        audioSlots.values.forEach { it.player.playWhenReady = false }
        overlaySlots.values.forEach { it.player.playWhenReady = false }
    }

    private fun computeSourceEndUs(clip: ClipEntity, studio: StudioParams): Long {
        val speed = if (studio.speedCurveEnabled) {
            TimelineEngine.averageSpeed(studio.speedPoints, clip.speed)
        } else {
            clip.speed.coerceIn(0.25f, 8f)
        }
        return if (clip.outUs > clip.inUs) clip.outUs else clip.inUs + (clip.durationUs * speed).toLong()
    }

    private fun applyAudioIfChanged(clip: ClipEntity, liveSpeed: Float, trackMuted: Boolean, studio: StudioParams) {
        val quantizedSpeed = (liveSpeed * 20f).roundToInt() / 20f
        val sig = "${clip.volume}|$quantizedSpeed|$trackMuted|${studio.audioFx.name}|${studio.pitchSemitones}|${studio.gainDb}|${studio.fadeInUs}|${studio.fadeOutUs}|${clip.durationUs}|${studio.eqBandsDb.joinToString(",")}"
        if (sig == lastAudioSignature) return
        lastAudioSignature = sig

        val pitch = 2.0.pow((studio.pitchSemitones / 12f).toDouble()).toFloat().coerceIn(0.5f, 2f)
        runCatching {
            player.playbackParameters = PlaybackParameters(quantizedSpeed.coerceIn(0.25f, 4f), pitch)
            player.volume = if (trackMuted) 0f else clip.volume.coerceIn(0f, 1f)
        }
        eqProcessor.audioFx = studio.audioFx
        eqProcessor.gainDb = studio.gainDb.coerceIn(-18f, 18f)
        eqProcessor.fadeInUs = studio.fadeInUs
        eqProcessor.fadeOutUs = studio.fadeOutUs
        eqProcessor.clipDurationUs = (clip.durationUs * quantizedSpeed).toLong()
        eqProcessor.setBandsDb(studio.eqBandsDb.toFloatArray())
    }

    private fun cancelMainPendingFx() {
        mainPendingFxRunnable?.let { mainHandler.removeCallbacks(it) }
        mainPendingFxRunnable = null
    }

    /**
     * On Android 12+ (API 31+), color/brightness/contrast/saturation/transform/opacity run via
     * GPU Compose RenderEffect on TextureView at 120fps without ever touching Media3's GL pipeline!
     * Only Chroma Key (and legacy API 24-30 color adjustments) use debounced setVideoEffects.
     */
    private fun scheduleMainEffects(clip: ClipEntity, studio: StudioParams, immediate: Boolean) {
        val useComposeColor = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S
        val sig = fxSignature(studio, includeColor = !useComposeColor, includeTransform = false) + "|${if (useComposeColor) 1f else clip.opacity}"
        if (sig == lastEffectSignature) return

        val apply = Runnable {
            lastEffectSignature = sig
            val effects = buildGlEffects(studio, includeColor = !useComposeColor)
            if (!useComposeColor && clip.opacity < 0.995f) {
                effects += AlphaScale(clip.opacity.coerceIn(0.05f, 1f))
            }
            if (effects.isNotEmpty() || mainHasActiveEffects) {
                mainHasActiveEffects = effects.isNotEmpty()
                runCatching {
                    player.setVideoEffects(effects)
                }
            }
        }
        cancelMainPendingFx()
        if (immediate) {
            apply.run()
        } else {
            mainPendingFxRunnable = apply
            mainHandler.postDelayed(apply, FX_DEBOUNCE_MS)
        }
    }

    private fun scheduleOverlayEffects(slot: ManagedOverlaySlot, studio: StudioParams, immediate: Boolean) {
        val useComposeColor = Build.VERSION.SDK_INT >= Build.VERSION_CODES.S
        val sig = fxSignature(studio, includeColor = !useComposeColor, includeTransform = false)
        if (sig == slot.lastEffectSig) return

        val apply = Runnable {
            slot.lastEffectSig = sig
            val fxList = buildGlEffects(studio, includeColor = !useComposeColor)
            if (fxList.isNotEmpty() || slot.hasActiveEffects) {
                slot.hasActiveEffects = fxList.isNotEmpty()
                runCatching { slot.player.setVideoEffects(fxList) }
            }
        }
        slot.pendingFxRunnable?.let { mainHandler.removeCallbacks(it) }
        if (immediate) {
            slot.pendingFxRunnable = null
            apply.run()
        } else {
            slot.pendingFxRunnable = apply
            mainHandler.postDelayed(apply, FX_DEBOUNCE_MS)
        }
    }

    private fun fxSignature(studio: StudioParams, includeColor: Boolean, includeTransform: Boolean): String {
        val colorPart = if (includeColor) {
            val b = (studio.brightness.coerceIn(-1f, 1f) * 20f).roundToInt() / 20f
            val c = (studio.contrast.coerceIn(0.5f, 1.8f) * 20f).roundToInt() / 20f
            val s = (studio.saturation.coerceIn(0f, 2f) * 20f).roundToInt() / 20f
            "$b|$c|$s"
        } else "cmp"
        val chroma = if (studio.chromaEnabled) {
            "1|${studio.chromaColorHex}|${(studio.chromaSimilarity * 20).roundToInt()}|${(studio.chromaSmoothness * 20).roundToInt()}|${(studio.chromaSpill * 10).roundToInt()}"
        } else "0"
        return if (includeTransform) {
            val sx = studio.scaleX * if (studio.flipH) -1f else 1f
            val sy = studio.scaleY * if (studio.flipV) -1f else 1f
            "$sx|$sy|${studio.rotation}|$colorPart|$chroma"
        } else {
            "$colorPart|$chroma"
        }
    }

    private fun buildGlEffects(studio: StudioParams, includeColor: Boolean): MutableList<Effect> {
        val effects = mutableListOf<Effect>()
        if (includeColor) {
            val b = studio.brightness.coerceIn(-1f, 1f)
            val c = studio.contrast.coerceIn(0.5f, 1.8f)
            val s = studio.saturation.coerceIn(0f, 2f)
            if (abs(b) > 0.02f) effects += Brightness(b)
            if (abs(c - 1f) > 0.02f) effects += Contrast((c - 1f).coerceIn(-1f, 1f))
            if (abs(s - 1f) > 0.02f) {
                effects += HslAdjustment.Builder()
                    .adjustSaturation(((s - 1f) * 100f).coerceIn(-100f, 100f))
                    .build()
            }
        }
        if (studio.chromaEnabled) {
            effects += DanteChromaKeyEffect(
                enabled = true,
                keyColorHex = studio.chromaColorHex,
                similarity = studio.chromaSimilarity,
                smoothness = studio.chromaSmoothness,
                spill = studio.chromaSpill,
            )
        }
        return effects
    }

    fun release() {
        cancelMainPendingFx()
        mainHandler.removeCallbacksAndMessages(null)
        pendingOverlayTextures.clear()
        mainTextureRef = null
        player.removeListener(listener)
        runCatching { player.release() }
        audioSlots.values.forEach { runCatching { it.player.release() } }
        audioSlots.clear()
        overlaySlots.values.forEach { slot ->
            slot.pendingFxRunnable?.let { mainHandler.removeCallbacks(it) }
            slot.pendingFxRunnable = null
            val tv = slot.attachedTextureRef?.get()
            slot.attachedTextureRef = null
            runCatching {
                if (tv != null) slot.player.clearVideoTextureView(tv)
                slot.player.release()
            }
        }
        overlaySlots.clear()
    }

    companion object {
        private const val MAX_AUDIO_SLOTS = 6
        private const val MAX_OVERLAY_SLOTS = 3
        private const val FX_DEBOUNCE_MS = 220L
    }
}

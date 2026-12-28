package com.example.engine

import android.content.Context
import android.net.Uri
import android.os.Handler
import android.os.Looper
import android.view.TextureView
import androidx.media3.common.Effect
import androidx.media3.common.MediaItem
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
)

/**
 * Multi-track synchronized Media3 ExoPlayer engine:
 * - Single persistent master-clock player for the primary video track.
 * - Dynamic pool (up to 6 simultaneous tracks) for BGM / voice-over / SFX audio tracks.
 * - Dynamic pool (up to 3 simultaneous layers) for video PiP overlays with live Chroma Key!
 * - Speed-curve aware playbackParameters updates for smooth speed ramps.
 * - Diff-checked OpenGL color/transform/chroma effects to prevent pipeline rebuilds.
 */
@UnstableApi
class DantePreviewEngine(private val context: Context) {
    private val mainHandler = Handler(Looper.getMainLooper())
    val eqProcessor = DanteEqualizerAudioProcessor()
    val player: ExoPlayer = buildPlayer(eqProcessor)

    private val audioSlots = linkedMapOf<String, ManagedAudioSlot>()
    private val overlaySlots = linkedMapOf<String, ManagedOverlaySlot>()

    private var currentClipId: String? = null
    private var currentUri: String? = null
    private var lastEffectSignature: String = ""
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
    }

    init {
        player.addListener(listener)
    }

    fun setOnClipEnded(callback: () -> Unit) {
        onEndedCallback = callback
    }

    private fun buildPlayer(eq: DanteEqualizerAudioProcessor): ExoPlayer {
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
        }
        return ExoPlayer.Builder(context, renderersFactory).build()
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
                player.pause()
                player.clearMediaItems()
            }
            return
        }

        val uriChanged = uriString != currentUri
        val clipChanged = clip.id != currentClipId
        activeClip = clip

        if (uriChanged || clipChanged) {
            currentUri = uriString
            currentClipId = clip.id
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
            player.setMediaItem(item, (sourceSeekUs - clip.inUs).coerceAtLeast(0L) / 1000L)
            player.prepare()
            lastEffectSignature = ""
        } else if (!isPlaying) {
            val relMs = (sourceSeekUs - clip.inUs).coerceAtLeast(0L) / 1000L
            if (abs(player.currentPosition - relMs) > 40L) {
                player.seekTo(relMs)
            }
        }

        val localUs = (playheadUs - clip.startUs).coerceIn(0L, clip.durationUs)
        val liveSpeed = TimelineEngine.effectiveSpeed(clip, studio, localUs)
        activeSpeed = liveSpeed
        applyAudioIfChanged(clip, liveSpeed, trackMuted, studio)
        applyEffectsIfChanged(clip, studio)
        player.playWhenReady = isPlaying
    }

    /**
     * Synchronizes ALL active unmuted/muted audio tracks simultaneously (up to 6 tracks).
     */
    fun bindAudioClips(specs: List<AudioPreviewSpec>, playheadUs: Long, isPlaying: Boolean) {
        val limited = specs.take(MAX_AUDIO_SLOTS)
        val activeKeys = limited.map { it.trackId }.toSet()

        // Pause inactive slots without destroying their decoder pool unless exceeding limit
        for ((trackId, slot) in audioSlots) {
            if (trackId !in activeKeys && slot.uri != null) {
                slot.uri = null
                slot.clipId = null
                slot.player.pause()
                slot.player.clearMediaItems()
            }
        }

        for (spec in limited) {
            val slot = audioSlots.getOrPut(spec.trackId) {
                val eq = DanteEqualizerAudioProcessor()
                ManagedAudioSlot(eq, buildPlayer(eq))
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
                slot.player.setMediaItem(item, (spec.sourceSeekUs - clip.inUs).coerceAtLeast(0L) / 1000L)
                slot.player.prepare()
                slot.lastSig = ""
            } else if (!isPlaying) {
                val relMs = (spec.sourceSeekUs - clip.inUs).coerceAtLeast(0L) / 1000L
                if (abs(slot.player.currentPosition - relMs) > 60L) {
                    slot.player.seekTo(relMs)
                }
            }

            val localUs = (playheadUs - clip.startUs).coerceIn(0L, clip.durationUs)
            val liveSpeed = TimelineEngine.effectiveSpeed(clip, spec.studio, localUs)
            val quantizedSpeed = (liveSpeed * 20f).roundToInt() / 20f
            val sig = "${clip.volume}|$quantizedSpeed|${spec.trackMuted}|${spec.studio.pitchSemitones}|${spec.studio.gainDb}|${spec.studio.fadeInUs}|${spec.studio.fadeOutUs}|${clip.durationUs}|${spec.studio.eqBandsDb.joinToString(",")}"
            if (sig != slot.lastSig) {
                slot.lastSig = sig
                val pitch = 2.0.pow((spec.studio.pitchSemitones / 12f).toDouble()).toFloat().coerceIn(0.5f, 2f)
                slot.player.playbackParameters = PlaybackParameters(quantizedSpeed.coerceIn(0.25f, 4f), pitch)
                slot.player.volume = if (spec.trackMuted) 0f else clip.volume.coerceIn(0f, 1f)
                slot.eqProcessor.gainDb = spec.studio.gainDb.coerceIn(-18f, 18f)
                slot.eqProcessor.fadeInUs = spec.studio.fadeInUs
                slot.eqProcessor.fadeOutUs = spec.studio.fadeOutUs
                slot.eqProcessor.clipDurationUs = (clip.durationUs * quantizedSpeed).toLong()
                slot.eqProcessor.setBandsDb(spec.studio.eqBandsDb.toFloatArray())
            }
            slot.player.playWhenReady = isPlaying
        }

        // Release surplus idle slots if track count shrinks
        if (audioSlots.size > MAX_AUDIO_SLOTS) {
            val toRemove = audioSlots.keys.filter { it !in activeKeys }
            for (key in toRemove) {
                audioSlots.remove(key)?.player?.release()
            }
        }
    }

    /**
     * Returns/creates a persistent ExoPlayer bound to a video overlay clip so Compose TextureView
     * can render synchronized PiP video with live OpenGL Chroma Key on top of the main stage.
     */
    fun getOverlayPlayer(clipId: String): ExoPlayer {
        val slot = overlaySlots.getOrPut(clipId) {
            val eq = DanteEqualizerAudioProcessor()
            ManagedOverlaySlot(eq, buildPlayer(eq))
        }
        return slot.player
    }

    fun attachOverlayTexture(clipId: String, textureView: TextureView) {
        val slot = overlaySlots[clipId] ?: return
        slot.player.setVideoTextureView(textureView)
    }

    fun bindOverlayVideoClips(specs: List<OverlayVideoPreviewSpec>, playheadUs: Long, isPlaying: Boolean) {
        val limited = specs.take(MAX_OVERLAY_SLOTS)
        val activeIds = limited.map { it.clip.id }.toSet()

        val staleIds = overlaySlots.keys.filter { it !in activeIds }
        for (staleId in staleIds) {
            overlaySlots.remove(staleId)?.player?.release()
        }

        for (spec in limited) {
            val clip = spec.clip
            val slot = overlaySlots.getOrPut(clip.id) {
                val eq = DanteEqualizerAudioProcessor()
                ManagedOverlaySlot(eq, buildPlayer(eq))
            }
            val uriChanged = spec.uriString != slot.uri || clip.id != slot.clipId
            if (uriChanged) {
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
                slot.player.setMediaItem(item, (spec.sourceSeekUs - clip.inUs).coerceAtLeast(0L) / 1000L)
                slot.player.prepare()
                slot.lastEffectSig = ""
            } else if (!isPlaying) {
                val relMs = (spec.sourceSeekUs - clip.inUs).coerceAtLeast(0L) / 1000L
                if (abs(slot.player.currentPosition - relMs) > 60L) {
                    slot.player.seekTo(relMs)
                }
            }

            val localUs = (playheadUs - clip.startUs).coerceIn(0L, clip.durationUs)
            val liveSpeed = TimelineEngine.effectiveSpeed(clip, spec.studio, localUs)
            val quantizedSpeed = (liveSpeed * 20f).roundToInt() / 20f
            val audioSig = "${clip.volume}|$quantizedSpeed|${spec.trackMuted}|${spec.studio.pitchSemitones}|${spec.studio.gainDb}|${spec.studio.fadeInUs}|${spec.studio.fadeOutUs}"
            if (audioSig != slot.lastAudioSig) {
                slot.lastAudioSig = audioSig
                val pitch = 2.0.pow((spec.studio.pitchSemitones / 12f).toDouble()).toFloat().coerceIn(0.5f, 2f)
                slot.player.playbackParameters = PlaybackParameters(quantizedSpeed.coerceIn(0.25f, 4f), pitch)
                slot.player.volume = if (spec.trackMuted) 0f else clip.volume.coerceIn(0f, 1f)
                slot.eqProcessor.gainDb = spec.studio.gainDb.coerceIn(-18f, 18f)
                slot.eqProcessor.fadeInUs = spec.studio.fadeInUs
                slot.eqProcessor.fadeOutUs = spec.studio.fadeOutUs
                slot.eqProcessor.clipDurationUs = (clip.durationUs * quantizedSpeed).toLong()
                slot.eqProcessor.setBandsDb(spec.studio.eqBandsDb.toFloatArray())
            }

            val fxList = buildColorAndChromaEffects(spec.studio, isOverlay = true)
            val fxSig = fxSignature(spec.studio, includeTransform = false)
            if (fxSig != slot.lastEffectSig) {
                slot.lastEffectSig = fxSig
                slot.player.setVideoEffects(fxList)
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
        val sig = "${clip.volume}|$quantizedSpeed|$trackMuted|${studio.pitchSemitones}|${studio.gainDb}|${studio.fadeInUs}|${studio.fadeOutUs}|${clip.durationUs}|${studio.eqBandsDb.joinToString(",")}"
        if (sig == lastAudioSignature) return
        lastAudioSignature = sig

        val pitch = 2.0.pow((studio.pitchSemitones / 12f).toDouble()).toFloat().coerceIn(0.5f, 2f)
        player.playbackParameters = PlaybackParameters(quantizedSpeed.coerceIn(0.25f, 4f), pitch)
        player.volume = if (trackMuted) 0f else clip.volume.coerceIn(0f, 1f)
        eqProcessor.gainDb = studio.gainDb.coerceIn(-18f, 18f)
        eqProcessor.fadeInUs = studio.fadeInUs
        eqProcessor.fadeOutUs = studio.fadeOutUs
        eqProcessor.clipDurationUs = (clip.durationUs * quantizedSpeed).toLong()
        eqProcessor.setBandsDb(studio.eqBandsDb.toFloatArray())
    }

    private fun fxSignature(studio: StudioParams, includeTransform: Boolean): String {
        val b = (studio.brightness.coerceIn(-1f, 1f) * 1000f).roundToInt() / 1000f
        val c = (studio.contrast.coerceIn(0.5f, 1.8f) * 1000f).roundToInt() / 1000f
        val s = (studio.saturation.coerceIn(0f, 2f) * 1000f).roundToInt() / 1000f
        val chroma = if (studio.chromaEnabled) {
            "1|${studio.chromaColorHex}|${(studio.chromaSimilarity * 100).roundToInt()}|${(studio.chromaSmoothness * 100).roundToInt()}|${(studio.chromaSpill * 100).roundToInt()}"
        } else "0"
        return if (includeTransform) {
            val sx = studio.scaleX * if (studio.flipH) -1f else 1f
            val sy = studio.scaleY * if (studio.flipV) -1f else 1f
            "$sx|$sy|${studio.rotation}|$b|$c|$s|$chroma"
        } else {
            "$b|$c|$s|$chroma"
        }
    }

    private fun buildColorAndChromaEffects(studio: StudioParams, isOverlay: Boolean): MutableList<Effect> {
        val effects = mutableListOf<Effect>()
        val b = studio.brightness.coerceIn(-1f, 1f)
        val c = studio.contrast.coerceIn(0.5f, 1.8f)
        val s = studio.saturation.coerceIn(0f, 2f)
        if (abs(b) > 0.005f) effects += Brightness(b)
        if (abs(c - 1f) > 0.005f) effects += Contrast((c - 1f).coerceIn(-1f, 1f))
        if (abs(s - 1f) > 0.005f) {
            effects += HslAdjustment.Builder()
                .adjustSaturation(((s - 1f) * 100f).coerceIn(-100f, 100f))
                .build()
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
        if (!isOverlay) {
            val sx = studio.scaleX * if (studio.flipH) -1f else 1f
            val sy = studio.scaleY * if (studio.flipV) -1f else 1f
            if (sx != 1f || sy != 1f || studio.rotation != 0f) {
                effects += ScaleAndRotateTransformation.Builder()
                    .setScale(sx, sy)
                    .setRotationDegrees(studio.rotation)
                    .build()
            }
        }
        return effects
    }

    private fun applyEffectsIfChanged(clip: ClipEntity, studio: StudioParams) {
        val sig = "${fxSignature(studio, includeTransform = true)}|${clip.opacity}"
        if (sig == lastEffectSignature) return
        lastEffectSignature = sig

        val effects = buildColorAndChromaEffects(studio, isOverlay = false)
        if (clip.opacity < 0.995f) {
            effects += AlphaScale(clip.opacity.coerceIn(0.05f, 1f))
        }
        player.setVideoEffects(effects)
    }

    fun release() {
        mainHandler.removeCallbacksAndMessages(null)
        player.removeListener(listener)
        player.release()
        audioSlots.values.forEach { it.player.release() }
        audioSlots.clear()
        overlaySlots.values.forEach { it.player.release() }
        overlaySlots.clear()
    }

    companion object {
        private const val MAX_AUDIO_SLOTS = 6
        private const val MAX_OVERLAY_SLOTS = 3
    }
}

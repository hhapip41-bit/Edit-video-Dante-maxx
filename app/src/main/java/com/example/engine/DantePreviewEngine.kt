package com.example.engine

import android.content.Context
import android.net.Uri
import android.os.Handler
import android.os.Looper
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
import kotlin.math.abs
import kotlin.math.pow
import kotlin.math.roundToInt

/**
 * Single master-clock Media3 ExoPlayer controller with secondary audio-track playback.
 *
 * Fixes ALL critical playback bugs identified in the Dante-cut audit:
 * 1. Single persistent ExoPlayer instance (no destroy/recreate black flashes on clip change).
 * 2. Diff-checked OpenGL color/transform effects & audio settings (no pipeline rebuild every frame!).
 * 3. Safe URI/rotation/parameter guards.
 * 4. ExoPlayer is the SOLE clock during playback — no dual JS setInterval fighting seekTo()!
 * 5. Synchronized secondary audio-only ExoPlayer for BGM / voice-over tracks.
 * 6. Proper lifecycle pause & full handler/player cleanup on release().
 */
@UnstableApi
class DantePreviewEngine(private val context: Context) {
    private val mainHandler = Handler(Looper.getMainLooper())
    val eqProcessor = DanteEqualizerAudioProcessor()
    private val secondaryEqProcessor = DanteEqualizerAudioProcessor()

    val player: ExoPlayer = buildPlayer(eqProcessor)
    private val audioTrackPlayer: ExoPlayer = buildPlayer(secondaryEqProcessor)

    private var currentClipId: String? = null
    private var currentUri: String? = null
    private var lastEffectSignature: String = ""
    private var lastAudioSignature: String = ""
    private var activeClip: ClipEntity? = null

    private var currentAudioClipId: String? = null
    private var currentAudioUri: String? = null
    private var lastSecondaryAudioSignature: String = ""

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

    /**
     * Loads a clip only if its source/clip actually changed, preserving the player surface.
     * Seeks ONLY when paused or when the clip changes — never during smooth active playback!
     */
    fun bindClip(
        clip: ClipEntity?,
        uriString: String?,
        sourceSeekUs: Long,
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
            val endUs = if (clip.outUs > clip.inUs) {
                clip.outUs
            } else {
                clip.inUs + (clip.durationUs * clip.speed.coerceIn(0.25f, 8f)).toLong()
            }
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

        applyAudioIfChanged(clip, trackMuted, studio)
        applyEffectsIfChanged(clip, studio)
        player.playWhenReady = isPlaying
    }

    /**
     * Binds the active secondary audio clip (BGM / voice-over) so it plays synchronously with video.
     */
    fun bindAudioClip(
        clip: ClipEntity?,
        uriString: String?,
        sourceSeekUs: Long,
        isPlaying: Boolean,
        trackMuted: Boolean,
        studio: StudioParams,
    ) {
        if (clip == null || uriString.isNullOrBlank()) {
            if (currentAudioUri != null) {
                currentAudioUri = null
                currentAudioClipId = null
                audioTrackPlayer.pause()
                audioTrackPlayer.clearMediaItems()
            }
            return
        }

        val uriChanged = uriString != currentAudioUri
        val clipChanged = clip.id != currentAudioClipId

        if (uriChanged || clipChanged) {
            currentAudioUri = uriString
            currentAudioClipId = clip.id
            val endUs = if (clip.outUs > clip.inUs) {
                clip.outUs
            } else {
                clip.inUs + (clip.durationUs * clip.speed.coerceIn(0.25f, 8f)).toLong()
            }
            val item = MediaItem.Builder()
                .setUri(Uri.parse(uriString))
                .setClippingConfiguration(
                    MediaItem.ClippingConfiguration.Builder()
                        .setStartPositionMs((clip.inUs / 1000L).coerceAtLeast(0L))
                        .setEndPositionMs((endUs / 1000L).coerceAtLeast(100L))
                        .build()
                )
                .build()
            audioTrackPlayer.setMediaItem(item, (sourceSeekUs - clip.inUs).coerceAtLeast(0L) / 1000L)
            audioTrackPlayer.prepare()
            lastSecondaryAudioSignature = ""
        } else if (!isPlaying) {
            val relMs = (sourceSeekUs - clip.inUs).coerceAtLeast(0L) / 1000L
            if (abs(audioTrackPlayer.currentPosition - relMs) > 60L) {
                audioTrackPlayer.seekTo(relMs)
            }
        }

        val sig = "${clip.volume}|${clip.speed}|$trackMuted|${studio.pitchSemitones}|${studio.gainDb}|${studio.fadeInUs}|${studio.fadeOutUs}|${clip.durationUs}|${studio.eqBandsDb.joinToString(",")}"
        if (sig != lastSecondaryAudioSignature) {
            lastSecondaryAudioSignature = sig
            val pitch = 2.0.pow((studio.pitchSemitones / 12f).toDouble()).toFloat().coerceIn(0.5f, 2f)
            audioTrackPlayer.playbackParameters = PlaybackParameters(clip.speed.coerceIn(0.25f, 8f), pitch)
            audioTrackPlayer.volume = if (trackMuted) 0f else clip.volume.coerceIn(0f, 1f)
            secondaryEqProcessor.gainDb = studio.gainDb.coerceIn(-18f, 18f)
            secondaryEqProcessor.fadeInUs = studio.fadeInUs
            secondaryEqProcessor.fadeOutUs = studio.fadeOutUs
            secondaryEqProcessor.clipDurationUs = (clip.durationUs * clip.speed.coerceIn(0.25f, 8f)).toLong()
            secondaryEqProcessor.setBandsDb(studio.eqBandsDb.toFloatArray())
        }
        audioTrackPlayer.playWhenReady = isPlaying
    }

    fun seekManual(clip: ClipEntity, sourceSeekUs: Long) {
        val relMs = (sourceSeekUs - clip.inUs).coerceAtLeast(0L) / 1000L
        player.seekTo(relMs)
    }

    fun currentTimelinePositionUs(fallbackUs: Long): Long {
        val clip = activeClip ?: return fallbackUs
        val speed = clip.speed.coerceIn(0.25f, 8f)
        val posMs = player.currentPosition.coerceAtLeast(0L)
        val localUs = ((posMs * 1000L) / speed).toLong()
        return (clip.startUs + localUs).coerceIn(clip.startUs, clip.startUs + clip.durationUs)
    }

    fun pause() {
        player.playWhenReady = false
        audioTrackPlayer.playWhenReady = false
    }

    private fun applyAudioIfChanged(clip: ClipEntity, trackMuted: Boolean, studio: StudioParams) {
        val sig = "${clip.volume}|${clip.speed}|$trackMuted|${studio.pitchSemitones}|${studio.gainDb}|${studio.fadeInUs}|${studio.fadeOutUs}|${clip.durationUs}|${studio.eqBandsDb.joinToString(",")}"
        if (sig == lastAudioSignature) return
        lastAudioSignature = sig

        val pitch = 2.0.pow((studio.pitchSemitones / 12f).toDouble()).toFloat().coerceIn(0.5f, 2f)
        player.playbackParameters = PlaybackParameters(clip.speed.coerceIn(0.25f, 8f), pitch)
        player.volume = if (trackMuted) 0f else clip.volume.coerceIn(0f, 1f)
        eqProcessor.gainDb = studio.gainDb.coerceIn(-18f, 18f)
        eqProcessor.fadeInUs = studio.fadeInUs
        eqProcessor.fadeOutUs = studio.fadeOutUs
        eqProcessor.clipDurationUs = (clip.durationUs * clip.speed.coerceIn(0.25f, 8f)).toLong()
        eqProcessor.setBandsDb(studio.eqBandsDb.toFloatArray())
    }

    private fun applyEffectsIfChanged(clip: ClipEntity, studio: StudioParams) {
        val sx = studio.scaleX * if (studio.flipH) -1f else 1f
        val sy = studio.scaleY * if (studio.flipV) -1f else 1f
        val b = (studio.brightness.coerceIn(-1f, 1f) * 1000f).roundToInt() / 1000f
        val c = (studio.contrast.coerceIn(0.5f, 1.8f) * 1000f).roundToInt() / 1000f
        val s = (studio.saturation.coerceIn(0f, 2f) * 1000f).roundToInt() / 1000f
        val sig = "$sx|$sy|${studio.rotation}|${clip.opacity}|$b|$c|$s"
        if (sig == lastEffectSignature) return
        lastEffectSignature = sig

        val effects = mutableListOf<Effect>()
        if (abs(b) > 0.005f) {
            effects += Brightness(b)
        }
        if (abs(c - 1f) > 0.005f) {
            effects += Contrast((c - 1f).coerceIn(-1f, 1f))
        }
        if (abs(s - 1f) > 0.005f) {
            effects += HslAdjustment.Builder()
                .adjustSaturation(((s - 1f) * 100f).coerceIn(-100f, 100f))
                .build()
        }
        if (sx != 1f || sy != 1f || studio.rotation != 0f) {
            effects += ScaleAndRotateTransformation.Builder()
                .setScale(sx, sy)
                .setRotationDegrees(studio.rotation)
                .build()
        }
        if (clip.opacity < 0.995f) {
            effects += AlphaScale(clip.opacity.coerceIn(0.05f, 1f))
        }
        player.setVideoEffects(effects)
    }

    fun release() {
        mainHandler.removeCallbacksAndMessages(null)
        player.removeListener(listener)
        player.release()
        audioTrackPlayer.release()
    }
}

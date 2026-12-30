package com.example.engine

import androidx.media3.common.C
import androidx.media3.common.audio.AudioProcessor
import androidx.media3.common.audio.BaseAudioProcessor
import androidx.media3.common.util.UnstableApi
import com.example.data.model.AudioFxPreset
import java.nio.ByteBuffer
import java.nio.ByteOrder
import kotlin.math.PI
import kotlin.math.abs
import kotlin.math.cos
import kotlin.math.exp
import kotlin.math.max
import kotlin.math.pow
import kotlin.math.sin
import kotlin.math.tanh

/**
 * Thread-safe real-time 5-band peaking Equalizer + Concat-inspired Voice/Audio FX DSP processor.
 * Supports Voice Isolation (band-pass + smooth noise gate), Podcast, Telephone, Robot ring-mod,
 * and Echo feedback delay in both live ExoPlayer preview and MP4 export.
 */
@UnstableApi
class DanteEqualizerAudioProcessor : BaseAudioProcessor() {
    @Volatile private var bandsDb: FloatArray = floatArrayOf(0f, 0f, 0f, 0f, 0f)
    @Volatile private var dirty: Boolean = true
    @Volatile var gainDb: Float = 0f
    @Volatile var volumeScale: Float = 1f
    @Volatile var fadeInUs: Long = 0L
    @Volatile var fadeOutUs: Long = 0L
    @Volatile var clipDurationUs: Long = 0L
    @Volatile var audioFx: AudioFxPreset = AudioFxPreset.NORMAL

    private val filters = Array(5) { BiquadFilter() }
    private var configuredRate = 0
    private var configuredChannels = 0
    private var processedFrames: Long = 0L

    // Real-time DSP states for Voice Isolation / Telephone / Robot / Echo
    private val hpPrevIn = FloatArray(8)
    private val hpPrevOut = FloatArray(8)
    private val lpPrevOut = FloatArray(8)
    private var gateEnvelope = 1f
    private var ringPhase = 0.0
    private var echoBuffer: FloatArray = FloatArray(0)
    private var echoFrames = 0
    private var echoCursor = 0
    private var echoRate = 0
    private var echoChannels = 0

    fun setBandsDb(values: FloatArray) {
        val safe = FloatArray(5) { idx ->
            val v = values.getOrElse(idx) { 0f }
            if (v.isFinite()) v.coerceIn(-12f, 12f) else 0f
        }
        val current = bandsDb
        if (!safe.contentEquals(current)) {
            bandsDb = safe
            dirty = true
        }
    }

    override fun onConfigure(inputAudioFormat: AudioProcessor.AudioFormat): AudioProcessor.AudioFormat {
        return if (
            inputAudioFormat.encoding == C.ENCODING_PCM_16BIT &&
            inputAudioFormat.sampleRate > 0 &&
            inputAudioFormat.channelCount > 0
        ) {
            dirty = true
            processedFrames = 0L
            inputAudioFormat
        } else {
            AudioProcessor.AudioFormat.NOT_SET
        }
    }

    override fun onFlush() {
        resetDspState()
    }

    override fun onReset() {
        resetDspState()
        configuredRate = 0
        configuredChannels = 0
        echoBuffer = FloatArray(0)
        echoFrames = 0
        echoRate = 0
        echoChannels = 0
    }

    private fun resetDspState() {
        filters.forEach { it.reset() }
        hpPrevIn.fill(0f)
        hpPrevOut.fill(0f)
        lpPrevOut.fill(0f)
        gateEnvelope = 1f
        ringPhase = 0.0
        if (echoBuffer.isNotEmpty()) echoBuffer.fill(0f)
        echoCursor = 0
        processedFrames = 0L
    }

    override fun queueInput(inputBuffer: ByteBuffer) {
        val remaining = inputBuffer.remaining()
        if (remaining <= 0) return

        val channels = max(1, inputAudioFormat.channelCount.coerceIn(1, 8))
        val sampleRate = inputAudioFormat.sampleRate
        if (sampleRate <= 0) {
            val passthrough = replaceOutputBuffer(remaining)
            passthrough.put(inputBuffer)
            passthrough.flip()
            return
        }

        val currentBands = bandsDb
        val activeFx = audioFx
        if (dirty || sampleRate != configuredRate || channels != configuredChannels) {
            configureFilters(sampleRate, currentBands)
            configuredRate = sampleRate
            configuredChannels = channels
            dirty = false
        }

        if (activeFx == AudioFxPreset.ECHO && (echoRate != sampleRate || echoChannels != channels || echoBuffer.isEmpty())) {
            val delayFrames = (sampleRate * 0.19f).toInt().coerceIn(512, 16_384)
            echoFrames = delayFrames
            echoChannels = channels
            echoBuffer = FloatArray(delayFrames * channels)
            echoCursor = 0
            echoRate = sampleRate
        }

        val safeGainDb = gainDb.let { if (it.isFinite()) it.coerceIn(-18f, 18f) else 0f }
        val safeVol = volumeScale.let { if (it.isFinite()) it.coerceIn(0f, 1f) else 1f }
        val baseGain = 10.0.pow((safeGainDb / 20f).toDouble()).toFloat() * safeVol
        val hasEq = currentBands.any { it != 0f }
        val fadeInFrames = ((fadeInUs.coerceAtLeast(0L) * sampleRate) / 1_000_000L)
        val fadeOutFrames = ((fadeOutUs.coerceAtLeast(0L) * sampleRate) / 1_000_000L)
        val totalFrames = ((clipDurationUs.coerceAtLeast(0L) * sampleRate) / 1_000_000L)

        // Precompute one-pole filter coefficients for the active FX preset
        val hpAlpha = when (activeFx) {
            AudioFxPreset.VOICE_ISOLATE -> hpCoeff(sampleRate, 120f)
            AudioFxPreset.TELEPHONE -> hpCoeff(sampleRate, 320f)
            AudioFxPreset.PODCAST -> hpCoeff(sampleRate, 75f)
            else -> 0f
        }
        val lpAlpha = when (activeFx) {
            AudioFxPreset.VOICE_ISOLATE -> lpCoeff(sampleRate, 4800f)
            AudioFxPreset.TELEPHONE -> lpCoeff(sampleRate, 3300f)
            else -> 0f
        }
        val ringStep = (2.0 * PI * 155.0) / sampleRate.toDouble()

        inputBuffer.order(ByteOrder.LITTLE_ENDIAN)
        val evenBytes = remaining and 1.inv()
        val output = replaceOutputBuffer(evenBytes).order(ByteOrder.LITTLE_ENDIAN)
        var channel = 0
        var left = evenBytes
        while (left >= 2) {
            left -= 2
            var sample = inputBuffer.short / 32768f

            // 1. Apply Concat-inspired Voice / Audio FX DSP chain
            when (activeFx) {
                AudioFxPreset.NORMAL -> Unit
                AudioFxPreset.VOICE_ISOLATE -> {
                    val hp = hpAlpha * (hpPrevOut[channel] + sample - hpPrevIn[channel])
                    hpPrevIn[channel] = sample
                    hpPrevOut[channel] = if (hp.isFinite()) hp else 0f
                    val lp = lpPrevOut[channel] + lpAlpha * (hpPrevOut[channel] - lpPrevOut[channel])
                    lpPrevOut[channel] = if (lp.isFinite()) lp else 0f
                    // Update adaptive noise gate once per audio frame (keeps stereo balanced)
                    if (channel == 0) {
                        val level = abs(lpPrevOut[0])
                        val targetGate = if (level < 0.022f) 0.14f else 1.15f
                        val coeff = if (targetGate > gateEnvelope) 0.015f else 0.0018f
                        gateEnvelope += (targetGate - gateEnvelope) * coeff
                    }
                    sample = lpPrevOut[channel] * gateEnvelope
                }
                AudioFxPreset.PODCAST -> {
                    val hp = hpAlpha * (hpPrevOut[channel] + sample - hpPrevIn[channel])
                    hpPrevIn[channel] = sample
                    hpPrevOut[channel] = if (hp.isFinite()) hp else 0f
                    // Soft warmth compression + presence lift
                    sample = tanh((hpPrevOut[channel] * 1.45f).toDouble()).toFloat() * 0.92f
                }
                AudioFxPreset.TELEPHONE -> {
                    val hp = hpAlpha * (hpPrevOut[channel] + sample - hpPrevIn[channel])
                    hpPrevIn[channel] = sample
                    hpPrevOut[channel] = if (hp.isFinite()) hp else 0f
                    val lp = lpPrevOut[channel] + lpAlpha * (hpPrevOut[channel] - lpPrevOut[channel])
                    lpPrevOut[channel] = if (lp.isFinite()) lp else 0f
                    sample = tanh((lpPrevOut[channel] * 2.1f).toDouble()).toFloat() * 0.85f
                }
                AudioFxPreset.ROBOT -> {
                    val carrier = sin(ringPhase).toFloat()
                    sample = (sample * 0.35f) + (sample * carrier * 0.85f)
                    if (channel == 0) {
                        ringPhase += ringStep
                        if (ringPhase >= 2.0 * PI) ringPhase -= 2.0 * PI
                    }
                }
                AudioFxPreset.ECHO -> {
                    val buf = echoBuffer
                    val frames = echoFrames
                    if (frames > 0 && buf.size == frames * channels) {
                        val slot = echoCursor * channels + channel
                        val delayed = buf[slot]
                        val wet = (sample + delayed * 0.42f).coerceIn(-2f, 2f)
                        buf[slot] = wet * 0.82f
                        sample = (sample * 0.78f + delayed * 0.48f)
                        if (channel == channels - 1) {
                            echoCursor = (echoCursor + 1) % frames
                        }
                    }
                }
            }

            // 2. Apply 5-band Equalizer
            if (hasEq) {
                for (band in filters.indices) {
                    sample = filters[band].process(sample, channel)
                }
            }

            // 3. Apply Gain, Volume, Fade In / Out
            var fadeGain = 1f
            if (fadeInFrames > 0L && processedFrames < fadeInFrames) {
                fadeGain *= (processedFrames.toFloat() / fadeInFrames.toFloat()).coerceIn(0f, 1f)
            }
            if (fadeOutFrames > 0L && totalFrames > fadeOutFrames) {
                val remainingFrames = (totalFrames - processedFrames).coerceAtLeast(0L)
                if (remainingFrames < fadeOutFrames) {
                    fadeGain *= (remainingFrames.toFloat() / fadeOutFrames.toFloat()).coerceIn(0f, 1f)
                }
            }
            sample *= baseGain * fadeGain
            val safeSample = if (sample.isFinite()) sample else 0f
            val pcm = (safeSample * 32767f).toInt().coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt())
            output.putShort(pcm.toShort())
            channel = (channel + 1) % channels
            if (channel == 0) processedFrames++
        }
        // Discard trailing odd byte if malformed chunk arrived.
        if (inputBuffer.hasRemaining()) {
            inputBuffer.position(inputBuffer.limit())
        }
        output.flip()
    }

    private fun hpCoeff(sampleRate: Int, cutoffHz: Float): Float {
        val dt = 1.0 / sampleRate
        val rc = 1.0 / (2.0 * PI * cutoffHz)
        return (rc / (rc + dt)).toFloat().coerceIn(0.05f, 0.995f)
    }

    private fun lpCoeff(sampleRate: Int, cutoffHz: Float): Float {
        val x = (-2.0 * PI * cutoffHz / sampleRate)
        return (1.0 - exp(x)).toFloat().coerceIn(0.05f, 0.99f)
    }

    private fun configureFilters(sampleRate: Int, bands: FloatArray) {
        val centers = floatArrayOf(60f, 250f, 1000f, 4000f, 12000f)
        for (i in filters.indices) {
            filters[i].setPeaking(sampleRate.toFloat(), centers[i], 1.0f, bands.getOrElse(i) { 0f })
        }
    }
}

private class BiquadFilter {
    private var b0 = 1f
    private var b1 = 0f
    private var b2 = 0f
    private var a1 = 0f
    private var a2 = 0f
    private val z1 = FloatArray(8)
    private val z2 = FloatArray(8)

    fun setPeaking(sampleRate: Float, freq: Float, q: Float, gainDb: Float) {
        if (!gainDb.isFinite() || gainDb == 0f || sampleRate <= 0f) {
            b0 = 1f; b1 = 0f; b2 = 0f; a1 = 0f; a2 = 0f
            reset()
            return
        }
        val a = 10.0.pow((gainDb.coerceIn(-12f, 12f) / 40.0))
        val omega = 2.0 * PI * (freq.coerceIn(20f, sampleRate * 0.45f) / sampleRate)
        val sn = sin(omega)
        val cs = cos(omega)
        val alpha = sn / (2.0 * q.coerceAtLeast(0.1f))
        val a0 = 1.0 + alpha / a
        if (!a0.isFinite() || a0 == 0.0) {
            b0 = 1f; b1 = 0f; b2 = 0f; a1 = 0f; a2 = 0f
            reset()
            return
        }
        b0 = ((1.0 + alpha * a) / a0).toFloat()
        b1 = ((-2.0 * cs) / a0).toFloat()
        b2 = ((1.0 - alpha * a) / a0).toFloat()
        a1 = ((-2.0 * cs) / a0).toFloat()
        a2 = ((1.0 - alpha / a) / a0).toFloat()
    }

    fun process(input: Float, channel: Int): Float {
        val ch = channel.coerceIn(0, 7)
        val safeIn = if (input.isFinite()) input else 0f
        val out = b0 * safeIn + z1[ch]
        val nextZ1 = b1 * safeIn - a1 * out + z2[ch]
        val nextZ2 = b2 * safeIn - a2 * out
        return if (!out.isFinite() || !nextZ1.isFinite() || !nextZ2.isFinite()) {
            z1[ch] = 0f
            z2[ch] = 0f
            safeIn
        } else {
            z1[ch] = nextZ1
            z2[ch] = nextZ2
            out.coerceIn(-4f, 4f)
        }
    }

    fun reset() {
        z1.fill(0f)
        z2.fill(0f)
    }
}

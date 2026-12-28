package com.example.engine

import androidx.media3.common.C
import androidx.media3.common.audio.AudioProcessor
import androidx.media3.common.audio.BaseAudioProcessor
import androidx.media3.common.util.UnstableApi
import java.nio.ByteBuffer
import kotlin.math.PI
import kotlin.math.cos
import kotlin.math.max
import kotlin.math.pow
import kotlin.math.sin

/**
 * Real-time 5-band peaking Equalizer AudioProcessor.
 * FIXES Dante-cut audit bug: original EqualizerAudioProcessor only configured filters when
 * sampleRate/channelCount changed, so live EQ slider changes did nothing.
 * This version uses a dirty flag and recalculates biquad coefficients whenever bandsDb updates!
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

    private val filters = Array(5) { BiquadFilter() }
    private var configuredRate = 0
    private var configuredChannels = 0
    private var processedFrames: Long = 0L

    fun setBandsDb(values: FloatArray) {
        val safe = FloatArray(5) { idx -> values.getOrElse(idx) { 0f }.coerceIn(-12f, 12f) }
        if (!safe.contentEquals(bandsDb)) {
            bandsDb = safe
            dirty = true
        }
    }

    override fun onConfigure(inputAudioFormat: AudioProcessor.AudioFormat): AudioProcessor.AudioFormat {
        return if (inputAudioFormat.encoding == C.ENCODING_PCM_16BIT) {
            dirty = true
            processedFrames = 0L
            inputAudioFormat
        } else {
            AudioProcessor.AudioFormat.NOT_SET
        }
    }

    override fun onFlush() {
        filters.forEach { it.reset() }
        processedFrames = 0L
    }

    override fun queueInput(inputBuffer: ByteBuffer) {
        val channels = max(1, inputAudioFormat.channelCount)
        val sampleRate = max(1, inputAudioFormat.sampleRate)
        if (dirty || sampleRate != configuredRate || channels != configuredChannels) {
            configureFilters(sampleRate)
            configuredRate = sampleRate
            configuredChannels = channels
            dirty = false
        }
        val baseGain = 10.0.pow((gainDb / 20f).toDouble()).toFloat() * volumeScale.coerceIn(0f, 1f)
        val hasEq = bandsDb.any { it != 0f }
        val fadeInFrames = ((fadeInUs.coerceAtLeast(0L) * sampleRate) / 1_000_000L)
        val fadeOutFrames = ((fadeOutUs.coerceAtLeast(0L) * sampleRate) / 1_000_000L)
        val totalFrames = ((clipDurationUs.coerceAtLeast(0L) * sampleRate) / 1_000_000L)
        val output = replaceOutputBuffer(inputBuffer.remaining())
        var channel = 0
        while (inputBuffer.remaining() >= 2) {
            var sample = inputBuffer.short / 32768f
            if (hasEq) {
                for (band in filters.indices) {
                    sample = filters[band].process(sample, channel)
                }
            }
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
            val pcm = (sample * 32767f).toInt().coerceIn(Short.MIN_VALUE.toInt(), Short.MAX_VALUE.toInt())
            output.putShort(pcm.toShort())
            channel = (channel + 1) % channels
            if (channel == 0) processedFrames++
        }
        output.flip()
    }

    private fun configureFilters(sampleRate: Int) {
        val centers = floatArrayOf(60f, 250f, 1000f, 4000f, 12000f)
        val current = bandsDb
        for (i in filters.indices) {
            filters[i].setPeaking(sampleRate.toFloat(), centers[i], 1.0f, current.getOrElse(i) { 0f })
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
        if (gainDb == 0f || sampleRate <= 0f) {
            b0 = 1f; b1 = 0f; b2 = 0f; a1 = 0f; a2 = 0f
            return
        }
        val a = 10.0.pow((gainDb / 40.0))
        val omega = 2.0 * PI * (freq.coerceIn(20f, sampleRate * 0.45f) / sampleRate)
        val sn = sin(omega)
        val cs = cos(omega)
        val alpha = sn / (2.0 * q.coerceAtLeast(0.1f))
        val a0 = 1.0 + alpha / a
        b0 = ((1.0 + alpha * a) / a0).toFloat()
        b1 = ((-2.0 * cs) / a0).toFloat()
        b2 = ((1.0 - alpha * a) / a0).toFloat()
        a1 = ((-2.0 * cs) / a0).toFloat()
        a2 = ((1.0 - alpha / a) / a0).toFloat()
    }

    fun process(input: Float, channel: Int): Float {
        val ch = channel.coerceIn(0, 7)
        val out = b0 * input + z1[ch]
        z1[ch] = b1 * input - a1 * out + z2[ch]
        z2[ch] = b2 * input - a2 * out
        return out
    }

    fun reset() {
        z1.fill(0f)
        z2.fill(0f)
    }
}

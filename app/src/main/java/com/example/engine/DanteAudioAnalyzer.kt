package com.example.engine

import android.content.Context
import android.media.AudioFormat
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.net.Uri
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import java.nio.ByteOrder
import kotlin.math.abs
import kotlin.math.max
import kotlin.math.min
import kotlin.math.roundToInt
import kotlin.math.sqrt

data class BeatAnalysisResult(
    val bpm: Int,
    val beatTimelineUs: List<Long>,
)

data class ActiveSpeechRange(
    val sourceStartUs: Long,
    val sourceEndUs: Long,
)

/**
 * 100% offline local PCM audio analyzer (inspired by Concat's beat-sync & pause removal).
 * Uses Android's built-in MediaExtractor + MediaCodec with zero extra APK binaries:
 * - Onset-flux beat detection -> estimates BPM & produces snap-ready timeline markers.
 * - Adaptive RMS silence detection -> locates dead-air pauses for automatic ripple-trimming.
 */
object DanteAudioAnalyzer {
    private const val WINDOW_MS = 25L
    private const val MAX_ANALYZE_SECONDS = 120L

    suspend fun detectBeats(
        context: Context,
        uriString: String,
        clipStartTimelineUs: Long,
        inUs: Long,
        outUs: Long,
        clipDurationUs: Long,
        speed: Float = 1f,
    ): Result<BeatAnalysisResult> = withContext(Dispatchers.IO) {
        val safeSpeed = speed.coerceIn(0.25f, 4f)
        val envelopeRes = extractRmsEnvelope(context.applicationContext, uriString, inUs, outUs, clipDurationUs, safeSpeed)
        val env = envelopeRes.getOrElse { return@withContext Result.failure(it) }
        if (env.energies.size < 16) {
            return@withContext Result.failure(IllegalStateException("Audio terlalu pendek untuk mendeteksi beat."))
        }

        // Compute positive spectral-energy flux between consecutive 25ms windows
        val flux = FloatArray(env.energies.size)
        for (i in 1 until env.energies.size) {
            val diff = env.energies[i] - env.energies[i - 1]
            flux[i] = if (diff > 0f) diff else 0f
        }

        // Adaptive moving-average threshold (±8 windows = ~400ms context)
        val radius = 8
        val minSpacingWindows = max(1, (260L / WINDOW_MS).toInt()) // max ~230 BPM
        val meanFlux = flux.average().toFloat()
        val rawPeakIndices = mutableListOf<Int>()
        var lastPeak = -minSpacingWindows

        for (i in 1 until flux.size - 1) {
            val lo = max(0, i - radius)
            val hi = min(flux.size - 1, i + radius)
            var sum = 0f
            var count = 0
            for (j in lo..hi) {
                sum += flux[j]
                count++
            }
            val localMean = if (count > 0) sum / count else 0f
            val threshold = max(localMean * 1.65f, meanFlux * 1.35f)
            if (flux[i] > threshold &&
                flux[i] >= flux[i - 1] &&
                flux[i] >= flux[i + 1] &&
                i - lastPeak >= minSpacingWindows
            ) {
                rawPeakIndices += i
                lastPeak = i
            }
        }

        if (rawPeakIndices.isEmpty()) {
            return@withContext Result.failure(IllegalStateException("Tidak ditemukan ketukan musik yang cukup jelas pada klip ini."))
        }

        // Estimate BPM from median inter-beat interval (folded into 65..195 BPM range)
        val intervalsMs = mutableListOf<Long>()
        for (i in 1 until rawPeakIndices.size) {
            val dt = (rawPeakIndices[i] - rawPeakIndices[i - 1]) * WINDOW_MS
            if (dt in 250L..2_000L) intervalsMs += dt
        }
        val bpm = if (intervalsMs.isNotEmpty()) {
            val sorted = intervalsMs.sorted()
            var medianMs = sorted[sorted.size / 2].toFloat()
            while (medianMs > 950f) medianMs /= 2f
            while (medianMs < 305f) medianMs *= 2f
            (60_000f / medianMs).roundToInt().coerceIn(60, 200)
        } else {
            120
        }

        val beatTimelineUs = rawPeakIndices.mapNotNull { idx ->
            val sourceOffsetUs = idx * WINDOW_MS * 1000L
            val timelineUs = clipStartTimelineUs + (sourceOffsetUs / safeSpeed).toLong()
            if (timelineUs in clipStartTimelineUs..(clipStartTimelineUs + clipDurationUs)) timelineUs else null
        }.take(160)

        Result.success(BeatAnalysisResult(bpm = bpm, beatTimelineUs = beatTimelineUs))
    }

    suspend fun detectActiveSpeechRanges(
        context: Context,
        uriString: String,
        inUs: Long,
        outUs: Long,
        clipDurationUs: Long,
        speed: Float = 1f,
        minSilenceUs: Long = 550_000L,
        paddingUs: Long = 160_000L,
    ): Result<List<ActiveSpeechRange>> = withContext(Dispatchers.IO) {
        val safeSpeed = speed.coerceIn(0.25f, 4f)
        val env = extractRmsEnvelope(context.applicationContext, uriString, inUs, outUs, clipDurationUs, safeSpeed)
            .getOrElse { return@withContext Result.failure(it) }
        if (env.energies.size < 12) {
            return@withContext Result.failure(IllegalStateException("Audio terlalu pendek untuk dipotong otomatis."))
        }

        val sorted = env.energies.sortedArray()
        val noiseFloor = sorted[(sorted.size * 0.20f).toInt().coerceIn(0, sorted.lastIndex)]
        val peak = sorted[(sorted.size * 0.95f).toInt().coerceIn(0, sorted.lastIndex)]
        if (peak <= 0.008f) {
            return@withContext Result.failure(IllegalStateException("Audio klip hampir seluruhnya hening."))
        }
        val speechThreshold = max(0.018f, noiseFloor * 2.2f + (peak - noiseFloor) * 0.14f)

        val windowUs = WINDOW_MS * 1000L
        val rawActive = mutableListOf<LongRange>()
        var inSpeech = false
        var startIdx = 0
        for (i in env.energies.indices) {
            val loud = env.energies[i] >= speechThreshold
            if (loud && !inSpeech) {
                inSpeech = true
                startIdx = i
            } else if (!loud && inSpeech) {
                inSpeech = false
                val s = (env.startSourceUs + startIdx * windowUs - paddingUs).coerceAtLeast(env.startSourceUs)
                val e = (env.startSourceUs + i * windowUs + paddingUs).coerceAtMost(env.endSourceUs)
                if (e - s >= 120_000L) rawActive += s..e
            }
        }
        if (inSpeech) {
            val s = (env.startSourceUs + startIdx * windowUs - paddingUs).coerceAtLeast(env.startSourceUs)
            val e = env.endSourceUs
            if (e - s >= 120_000L) rawActive += s..e
        }

        if (rawActive.isEmpty()) {
            return@withContext Result.failure(IllegalStateException("Tidak terdeteksi suara aktif di atas ambang hening."))
        }

        // Merge speech regions separated by pauses shorter than minSilenceUs
        val merged = mutableListOf<ActiveSpeechRange>()
        var curStart = rawActive.first().first
        var curEnd = rawActive.first().last
        for (i in 1 until rawActive.size) {
            val next = rawActive[i]
            if (next.first - curEnd < minSilenceUs) {
                curEnd = max(curEnd, next.last)
            } else {
                merged += ActiveSpeechRange(curStart, curEnd)
                curStart = next.first
                curEnd = next.last
            }
        }
        merged += ActiveSpeechRange(curStart, curEnd)

        Result.success(merged)
    }

    /**
     * Finds the highest-energy spoken/action highlight window inside a longer video/audio clip
     * so Long-to-Shorts automatically reframes to 9:16 and trims to the most engaging section.
     */
    suspend fun findTopHighlightRange(
        context: Context,
        uriString: String,
        inUs: Long,
        outUs: Long,
        clipDurationUs: Long,
        targetDurationUs: Long,
        speed: Float = 1f,
    ): Result<ActiveSpeechRange> = withContext(Dispatchers.IO) {
        val safeSpeed = speed.coerceIn(0.25f, 4f)
        val env = extractRmsEnvelope(context.applicationContext, uriString, inUs, outUs, clipDurationUs, safeSpeed)
            .getOrElse { return@withContext Result.failure(it) }
        val targetSourceUs = (targetDurationUs * safeSpeed).toLong().coerceAtLeast(3_000_000L)
        val windowCount = (targetSourceUs / (WINDOW_MS * 1000L)).toInt().coerceAtLeast(4)
        if (env.energies.size <= windowCount) {
            return@withContext Result.success(ActiveSpeechRange(env.startSourceUs, env.endSourceUs))
        }
        var sum = 0.0
        for (i in 0 until windowCount) sum += env.energies[i]
        var bestSum = sum
        var bestStartIdx = 0
        for (i in windowCount until env.energies.size) {
            sum += env.energies[i] - env.energies[i - windowCount]
            if (sum > bestSum) {
                bestSum = sum
                bestStartIdx = i - windowCount + 1
            }
        }
        val windowUs = WINDOW_MS * 1000L
        val startSrc = (env.startSourceUs + bestStartIdx * windowUs).coerceAtLeast(env.startSourceUs)
        val endSrc = (startSrc + targetSourceUs).coerceAtMost(env.endSourceUs)
        Result.success(ActiveSpeechRange(startSrc, endSrc))
    }

    private data class RmsEnvelope(
        val energies: FloatArray,
        val startSourceUs: Long,
        val endSourceUs: Long,
    )

    private fun extractRmsEnvelope(
        context: Context,
        uriString: String,
        inUs: Long,
        outUs: Long,
        clipDurationUs: Long,
        speed: Float,
    ): Result<RmsEnvelope> {
        val safeStartUs = inUs.coerceAtLeast(0L)
        val rawSpanUs = (clipDurationUs * speed).toLong().coerceAtLeast(500_000L)
        val maxSpanUs = min(rawSpanUs, MAX_ANALYZE_SECONDS * 1_000_000L)
        val safeEndUs = if (outUs > safeStartUs) min(outUs, safeStartUs + maxSpanUs) else safeStartUs + maxSpanUs

        val extractor = MediaExtractor()
        var codec: MediaCodec? = null
        return try {
            extractor.setDataSource(context, Uri.parse(uriString), null)
            var audioTrackIndex = -1
            var format: MediaFormat? = null
            for (i in 0 until extractor.trackCount) {
                val f = extractor.getTrackFormat(i)
                val mime = f.getString(MediaFormat.KEY_MIME).orEmpty()
                if (mime.startsWith("audio/")) {
                    audioTrackIndex = i
                    format = f
                    break
                }
            }
            if (audioTrackIndex < 0 || format == null) {
                return Result.failure(IllegalStateException("Klip ini tidak memiliki trek audio."))
            }

            val mime = format.getString(MediaFormat.KEY_MIME).orEmpty()
            var outSampleRate = if (format.containsKey(MediaFormat.KEY_SAMPLE_RATE)) format.getInteger(MediaFormat.KEY_SAMPLE_RATE).coerceIn(8_000, 192_000) else 44_100
            var outChannels = if (format.containsKey(MediaFormat.KEY_CHANNEL_COUNT)) format.getInteger(MediaFormat.KEY_CHANNEL_COUNT).coerceIn(1, 8) else 1
            var isFloatPcm = format.containsKey(MediaFormat.KEY_PCM_ENCODING) &&
                format.getInteger(MediaFormat.KEY_PCM_ENCODING) == AudioFormat.ENCODING_PCM_FLOAT
            var samplesPerWindow = max(128, (outSampleRate * WINDOW_MS / 1000L).toInt())

            extractor.selectTrack(audioTrackIndex)
            if (safeStartUs > 0L) {
                extractor.seekTo(safeStartUs, MediaExtractor.SEEK_TO_PREVIOUS_SYNC)
            }

            codec = MediaCodec.createDecoderByType(mime)
            codec.configure(format, null, null, 0)
            codec.start()

            val energies = ArrayList<Float>(1024)
            var winSumSq = 0.0
            var winSamples = 0
            val info = MediaCodec.BufferInfo()
            var inputDone = false
            var outputDone = false
            var lastPtsUs = safeStartUs
            var tryAgainCount = 0

            while (!outputDone) {
                if (!inputDone) {
                    val inIdx = codec.dequeueInputBuffer(10_000L)
                    if (inIdx >= 0) {
                        val inBuf = codec.getInputBuffer(inIdx)
                        if (inBuf != null) {
                            val sampleSize = extractor.readSampleData(inBuf, 0)
                            val pts = extractor.sampleTime
                            if (sampleSize < 0 || pts > safeEndUs) {
                                codec.queueInputBuffer(inIdx, 0, 0, 0L, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                                inputDone = true
                            } else {
                                codec.queueInputBuffer(inIdx, 0, sampleSize, pts, 0)
                                extractor.advance()
                            }
                        }
                    }
                }

                val outIdx = codec.dequeueOutputBuffer(info, 10_000L)
                when {
                    outIdx == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                        tryAgainCount = 0
                        val outFmt = codec.outputFormat
                        if (outFmt.containsKey(MediaFormat.KEY_SAMPLE_RATE)) {
                            outSampleRate = outFmt.getInteger(MediaFormat.KEY_SAMPLE_RATE).coerceIn(8_000, 192_000)
                        }
                        if (outFmt.containsKey(MediaFormat.KEY_CHANNEL_COUNT)) {
                            outChannels = outFmt.getInteger(MediaFormat.KEY_CHANNEL_COUNT).coerceIn(1, 8)
                        }
                        isFloatPcm = outFmt.containsKey(MediaFormat.KEY_PCM_ENCODING) &&
                            outFmt.getInteger(MediaFormat.KEY_PCM_ENCODING) == AudioFormat.ENCODING_PCM_FLOAT
                        samplesPerWindow = max(128, (outSampleRate * WINDOW_MS / 1000L).toInt())
                    }
                    outIdx >= 0 -> {
                        tryAgainCount = 0
                        val outBuf = codec.getOutputBuffer(outIdx)
                        if (outBuf != null && info.size > 0 && info.presentationTimeUs >= safeStartUs) {
                            lastPtsUs = min(safeEndUs, info.presentationTimeUs)
                            val safeOffset = info.offset.coerceIn(0, outBuf.capacity())
                            val safeLimit = (info.offset + info.size).coerceIn(safeOffset, outBuf.capacity())
                            outBuf.position(safeOffset)
                            outBuf.limit(safeLimit)
                            outBuf.order(ByteOrder.LITTLE_ENDIAN)

                            val frameStride = if (isFloatPcm) 4 * outChannels else 2 * outChannels
                            while (outBuf.remaining() >= frameStride) {
                                var mono = 0f
                                for (c in 0 until outChannels) {
                                    mono += if (isFloatPcm) outBuf.float else outBuf.short / 32768f
                                }
                                mono = (mono / outChannels).let { if (it.isFinite()) abs(it) else 0f }
                                winSumSq += (mono * mono).toDouble()
                                winSamples++
                                if (winSamples >= samplesPerWindow) {
                                    energies += sqrt(winSumSq / winSamples).toFloat()
                                    winSumSq = 0.0
                                    winSamples = 0
                                }
                            }
                        }
                        codec.releaseOutputBuffer(outIdx, false)
                        if ((info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0 || info.presentationTimeUs > safeEndUs) {
                            outputDone = true
                        }
                    }
                    outIdx == MediaCodec.INFO_TRY_AGAIN_LATER -> {
                        tryAgainCount++
                        if (inputDone && tryAgainCount >= 20) outputDone = true
                        if (tryAgainCount >= 200) outputDone = true
                    }
                }
            }
            if (winSamples > 0) {
                energies += sqrt(winSumSq / winSamples).toFloat()
            }
            Result.success(RmsEnvelope(energies.toFloatArray(), safeStartUs, max(safeStartUs + 100_000L, lastPtsUs)))
        } catch (e: Exception) {
            Result.failure(e)
        } finally {
            runCatching { codec?.stop() }
            runCatching { codec?.release() }
            runCatching { extractor.release() }
        }
    }
}

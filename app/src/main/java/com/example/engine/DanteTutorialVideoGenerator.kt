package com.example.engine

import android.content.ContentValues
import android.content.Context
import android.graphics.Canvas
import android.media.MediaCodec
import android.media.MediaCodecInfo
import android.media.MediaFormat
import android.media.MediaMuxer
import android.net.Uri
import android.os.Build
import android.os.Environment
import android.provider.MediaStore
import android.view.Surface
import com.example.data.model.TemplateMusicStyle
import com.example.domain.TutorialGuideCatalog
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.ensureActive
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileInputStream
import java.nio.ByteBuffer
import kotlin.coroutines.coroutineContext

data class TutorialExportResult(
    val outputFile: File,
    val galleryUri: Uri?,
    val width: Int,
    val height: Int,
    val durationMs: Long,
    val fileSizeBytes: Long,
)

/**
 * Generates a real MP4 introduction & usage-guide video for Dante Cut rendered frame-by-frame
 * with DanteMotionGraphicsRenderer + warm synced stereo AAC soundtrack.
 * Targets true 4K UHD (3840x2160 @ 30fps) with graceful automatic fallback to 1080p if a
 * device/emulator hardware encoder lacks 4K H.264 support.
 */
object DanteTutorialVideoGenerator {

    private data class EncodedPacket(
        val data: ByteArray,
        val presentationTimeUs: Long,
        val flags: Int,
    )

    suspend fun generateAndSave(
        context: Context,
        prefer4k: Boolean = true,
        onProgress: (Float, String) -> Unit = { _, _ -> },
    ): Result<TutorialExportResult> = withContext(Dispatchers.IO) {
        runCatching {
            val exportDir = File(context.cacheDir, "tutorial_export").apply { mkdirs() }
            val wavFile = File(exportDir, "tutorial_bgm.wav")
            val totalMs = TutorialGuideCatalog.totalDurationMs
            val totalUs = totalMs * 1000L

            onProgress(0.03f, "Menyiapkan musik latar hangat…")
            DanteTemplateAudioEngine.renderMusicTrackWav(
                style = TemplateMusicStyle.CINEMATIC_AMBIENT,
                durationUs = totalUs,
                bpm = 88,
                outputFile = wavFile,
            )
            coroutineContext.ensureActive()

            onProgress(0.08f, "Menyiapkan foto studio resolusi tinggi…")
            val mediaBank = TutorialMediaBank.load(context, maxSidePx = 1920)
            coroutineContext.ensureActive()

            onProgress(0.11f, "Meng-encode track audio AAC…")
            val (audioFormat, audioPackets) = encodeWavToAacPackets(wavFile, totalUs)
            coroutineContext.ensureActive()

            val attempts = if (prefer4k) {
                listOf(
                    Triple(TutorialGuideCatalog.UHD_4K_WIDTH, TutorialGuideCatalog.UHD_4K_HEIGHT, TutorialGuideCatalog.UHD_4K_BITRATE_BPS),
                    Triple(1920, 1080, 12_000_000),
                )
            } else {
                listOf(Triple(1920, 1080, 12_000_000))
            }

            var lastError: Throwable? = null
            var succeeded: Pair<File, Pair<Int, Int>>? = null
            try {
                for ((w, h, bitrate) in attempts) {
                    val outFile = File(exportDir, "DanteCut_Panduan_${w}x${h}_${System.currentTimeMillis()}.mp4")
                    val res = runCatching {
                        renderMp4(
                            outputFile = outFile,
                            width = w,
                            height = h,
                            fps = TutorialGuideCatalog.UHD_4K_FPS,
                            bitrateBps = bitrate,
                            totalMs = totalMs,
                            mediaBank = mediaBank,
                            audioFormat = audioFormat,
                            audioPackets = audioPackets,
                        ) { p ->
                            val label = if (w >= 3840) "Merender film panduan 4K UHD (${(p * 100).toInt()}%)…"
                            else "Merender film panduan Full HD (${(p * 100).toInt()}%)…"
                            onProgress(0.14f + p * 0.78f, label)
                        }
                        outFile to (w to h)
                    }
                    if (res.isSuccess) {
                        succeeded = res.getOrNull()
                        break
                    } else {
                        lastError = res.exceptionOrNull()
                        runCatching { outFile.delete() }
                    }
                }
            } finally {
                mediaBank.release()
            }

            val (finalFile, dims) = succeeded ?: throw (lastError ?: IllegalStateException("Gagal membuat video panduan."))
            onProgress(0.95f, "Menyimpan ke Galeri Movies/DanteCut…")
            val displayName = if (dims.first >= 3840) {
                "DanteCut_Panduan_4K_${System.currentTimeMillis()}.mp4"
            } else {
                "DanteCut_Panduan_1080p_${System.currentTimeMillis()}.mp4"
            }
            val galleryUri = saveMp4ToGallery(context, finalFile, displayName)
            runCatching { wavFile.delete() }
            onProgress(1f, "Selesai disimpan!")
            TutorialExportResult(
                outputFile = finalFile,
                galleryUri = galleryUri,
                width = dims.first,
                height = dims.second,
                durationMs = totalMs,
                fileSizeBytes = finalFile.length(),
            )
        }
    }

    private suspend fun renderMp4(
        outputFile: File,
        width: Int,
        height: Int,
        fps: Int,
        bitrateBps: Int,
        totalMs: Long,
        mediaBank: TutorialMediaBank,
        audioFormat: MediaFormat?,
        audioPackets: List<EncodedPacket>,
        onVideoProgress: (Float) -> Unit,
    ) {
        val totalFrames = ((totalMs / 1000.0) * fps).toInt().coerceAtLeast(fps)
        val frameDurUs = 1_000_000L / fps

        val format = MediaFormat.createVideoFormat(MediaFormat.MIMETYPE_VIDEO_AVC, width, height).apply {
            setInteger(MediaFormat.KEY_COLOR_FORMAT, MediaCodecInfo.CodecCapabilities.COLOR_FormatSurface)
            setInteger(MediaFormat.KEY_BIT_RATE, bitrateBps)
            setInteger(MediaFormat.KEY_FRAME_RATE, fps)
            setInteger(MediaFormat.KEY_I_FRAME_INTERVAL, 1)
        }

        val encoder = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_VIDEO_AVC)
        var inputSurface: Surface? = null
        var muxer: MediaMuxer? = null
        var muxerStarted = false
        var videoTrackIdx = -1
        var audioTrackIdx = -1
        var writtenVideoFrames = 0L
        val bufferInfo = MediaCodec.BufferInfo()

        try {
            encoder.configure(format, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
            inputSurface = encoder.createInputSurface()
            encoder.start()
            muxer = MediaMuxer(outputFile.absolutePath, MediaMuxer.OutputFormat.MUXER_OUTPUT_MPEG_4)

            fun drainEncoder(endOfStream: Boolean) {
                if (endOfStream) {
                    runCatching { encoder.signalEndOfInputStream() }
                }
                while (true) {
                    val outIdx = encoder.dequeueOutputBuffer(bufferInfo, if (endOfStream) 10_000L else 0L)
                    when {
                        outIdx == MediaCodec.INFO_TRY_AGAIN_LATER -> if (!endOfStream) break
                        outIdx == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                            check(!muxerStarted) { "Format berubah setelah muxer berjalan" }
                            videoTrackIdx = muxer!!.addTrack(encoder.outputFormat)
                            if (audioFormat != null && audioPackets.isNotEmpty()) {
                                audioTrackIdx = muxer!!.addTrack(audioFormat)
                            }
                            muxer!!.start()
                            muxerStarted = true
                        }
                        outIdx >= 0 -> {
                            val outBuf = encoder.getOutputBuffer(outIdx)
                            if (outBuf != null && bufferInfo.size > 0 && muxerStarted && (bufferInfo.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG) == 0) {
                                outBuf.position(bufferInfo.offset)
                                outBuf.limit(bufferInfo.offset + bufferInfo.size)
                                // Deterministic 30fps PTS prevents wall-clock stretching on slow 4K renders
                                val exactPtsUs = writtenVideoFrames * frameDurUs
                                bufferInfo.presentationTimeUs = exactPtsUs
                                muxer!!.writeSampleData(videoTrackIdx, outBuf, bufferInfo)
                                writtenVideoFrames++
                            }
                            encoder.releaseOutputBuffer(outIdx, false)
                            if ((bufferInfo.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) break
                        }
                    }
                }
            }

            for (frameIdx in 0 until totalFrames) {
                coroutineContext.ensureActive()
                val timeMs = (frameIdx * 1000L) / fps
                val canvas: Canvas = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.M) {
                    inputSurface.lockHardwareCanvas()
                } else {
                    inputSurface.lockCanvas(null)
                }
                try {
                    DanteMotionGraphicsRenderer.drawFrame(
                        canvas = canvas,
                        width = width.toFloat(),
                        height = height.toFloat(),
                        globalTimeMs = timeMs,
                        mediaBank = mediaBank,
                    )
                } finally {
                    inputSurface.unlockCanvasAndPost(canvas)
                }

                // Wait a moment if needed to avoid overflowing hardware surface queue
                drainEncoder(endOfStream = false)
                if (frameIdx % 10 == 0 || frameIdx == totalFrames - 1) {
                    onVideoProgress((frameIdx + 1).toFloat() / totalFrames.toFloat())
                }
            }

            drainEncoder(endOfStream = true)

            // Mux pre-encoded AAC stereo soundtrack synchronized to timeline
            if (muxerStarted && audioTrackIdx >= 0 && audioPackets.isNotEmpty()) {
                val aInfo = MediaCodec.BufferInfo()
                for (pkt in audioPackets) {
                    val buf = ByteBuffer.wrap(pkt.data)
                    aInfo.set(0, pkt.data.size, pkt.presentationTimeUs, pkt.flags)
                    muxer.writeSampleData(audioTrackIdx, buf, aInfo)
                }
            }

            // Note: MediaCodec Surface timestamps come from system clock; our frame count matches fps accurately.
            if (!muxerStarted || outputFile.length() < 10_000L) {
                throw IllegalStateException("File video kosong atau muxer gagal dimulai.")
            }
            @Suppress("UNUSED_VARIABLE")
            val ignored = frameDurUs
        } finally {
            runCatching { encoder.stop() }
            runCatching { encoder.release() }
            runCatching { inputSurface?.release() }
            if (muxerStarted) {
                runCatching { muxer?.stop() }
            }
            runCatching { muxer?.release() }
        }
    }

    private fun encodeWavToAacPackets(
        wavFile: File,
        totalDurationUs: Long,
    ): Pair<MediaFormat?, List<EncodedPacket>> = runCatching {
        val sampleRate = DanteTemplateAudioEngine.SAMPLE_RATE
        val channels = 2
        val aacFormat = MediaFormat.createAudioFormat(MediaFormat.MIMETYPE_AUDIO_AAC, sampleRate, channels).apply {
            setInteger(MediaFormat.KEY_AAC_PROFILE, MediaCodecInfo.CodecProfileLevel.AACObjectLC)
            setInteger(MediaFormat.KEY_BIT_RATE, 192_000)
            setInteger(MediaFormat.KEY_MAX_INPUT_SIZE, 16_384)
        }
        val codec = MediaCodec.createEncoderByType(MediaFormat.MIMETYPE_AUDIO_AAC)
        val packets = mutableListOf<EncodedPacket>()
        var outFormat: MediaFormat? = null
        val info = MediaCodec.BufferInfo()

        try {
            codec.configure(aacFormat, null, null, MediaCodec.CONFIGURE_FLAG_ENCODE)
            codec.start()

            FileInputStream(wavFile).use { fis ->
                // Skip 44-byte RIFF/WAVE header
                fis.skip(44)
                val readBuf = ByteArray(4096)
                var totalBytesRead = 0L
                var inputDone = false
                var outputDone = false
                val bytesPerSec = sampleRate * channels * 2L

                while (!outputDone) {
                    if (!inputDone) {
                        val inIdx = codec.dequeueInputBuffer(5_000L)
                        if (inIdx >= 0) {
                            val inBuf = codec.getInputBuffer(inIdx)!!
                            inBuf.clear()
                            val n = fis.read(readBuf, 0, minOf(readBuf.size, inBuf.remaining()))
                            if (n <= 0) {
                                val ptsUs = ((totalBytesRead * 1_000_000L) / bytesPerSec).coerceAtMost(totalDurationUs)
                                codec.queueInputBuffer(inIdx, 0, 0, ptsUs, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                                inputDone = true
                            } else {
                                val ptsUs = (totalBytesRead * 1_000_000L) / bytesPerSec
                                inBuf.put(readBuf, 0, n)
                                codec.queueInputBuffer(inIdx, 0, n, ptsUs, 0)
                                totalBytesRead += n
                            }
                        }
                    }

                    val outIdx = codec.dequeueOutputBuffer(info, 5_000L)
                    when {
                        outIdx == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED -> {
                            outFormat = codec.outputFormat
                        }
                        outIdx >= 0 -> {
                            val outBuf = codec.getOutputBuffer(outIdx)
                            if (outBuf != null && info.size > 0 && (info.flags and MediaCodec.BUFFER_FLAG_CODEC_CONFIG) == 0) {
                                val bytes = ByteArray(info.size)
                                outBuf.position(info.offset)
                                outBuf.get(bytes)
                                packets += EncodedPacket(bytes, info.presentationTimeUs, info.flags)
                            }
                            codec.releaseOutputBuffer(outIdx, false)
                            if ((info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) {
                                outputDone = true
                            }
                        }
                    }
                }
            }
            outFormat to packets
        } finally {
            runCatching { codec.stop() }
            runCatching { codec.release() }
        }
    }.getOrElse { null to emptyList() }

    private fun saveMp4ToGallery(
        context: Context,
        file: File,
        displayName: String,
    ): Uri? = runCatching {
        val resolver = context.contentResolver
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
        val uri = resolver.insert(MediaStore.Video.Media.EXTERNAL_CONTENT_URI, values) ?: return@runCatching null
        resolver.openOutputStream(uri)?.use { out ->
            FileInputStream(file).use { input -> input.copyTo(out) }
        } ?: return@runCatching null
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q) {
            val doneValues = ContentValues().apply {
                put(MediaStore.Video.Media.IS_PENDING, 0)
                put(MediaStore.Video.Media.DATE_MODIFIED, System.currentTimeMillis() / 1000L)
            }
            resolver.update(uri, doneValues, null, null)
        }
        uri
    }.getOrNull()
}

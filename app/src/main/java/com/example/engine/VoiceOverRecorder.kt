package com.example.engine

import android.content.Context
import android.media.MediaRecorder
import android.os.Build
import java.io.File

/**
 * Manual Start/Stop voice-over recorder with leak-safe MediaRecorder cleanup.
 */
class VoiceOverRecorder(private val context: Context) {
    private var recorder: MediaRecorder? = null
    private var currentFile: File? = null
    private var startTimeMs: Long = 0L

    val isRecording: Boolean get() = recorder != null

    fun start(): File {
        stopAndDiscard()
        val dir = File(context.filesDir, "dante_voiceovers").apply { mkdirs() }
        val output = File(dir, "vo_${System.currentTimeMillis()}.m4a")
        val mr = if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
            MediaRecorder(context)
        } else {
            @Suppress("DEPRECATION")
            MediaRecorder()
        }
        try {
            mr.setAudioSource(MediaRecorder.AudioSource.MIC)
            mr.setOutputFormat(MediaRecorder.OutputFormat.MPEG_4)
            mr.setAudioEncoder(MediaRecorder.AudioEncoder.AAC)
            mr.setAudioEncodingBitRate(128_000)
            mr.setAudioSamplingRate(44_100)
            mr.setOutputFile(output.absolutePath)
            mr.prepare()
            mr.start()
        } catch (e: Exception) {
            runCatching { mr.release() }
            runCatching { if (output.exists()) output.delete() }
            throw e
        }
        recorder = mr
        currentFile = output
        startTimeMs = System.currentTimeMillis()
        return output
    }

    fun stop(): Pair<File, Long>? {
        val mr = recorder ?: return null
        val file = currentFile ?: return null
        val durationMs = (System.currentTimeMillis() - startTimeMs).coerceAtLeast(500L)
        recorder = null
        currentFile = null
        val stopOk = runCatching { mr.stop() }.isSuccess
        runCatching { mr.release() }
        return if (stopOk && file.exists() && file.length() > 0L) {
            file to (durationMs * 1000L)
        } else {
            runCatching { if (file.exists()) file.delete() }
            null
        }
    }

    fun stopAndDiscard() {
        val mr = recorder
        val file = currentFile
        recorder = null
        currentFile = null
        runCatching { mr?.stop() }
        runCatching { mr?.release() }
        file?.let { if (it.exists()) it.delete() }
    }
}

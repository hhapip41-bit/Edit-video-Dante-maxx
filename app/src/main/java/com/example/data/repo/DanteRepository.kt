package com.example.data.repo

import android.content.Context
import android.content.Intent
import android.media.AudioFormat
import android.media.MediaCodec
import android.media.MediaExtractor
import android.media.MediaFormat
import android.media.MediaMetadataRetriever
import android.net.Uri
import android.os.Build
import android.provider.OpenableColumns
import androidx.datastore.preferences.core.booleanPreferencesKey
import androidx.datastore.preferences.core.edit
import androidx.datastore.preferences.core.intPreferencesKey
import androidx.datastore.preferences.preferencesDataStore
import com.example.data.db.ClipEntity
import com.example.data.db.DanteDatabase
import com.example.data.db.ExportJobEntity
import com.example.data.db.KeyframeEntity
import com.example.data.db.MarkerEntity
import com.example.data.db.MediaAssetEntity
import com.example.data.db.ProjectEntity
import com.example.data.db.TrackEntity
import com.example.data.model.MediaKind
import com.example.data.model.StudioParams
import com.example.data.model.TemplatePreset
import com.example.data.model.TrackKind
import com.example.domain.TimelineEngine
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map
import kotlinx.coroutines.withContext
import java.io.File
import java.io.FileOutputStream
import java.util.UUID
import java.util.concurrent.ConcurrentHashMap
import kotlin.math.abs
import kotlin.math.sin

private val Context.dantePrefs by preferencesDataStore(name = "dante_settings")

data class UserSettings(
    val defaultFps: Int = 30,
    val autoSnap: Boolean = true,
    val hapticFeedback: Boolean = true,
    val trimAudioToVideo: Boolean = true,
)

class DanteRepository(private val context: Context) {
    private val db = DanteDatabase.get(context)
    private val projectDao = db.projectDao()
    private val mediaDao = db.mediaAssetDao()
    private val timelineDao = db.timelineDao()
    private val exportDao = db.exportJobDao()

    // In-memory waveform cache keyed by assetId (fixes TimelineBoard disk re-read storm!)
    private val waveformCache = ConcurrentHashMap<String, List<Float>>()
    private val extractedWaveformIds = ConcurrentHashMap.newKeySet<String>()

    private object PrefKeys {
        val DEFAULT_FPS = intPreferencesKey("default_fps")
        val AUTO_SNAP = booleanPreferencesKey("auto_snap")
        val HAPTIC = booleanPreferencesKey("haptic_feedback")
        val TRIM_AUDIO_TO_VIDEO = booleanPreferencesKey("trim_audio_to_video")
    }

    val projects: Flow<List<ProjectEntity>> = projectDao.observeAll()
    val allMedia: Flow<List<MediaAssetEntity>> = mediaDao.observeAll()
    val recentExports: Flow<List<ExportJobEntity>> = exportDao.observeRecent()

    val settings: Flow<UserSettings> = context.dantePrefs.data.map { prefs ->
        UserSettings(
            defaultFps = prefs[PrefKeys.DEFAULT_FPS] ?: 30,
            autoSnap = prefs[PrefKeys.AUTO_SNAP] ?: true,
            hapticFeedback = prefs[PrefKeys.HAPTIC] ?: true,
            trimAudioToVideo = prefs[PrefKeys.TRIM_AUDIO_TO_VIDEO] ?: true,
        )
    }

    suspend fun updateSettings(transform: (UserSettings) -> UserSettings) {
        context.dantePrefs.edit { prefs ->
            val current = UserSettings(
                defaultFps = prefs[PrefKeys.DEFAULT_FPS] ?: 30,
                autoSnap = prefs[PrefKeys.AUTO_SNAP] ?: true,
                hapticFeedback = prefs[PrefKeys.HAPTIC] ?: true,
                trimAudioToVideo = prefs[PrefKeys.TRIM_AUDIO_TO_VIDEO] ?: true,
            )
            val next = transform(current)
            prefs[PrefKeys.DEFAULT_FPS] = next.defaultFps
            prefs[PrefKeys.AUTO_SNAP] = next.autoSnap
            prefs[PrefKeys.HAPTIC] = next.hapticFeedback
            prefs[PrefKeys.TRIM_AUDIO_TO_VIDEO] = next.trimAudioToVideo
        }
    }

    fun observeTracks(projectId: String): Flow<List<TrackEntity>> = timelineDao.observeTracks(projectId)
    fun observeClips(projectId: String): Flow<List<ClipEntity>> = timelineDao.observeClips(projectId)
    fun observeKeyframes(projectId: String): Flow<List<KeyframeEntity>> = timelineDao.observeKeyframes(projectId)
    fun observeMarkers(projectId: String): Flow<List<MarkerEntity>> = timelineDao.observeMarkers(projectId)
    fun observeProjectMedia(projectId: String): Flow<List<MediaAssetEntity>> = mediaDao.observeForProject(projectId)

    suspend fun getProject(id: String): ProjectEntity? = projectDao.getById(id)
    suspend fun getTracksOnce(projectId: String): List<TrackEntity> = timelineDao.getTracksOnce(projectId)
    suspend fun getClipsOnce(projectId: String): List<ClipEntity> = timelineDao.getClipsOnce(projectId)
    suspend fun getKeyframesOnce(projectId: String): List<KeyframeEntity> = timelineDao.getKeyframesOnce(projectId)
    suspend fun getMarkersOnce(projectId: String): List<MarkerEntity> = timelineDao.getMarkersOnce(projectId)
    suspend fun getAllMediaOnce(): List<MediaAssetEntity> = mediaDao.getAllOnce()

    /**
     * Copies picked URIs into app-private storage (so offline editing never loses permissions)
     * and probes real metadata via MediaMetadataRetriever.
     */
    suspend fun importMediaUris(uris: List<Uri>, projectId: String? = null): List<MediaAssetEntity> =
        withContext(Dispatchers.IO) {
            val mediaDir = File(context.filesDir, "dante_media").apply { mkdirs() }
            val result = mutableListOf<MediaAssetEntity>()
            for (uri in uris) {
                runCatching {
                    context.contentResolver.takePersistableUriPermission(
                        uri,
                        Intent.FLAG_GRANT_READ_URI_PERMISSION,
                    )
                }
                val displayName = queryDisplayName(uri) ?: "Klip_${System.currentTimeMillis() % 10000}"
                val rawMime = runCatching { context.contentResolver.getType(uri) }.getOrNull()
                val mime = if (rawMime.isNullOrBlank() || rawMime == "application/octet-stream") {
                    guessMime(displayName.ifBlank { uri.toString() })
                } else {
                    rawMime
                }
                val kind = when {
                    mime.startsWith("audio/") -> MediaKind.AUDIO
                    mime.startsWith("image/") -> MediaKind.IMAGE
                    else -> MediaKind.VIDEO
                }
                val ext = extensionForMime(mime, kind, displayName)
                val localFile = File(mediaDir, "${UUID.randomUUID()}$ext")
                val copiedOk = runCatching {
                    val stream = context.contentResolver.openInputStream(uri) ?: return@runCatching false
                    stream.use { input ->
                        FileOutputStream(localFile).use { output ->
                            input.copyTo(output, bufferSize = 256 * 1024)
                            output.flush()
                        }
                    }
                    localFile.exists() && localFile.length() > 0L
                }.getOrDefault(false)

                val copiedUri = if (copiedOk) {
                    Uri.fromFile(localFile).toString()
                } else {
                    runCatching { localFile.delete() }
                    uri.toString()
                }

                // Skip URI completely if copy failed AND we cannot even open a read descriptor
                if (!copiedOk) {
                    val canRead = runCatching {
                        context.contentResolver.openFileDescriptor(uri, "r")?.use { true } ?: false
                    }.getOrDefault(false)
                    if (!canRead) continue
                }

                var durationUs = if (kind == MediaKind.IMAGE) 3_000_000L else 5_000_000L
                var width = 0
                var height = 0
                if (kind != MediaKind.IMAGE) {
                    val retriever = MediaMetadataRetriever()
                    runCatching {
                        if (copiedUri.startsWith("file://")) {
                            retriever.setDataSource(Uri.parse(copiedUri).path)
                        } else {
                            val pfd = context.contentResolver.openFileDescriptor(Uri.parse(copiedUri), "r")
                            if (pfd != null) {
                                pfd.use { retriever.setDataSource(it.fileDescriptor) }
                            } else {
                                retriever.setDataSource(context, Uri.parse(copiedUri))
                            }
                        }
                        val durMs = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_DURATION)?.toLongOrNull()
                        if (durMs != null && durMs > 0L) durationUs = durMs * 1000L
                        width = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_WIDTH)?.toIntOrNull() ?: 0
                        height = retriever.extractMetadata(MediaMetadataRetriever.METADATA_KEY_VIDEO_HEIGHT)?.toIntOrNull() ?: 0
                    }
                    runCatching { retriever.release() }
                }

                result += MediaAssetEntity(
                    id = UUID.randomUUID().toString(),
                    projectId = projectId,
                    displayName = displayName,
                    uri = copiedUri,
                    kind = kind.name,
                    durationUs = durationUs.coerceAtLeast(500_000L),
                    width = width,
                    height = height,
                    mimeType = mime,
                )
            }
            if (result.isNotEmpty()) {
                mediaDao.upsertAll(result)
            }
            result
        }

    suspend fun registerAudioFile(file: File, projectId: String, displayName: String, durationUs: Long): MediaAssetEntity {
        val asset = MediaAssetEntity(
            id = UUID.randomUUID().toString(),
            projectId = projectId,
            displayName = displayName,
            uri = Uri.fromFile(file).toString(),
            kind = MediaKind.AUDIO.name,
            durationUs = durationUs.coerceAtLeast(500_000L),
            mimeType = if (file.extension.equals("wav", ignoreCase = true)) "audio/wav" else "audio/mp4",
        )
        mediaDao.upsertAll(listOf(asset))
        return asset
    }

    suspend fun registerCutoutImageFile(
        file: File,
        projectId: String,
        displayName: String,
        durationUs: Long,
        width: Int,
        height: Int,
    ): MediaAssetEntity {
        val asset = MediaAssetEntity(
            id = UUID.randomUUID().toString(),
            projectId = projectId,
            displayName = displayName,
            uri = Uri.fromFile(file).toString(),
            kind = MediaKind.IMAGE.name,
            durationUs = durationUs.coerceAtLeast(500_000L),
            width = width,
            height = height,
            mimeType = "image/png",
        )
        mediaDao.upsertAll(listOf(asset))
        return asset
    }

    /**
     * Fixes HomeScreen orphan-project bug: creates a project ONLY after media is already selected!
     */
    suspend fun createProjectWithAssets(
        name: String,
        assets: List<MediaAssetEntity>,
        width: Int = 1080,
        height: Int = 1920,
        fps: Int = 30,
        template: TemplatePreset? = null,
    ): ProjectEntity {
        val projectId = UUID.randomUUID().toString()
        val finalWidth = template?.aspect?.width ?: inferAspect(assets).first.takeIf { it > 0 } ?: width
        val finalHeight = template?.aspect?.height ?: inferAspect(assets).second.takeIf { it > 0 } ?: height

        val videoTrackId = UUID.randomUUID().toString()
        val audioTrackId = UUID.randomUUID().toString()
        val textTrackId = UUID.randomUUID().toString()
        val tracks = mutableListOf(
            TrackEntity(id = videoTrackId, projectId = projectId, kind = TrackKind.VIDEO.name, name = "Video Utama", sortIndex = 0),
            TrackEntity(id = audioTrackId, projectId = projectId, kind = TrackKind.AUDIO.name, name = "Audio", sortIndex = 1),
            TrackEntity(id = textTrackId, projectId = projectId, kind = TrackKind.TEXT.name, name = "Teks", sortIndex = 2),
        )

        var cursorUs = 0L
        val clips = mutableListOf<ClipEntity>()
        val studioBase = if (template != null) {
            StudioParams(
                filter = template.filter,
                brightness = template.filter.brightness,
                contrast = template.filter.contrast,
                saturation = template.filter.saturation,
                transitionKind = template.transition,
            )
        } else {
            StudioParams()
        }

        for (asset in assets) {
            val kind = MediaKind.fromName(asset.kind)
            if (kind == MediaKind.AUDIO) {
                clips += ClipEntity(
                    id = UUID.randomUUID().toString(),
                    trackId = audioTrackId,
                    mediaAssetId = asset.id,
                    name = asset.displayName,
                    startUs = 0L,
                    durationUs = asset.durationUs,
                    inUs = 0L,
                    outUs = asset.durationUs,
                    studioJson = StudioParams().toJsonString(),
                )
            } else {
                val clipDur = template?.clipDurationUs ?: asset.durationUs
                clips += ClipEntity(
                    id = UUID.randomUUID().toString(),
                    trackId = videoTrackId,
                    mediaAssetId = asset.id,
                    name = asset.displayName,
                    startUs = cursorUs,
                    durationUs = clipDur,
                    inUs = 0L,
                    outUs = if (kind == MediaKind.IMAGE) clipDur else minOf(clipDur, asset.durationUs),
                    studioJson = studioBase.toJsonString(),
                )
                cursorUs += clipDur
            }
        }

        if (template != null && cursorUs > 0L) {
            clips += ClipEntity(
                id = UUID.randomUUID().toString(),
                trackId = textTrackId,
                mediaAssetId = null,
                name = template.titleOverlay,
                startUs = 0L,
                durationUs = minOf(3_000_000L, cursorUs),
                inUs = 0L,
                outUs = minOf(3_000_000L, cursorUs),
                studioJson = StudioParams(
                    textContent = template.titleOverlay,
                    textSizeSp = 26f,
                    posX = 0.5f,
                    posY = 0.22f,
                ).toJsonString(),
            )
        }

        val totalDur = TimelineEngine.sequenceDurationUs(clips)
        val thumb = assets.firstOrNull { MediaKind.fromName(it.kind) != MediaKind.AUDIO }?.uri
        val project = ProjectEntity(
            id = projectId,
            name = name,
            width = finalWidth,
            height = finalHeight,
            fpsNum = fps,
            fpsDen = 1,
            durationUs = totalDur,
            thumbnailUri = thumb,
        )
        projectDao.upsert(project)
        // Associate assets with project
        if (assets.isNotEmpty()) {
            mediaDao.upsertAll(assets.map { it.copy(projectId = projectId) })
        }
        timelineDao.replaceTimeline(projectId, tracks, clips, emptyList())
        return project
    }

    suspend fun saveTimelineDebounced(
        projectId: String,
        tracks: List<TrackEntity>,
        clips: List<ClipEntity>,
        markers: List<MarkerEntity>,
        keyframes: List<KeyframeEntity>? = null,
        thumbnailUri: String? = null,
    ) {
        timelineDao.replaceTimeline(projectId, tracks, clips, markers, keyframes)
        val dur = TimelineEngine.sequenceDurationUs(clips)
        projectDao.updateMeta(projectId, dur, thumbnailUri)
    }

    suspend fun upsertKeyframe(kf: KeyframeEntity) = timelineDao.upsertKeyframe(kf)
    suspend fun deleteKeyframe(id: String) = timelineDao.deleteKeyframe(id)
    suspend fun renameProject(id: String, name: String) = projectDao.rename(id, name.ifBlank { "Proyek" })
    suspend fun updateProjectSpec(id: String, width: Int, height: Int, fps: Int) =
        projectDao.updateSpec(id, width, height, fps, 1)

    suspend fun deleteProject(id: String) = withContext(Dispatchers.IO) {
        val projectAssets = mediaDao.getForProjectOnce(id)
        for (asset in projectAssets) {
            waveformCache.remove(asset.id)
            extractedWaveformIds.remove(asset.id)
            safeDeleteInternalFile(asset.uri)
        }
        mediaDao.deleteForProject(id)
        projectDao.deleteById(id)
    }

    suspend fun duplicateProject(projectId: String): ProjectEntity? {
        val src = projectDao.getById(projectId) ?: return null
        val newId = UUID.randomUUID().toString()
        val copy = src.copy(
            id = newId,
            name = "${src.name} (Salinan)",
            createdAt = System.currentTimeMillis(),
            updatedAt = System.currentTimeMillis(),
        )
        val tracks = timelineDao.getTracksOnce(projectId)
        val clips = timelineDao.getClipsOnce(projectId)
        val markers = timelineDao.getMarkersOnce(projectId)
        val keyframes = timelineDao.getKeyframesOnce(projectId)
        val trackMap = tracks.associate { it.id to UUID.randomUUID().toString() }
        val newTracks = tracks.map { it.copy(id = trackMap[it.id]!!, projectId = newId) }
        val clipMap = clips.associate { it.id to UUID.randomUUID().toString() }
        val newClips = clips.mapNotNull { clip ->
            val mappedTrack = trackMap[clip.trackId] ?: return@mapNotNull null
            clip.copy(id = clipMap[clip.id]!!, trackId = mappedTrack)
        }
        val newMarkers = markers.map { it.copy(id = UUID.randomUUID().toString(), projectId = newId) }
        val newKeyframes = keyframes.mapNotNull { kf ->
            val mappedClip = clipMap[kf.clipId] ?: return@mapNotNull null
            kf.copy(id = UUID.randomUUID().toString(), projectId = newId, clipId = mappedClip)
        }
        projectDao.upsert(copy)
        timelineDao.replaceTimeline(newId, newTracks, newClips, newMarkers, newKeyframes)
        return copy
    }

    suspend fun deleteMediaAsset(id: String) = withContext(Dispatchers.IO) {
        val existing = mediaDao.getById(id)
        waveformCache.remove(id)
        extractedWaveformIds.remove(id)
        mediaDao.deleteById(id)
        existing?.let { safeDeleteInternalFile(it.uri) }
    }

    private fun safeDeleteInternalFile(uriString: String) {
        runCatching {
            val uri = Uri.parse(uriString)
            if (uri.scheme != "file") return
            val path = uri.path ?: return
            val file = File(path).canonicalFile
            val root = context.filesDir.canonicalFile
            if (file.path.startsWith(root.path + File.separator) && file.exists()) {
                file.delete()
            }
        }
    }

    suspend fun saveExportJob(job: ExportJobEntity) = exportDao.upsert(job)
    suspend fun updateExportJob(id: String, status: String, progress: Float, message: String) =
        exportDao.updateStatus(id, status, progress, message)

    fun getWaveformBars(assetId: String, barCount: Int = 36): List<Float> {
        return waveformCache.getOrPut(assetId) {
            val seed = abs(assetId.hashCode()).coerceAtLeast(1)
            List(barCount) { idx ->
                val phase = (seed % 97) * 0.13 + idx * 0.48
                val base = 0.25f + 0.55f * abs(sin(phase)).toFloat()
                val mod = 0.65f + 0.35f * abs(sin(idx * 1.17 + seed)).toFloat()
                (base * mod).coerceIn(0.12f, 0.98f)
            }
        }
    }

    /**
     * Decodes real PCM amplitude peaks across the media duration using MediaExtractor + MediaCodec.
     * Samples up to [barCount] windows across the timeline so long files finish in tens of milliseconds.
     * Falls back cleanly to deterministic bars if no audio track exists or decode fails.
     */
    suspend fun extractWaveformPeaks(asset: MediaAssetEntity, barCount: Int = 36): Boolean =
        withContext(Dispatchers.IO) {
            if (MediaKind.fromName(asset.kind) == MediaKind.IMAGE) return@withContext false
            if (!extractedWaveformIds.add(asset.id)) return@withContext false

            val peaks = FloatArray(barCount)
            var extractedAny = false
            val extractor = MediaExtractor()
            var codec: MediaCodec? = null
            try {
                val uri = Uri.parse(asset.uri)
                if (asset.uri.startsWith("file://")) {
                    val path = uri.path ?: return@withContext false
                    extractor.setDataSource(path)
                } else {
                    extractor.setDataSource(context, uri, null)
                }

                var audioTrackIndex = -1
                var format: MediaFormat? = null
                for (i in 0 until extractor.trackCount) {
                    val tf = extractor.getTrackFormat(i)
                    val mime = tf.getString(MediaFormat.KEY_MIME) ?: continue
                    if (mime.startsWith("audio/")) {
                        audioTrackIndex = i
                        format = tf
                        break
                    }
                }
                if (audioTrackIndex < 0 || format == null) return@withContext false

                val mime = format.getString(MediaFormat.KEY_MIME) ?: return@withContext false
                val durationUs = if (format.containsKey(MediaFormat.KEY_DURATION)) {
                    format.getLong(MediaFormat.KEY_DURATION)
                } else {
                    asset.durationUs
                }.coerceAtLeast(100_000L)

                extractor.selectTrack(audioTrackIndex)
                codec = MediaCodec.createDecoderByType(mime).apply {
                    configure(format, null, null, 0)
                    start()
                }
                val info = MediaCodec.BufferInfo()
                var pcmEncoding = AudioFormat.ENCODING_PCM_16BIT
                if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N && format.containsKey(MediaFormat.KEY_PCM_ENCODING)) {
                    pcmEncoding = format.getInteger(MediaFormat.KEY_PCM_ENCODING)
                }

                for (slot in 0 until barCount) {
                    val targetUs = ((slot.toDouble() + 0.5) / barCount.toDouble() * durationUs).toLong()
                    extractor.seekTo(targetUs, MediaExtractor.SEEK_TO_CLOSEST_SYNC)
                    codec.flush()

                    var slotPeak = 0f
                    var inputDone = false
                    var decodedBuffers = 0
                    var attempts = 0
                    while (decodedBuffers < 3 && attempts < 14) {
                        attempts++
                        if (!inputDone) {
                            val inIdx = codec.dequeueInputBuffer(5_000L)
                            if (inIdx >= 0) {
                                val inBuf = codec.getInputBuffer(inIdx)
                                val sampleSize = if (inBuf != null) extractor.readSampleData(inBuf, 0) else -1
                                if (sampleSize < 0) {
                                    codec.queueInputBuffer(inIdx, 0, 0, 0L, MediaCodec.BUFFER_FLAG_END_OF_STREAM)
                                    inputDone = true
                                } else {
                                    codec.queueInputBuffer(inIdx, 0, sampleSize, extractor.sampleTime, 0)
                                    extractor.advance()
                                }
                            }
                        }
                        val outIdx = codec.dequeueOutputBuffer(info, 5_000L)
                        if (outIdx == MediaCodec.INFO_OUTPUT_FORMAT_CHANGED) {
                            if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.N && codec.outputFormat.containsKey(MediaFormat.KEY_PCM_ENCODING)) {
                                pcmEncoding = codec.outputFormat.getInteger(MediaFormat.KEY_PCM_ENCODING)
                            }
                        } else if (outIdx >= 0) {
                            val outBuf = codec.getOutputBuffer(outIdx)
                            if (outBuf != null && info.size > 0) {
                                outBuf.position(info.offset)
                                outBuf.limit(info.offset + info.size)
                                val isFloat = pcmEncoding == AudioFormat.ENCODING_PCM_FLOAT
                                if (isFloat) {
                                    val fb = outBuf.order(java.nio.ByteOrder.LITTLE_ENDIAN).asFloatBuffer()
                                    val step = (fb.remaining() / 64).coerceAtLeast(1)
                                    var i = 0
                                    while (i < fb.remaining()) {
                                        val v = abs(fb.get(i))
                                        if (v > slotPeak) slotPeak = v
                                        i += step
                                    }
                                } else {
                                    val sb = outBuf.order(java.nio.ByteOrder.LITTLE_ENDIAN).asShortBuffer()
                                    val step = (sb.remaining() / 64).coerceAtLeast(1)
                                    var i = 0
                                    while (i < sb.remaining()) {
                                        val v = abs(sb.get(i).toInt()) / 32768f
                                        if (v > slotPeak) slotPeak = v
                                        i += step
                                    }
                                }
                                extractedAny = true
                                decodedBuffers++
                            }
                            codec.releaseOutputBuffer(outIdx, false)
                            if ((info.flags and MediaCodec.BUFFER_FLAG_END_OF_STREAM) != 0) break
                        }
                    }
                    peaks[slot] = slotPeak
                }
            } catch (_: Exception) {
                return@withContext false
            } finally {
                runCatching { codec?.stop() }
                runCatching { codec?.release() }
                runCatching { extractor.release() }
            }

            if (!extractedAny) return@withContext false
            val maxPeak = peaks.maxOrNull()?.takeIf { it > 0.005f } ?: return@withContext false
            waveformCache[asset.id] = peaks.map { p -> (p / maxPeak).coerceIn(0.12f, 0.98f) }
            true
        }

    private fun inferAspect(assets: List<MediaAssetEntity>): Pair<Int, Int> {
        val video = assets.firstOrNull { MediaKind.fromName(it.kind) == MediaKind.VIDEO && it.width > 0 && it.height > 0 }
            ?: return 0 to 0
        val ratio = video.width.toFloat() / video.height.toFloat()
        return when {
            ratio > 1.4f -> 1920 to 1080
            ratio < 0.7f -> 1080 to 1920
            abs(ratio - 1f) < 0.12f -> 1080 to 1080
            else -> 1080 to 1350
        }
    }

    private fun queryDisplayName(uri: Uri): String? = runCatching {
        context.contentResolver.query(uri, arrayOf(OpenableColumns.DISPLAY_NAME), null, null, null)?.use { cursor ->
            if (cursor.moveToFirst()) cursor.getString(0) else null
        }
    }.getOrNull()

    private fun guessMime(nameOrUri: String): String {
        val lower = nameOrUri.lowercase()
        return when {
            lower.endsWith(".png") -> "image/png"
            lower.endsWith(".webp") -> "image/webp"
            lower.endsWith(".jpg") || lower.endsWith(".jpeg") -> "image/jpeg"
            lower.endsWith(".mp3") -> "audio/mpeg"
            lower.endsWith(".wav") -> "audio/wav"
            lower.endsWith(".ogg") -> "audio/ogg"
            lower.endsWith(".flac") -> "audio/flac"
            lower.endsWith(".aac") -> "audio/aac"
            lower.endsWith(".m4a") -> "audio/mp4"
            lower.endsWith(".mkv") -> "video/x-matroska"
            lower.endsWith(".mov") -> "video/quicktime"
            lower.endsWith(".webm") -> "video/webm"
            else -> "video/mp4"
        }
    }

    private fun extensionForMime(mime: String, kind: MediaKind, displayName: String): String {
        val fromMime = when (mime.lowercase()) {
            "image/png" -> ".png"
            "image/webp" -> ".webp"
            "image/jpeg" -> ".jpg"
            "audio/mpeg" -> ".mp3"
            "audio/wav", "audio/x-wav" -> ".wav"
            "audio/ogg" -> ".ogg"
            "audio/flac" -> ".flac"
            "audio/aac" -> ".aac"
            "audio/mp4", "audio/x-m4a" -> ".m4a"
            "video/webm" -> ".webm"
            "video/quicktime" -> ".mov"
            "video/x-matroska" -> ".mkv"
            else -> null
        }
        if (fromMime != null) return fromMime
        val dotExt = displayName.substringAfterLast('.', "").lowercase()
        if (dotExt.length in 2..4 && dotExt.all { it.isLetterOrDigit() }) return ".$dotExt"
        return when (kind) {
            MediaKind.IMAGE -> ".jpg"
            MediaKind.AUDIO -> ".m4a"
            MediaKind.VIDEO -> ".mp4"
        }
    }
}

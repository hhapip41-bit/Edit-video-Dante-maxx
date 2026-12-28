package com.example.data.db

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import kotlinx.coroutines.flow.Flow

@Dao
interface ProjectDao {
    @Query("SELECT * FROM projects ORDER BY updatedAt DESC")
    fun observeAll(): Flow<List<ProjectEntity>>

    @Query("SELECT * FROM projects WHERE id = :id LIMIT 1")
    suspend fun getById(id: String): ProjectEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(project: ProjectEntity)

    @Query("UPDATE projects SET name = :name, updatedAt = :now WHERE id = :id")
    suspend fun rename(id: String, name: String, now: Long = System.currentTimeMillis())

    @Query("UPDATE projects SET width = :width, height = :height, fpsNum = :fpsNum, fpsDen = :fpsDen, updatedAt = :now WHERE id = :id")
    suspend fun updateSpec(id: String, width: Int, height: Int, fpsNum: Int, fpsDen: Int, now: Long = System.currentTimeMillis())

    @Query("UPDATE projects SET durationUs = :durationUs, thumbnailUri = COALESCE(:thumbnailUri, thumbnailUri), updatedAt = :now WHERE id = :id")
    suspend fun updateMeta(id: String, durationUs: Long, thumbnailUri: String?, now: Long = System.currentTimeMillis())

    @Query("DELETE FROM projects WHERE id = :id")
    suspend fun deleteById(id: String)
}

@Dao
interface MediaAssetDao {
    @Query("SELECT * FROM media_assets ORDER BY createdAt DESC")
    fun observeAll(): Flow<List<MediaAssetEntity>>

    @Query("SELECT * FROM media_assets WHERE projectId = :projectId OR projectId IS NULL ORDER BY createdAt DESC")
    fun observeForProject(projectId: String): Flow<List<MediaAssetEntity>>

    @Query("SELECT * FROM media_assets WHERE id = :id LIMIT 1")
    suspend fun getById(id: String): MediaAssetEntity?

    @Query("SELECT * FROM media_assets")
    suspend fun getAllOnce(): List<MediaAssetEntity>

    @Query("SELECT * FROM media_assets WHERE projectId = :projectId")
    suspend fun getForProjectOnce(projectId: String): List<MediaAssetEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertAll(assets: List<MediaAssetEntity>)

    @Query("DELETE FROM media_assets WHERE id = :id")
    suspend fun deleteById(id: String)

    @Query("DELETE FROM media_assets WHERE projectId = :projectId")
    suspend fun deleteForProject(projectId: String)
}

@Dao
interface TimelineDao {
    @Query("SELECT * FROM tracks WHERE projectId = :projectId ORDER BY sortIndex ASC")
    fun observeTracks(projectId: String): Flow<List<TrackEntity>>

    @Query("SELECT * FROM tracks WHERE projectId = :projectId ORDER BY sortIndex ASC")
    suspend fun getTracksOnce(projectId: String): List<TrackEntity>

    @Query("SELECT clips.* FROM clips INNER JOIN tracks ON tracks.id = clips.trackId WHERE tracks.projectId = :projectId ORDER BY clips.startUs ASC")
    fun observeClips(projectId: String): Flow<List<ClipEntity>>

    @Query("SELECT clips.* FROM clips INNER JOIN tracks ON tracks.id = clips.trackId WHERE tracks.projectId = :projectId ORDER BY clips.startUs ASC")
    suspend fun getClipsOnce(projectId: String): List<ClipEntity>

    @Query("SELECT * FROM keyframes WHERE projectId = :projectId ORDER BY localUs ASC")
    fun observeKeyframes(projectId: String): Flow<List<KeyframeEntity>>

    @Query("SELECT * FROM keyframes WHERE projectId = :projectId ORDER BY localUs ASC")
    suspend fun getKeyframesOnce(projectId: String): List<KeyframeEntity>

    @Query("SELECT * FROM markers WHERE projectId = :projectId ORDER BY timeUs ASC")
    fun observeMarkers(projectId: String): Flow<List<MarkerEntity>>

    @Query("SELECT * FROM markers WHERE projectId = :projectId ORDER BY timeUs ASC")
    suspend fun getMarkersOnce(projectId: String): List<MarkerEntity>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertTracks(tracks: List<TrackEntity>)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertClips(clips: List<ClipEntity>)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertKeyframe(keyframe: KeyframeEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertKeyframes(keyframes: List<KeyframeEntity>)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsertMarkers(markers: List<MarkerEntity>)

    @Query("DELETE FROM tracks WHERE projectId = :projectId AND id NOT IN (:keepIds)")
    suspend fun deleteTracksNotIn(projectId: String, keepIds: List<String>)

    @Query("DELETE FROM clips WHERE trackId IN (SELECT id FROM tracks WHERE projectId = :projectId) AND id NOT IN (:keepIds)")
    suspend fun deleteClipsNotIn(projectId: String, keepIds: List<String>)

    @Query("DELETE FROM clips WHERE trackId IN (SELECT id FROM tracks WHERE projectId = :projectId)")
    suspend fun deleteAllClips(projectId: String)

    @Query("DELETE FROM markers WHERE projectId = :projectId")
    suspend fun deleteAllMarkers(projectId: String)

    @Query("DELETE FROM keyframes WHERE id = :id")
    suspend fun deleteKeyframe(id: String)

    @Query("DELETE FROM keyframes WHERE projectId = :projectId")
    suspend fun deleteAllKeyframes(projectId: String)

    @Transaction
    suspend fun replaceTimeline(
        projectId: String,
        tracks: List<TrackEntity>,
        clips: List<ClipEntity>,
        markers: List<MarkerEntity>,
        keyframes: List<KeyframeEntity>? = null,
    ) {
        if (tracks.isNotEmpty()) {
            upsertTracks(tracks)
            deleteTracksNotIn(projectId, tracks.map { it.id })
        }
        if (clips.isNotEmpty()) {
            upsertClips(clips)
            deleteClipsNotIn(projectId, clips.map { it.id })
        } else {
            deleteAllClips(projectId)
        }
        deleteAllMarkers(projectId)
        if (markers.isNotEmpty()) upsertMarkers(markers)
        if (keyframes != null) {
            deleteAllKeyframes(projectId)
            if (keyframes.isNotEmpty()) upsertKeyframes(keyframes)
        }
    }
}

@Dao
interface ExportJobDao {
    @Query("SELECT * FROM export_jobs ORDER BY createdAt DESC LIMIT 30")
    fun observeRecent(): Flow<List<ExportJobEntity>>

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun upsert(job: ExportJobEntity)

    @Query("UPDATE export_jobs SET status = :status, progress = :progress, message = :message WHERE id = :id")
    suspend fun updateStatus(id: String, status: String, progress: Float, message: String)
}

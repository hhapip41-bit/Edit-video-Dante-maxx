package com.example.data.db

import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(tableName = "projects")
data class ProjectEntity(
    @PrimaryKey val id: String,
    val name: String,
    val width: Int = 1080,
    val height: Int = 1920,
    val fpsNum: Int = 30,
    val fpsDen: Int = 1,
    val durationUs: Long = 0L,
    val thumbnailUri: String? = null,
    val createdAt: Long = System.currentTimeMillis(),
    val updatedAt: Long = System.currentTimeMillis(),
)

@Entity(
    tableName = "media_assets",
    indices = [Index("projectId")],
)
data class MediaAssetEntity(
    @PrimaryKey val id: String,
    val projectId: String?,
    val displayName: String,
    val uri: String,
    val kind: String,
    val durationUs: Long = 5_000_000L,
    val width: Int = 0,
    val height: Int = 0,
    val mimeType: String = "video/mp4",
    val createdAt: Long = System.currentTimeMillis(),
)

@Entity(
    tableName = "tracks",
    foreignKeys = [
        ForeignKey(
            entity = ProjectEntity::class,
            parentColumns = ["id"],
            childColumns = ["projectId"],
            onDelete = ForeignKey.CASCADE,
        )
    ],
    indices = [Index("projectId")],
)
data class TrackEntity(
    @PrimaryKey val id: String,
    val projectId: String,
    val kind: String,
    val name: String,
    val sortIndex: Int,
    val muted: Boolean = false,
    val locked: Boolean = false,
    val hidden: Boolean = false,
)

@Entity(
    tableName = "clips",
    foreignKeys = [
        ForeignKey(
            entity = TrackEntity::class,
            parentColumns = ["id"],
            childColumns = ["trackId"],
            onDelete = ForeignKey.CASCADE,
        )
    ],
    indices = [Index("trackId")],
)
data class ClipEntity(
    @PrimaryKey val id: String,
    val trackId: String,
    val mediaAssetId: String?,
    val name: String,
    val startUs: Long,
    val durationUs: Long,
    val inUs: Long,
    val outUs: Long,
    val speed: Float = 1f,
    val opacity: Float = 1f,
    val volume: Float = 1f,
    val studioJson: String = "{}",
)

@Entity(
    tableName = "keyframes",
    foreignKeys = [
        ForeignKey(
            entity = ProjectEntity::class,
            parentColumns = ["id"],
            childColumns = ["projectId"],
            onDelete = ForeignKey.CASCADE,
        )
    ],
    indices = [Index("projectId"), Index("clipId")],
)
data class KeyframeEntity(
    @PrimaryKey val id: String,
    val projectId: String,
    val clipId: String,
    val property: String,
    val localUs: Long,
    val value: Float,
)

@Entity(
    tableName = "markers",
    foreignKeys = [
        ForeignKey(
            entity = ProjectEntity::class,
            parentColumns = ["id"],
            childColumns = ["projectId"],
            onDelete = ForeignKey.CASCADE,
        )
    ],
    indices = [Index("projectId")],
)
data class MarkerEntity(
    @PrimaryKey val id: String,
    val projectId: String,
    val timeUs: Long,
    val label: String,
)

@Entity(tableName = "export_jobs")
data class ExportJobEntity(
    @PrimaryKey val id: String,
    val projectId: String,
    val projectName: String,
    val outputPath: String,
    val status: String,
    val progress: Float = 0f,
    val resolutionLabel: String = "1080p",
    val message: String = "",
    val createdAt: Long = System.currentTimeMillis(),
)

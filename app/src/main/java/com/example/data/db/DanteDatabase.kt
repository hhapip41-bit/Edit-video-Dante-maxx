package com.example.data.db

import android.content.Context
import androidx.room.Database
import androidx.room.Room
import androidx.room.RoomDatabase

@Database(
    entities = [
        ProjectEntity::class,
        MediaAssetEntity::class,
        TrackEntity::class,
        ClipEntity::class,
        KeyframeEntity::class,
        MarkerEntity::class,
        ExportJobEntity::class,
    ],
    version = 1,
    exportSchema = false,
)
abstract class DanteDatabase : RoomDatabase() {
    abstract fun projectDao(): ProjectDao
    abstract fun mediaAssetDao(): MediaAssetDao
    abstract fun timelineDao(): TimelineDao
    abstract fun exportJobDao(): ExportJobDao

    companion object {
        @Volatile private var instance: DanteDatabase? = null

        fun get(context: Context): DanteDatabase =
            instance ?: synchronized(this) {
                instance ?: Room.databaseBuilder(
                    context.applicationContext,
                    DanteDatabase::class.java,
                    "dante_cut.db",
                ).build().also { instance = it }
            }
    }
}

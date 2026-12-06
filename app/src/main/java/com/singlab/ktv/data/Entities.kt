package com.singlab.ktv.data

import androidx.room.Entity
import androidx.room.Index
import androidx.room.PrimaryKey

@Entity(tableName = "song_libraries")
data class SongLibrary(
    @PrimaryKey val uri: String,
    val displayName: String,
    val createdAt: Long = System.currentTimeMillis()
)

@Entity(
    tableName = "songs",
    indices = [Index(value = ["libraryUri"]), Index(value = ["title", "artist"])]
)
data class SongEntity(
    @PrimaryKey val id: String,
    val uri: String,
    val title: String,
    val artist: String,
    val fileName: String = "",
    val path: String = "",
    val durationMs: Long = 0L,
    val mimeType: String = "",
    val libraryUri: String,
    val hasLyric: Boolean = false,
    val hasBacking: Boolean = false,
    val addedAt: Long = System.currentTimeMillis()
)

@Entity(tableName = "lyrics")
data class LyricEntity(
    @PrimaryKey val songId: String,
    val lrc: String,
    val source: String = "speech",
    val updatedAt: Long = System.currentTimeMillis()
)

@Entity(tableName = "scores")
data class ScoreEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val songId: String,
    val score: Int,
    val detailJson: String = "{}",
    val createdAt: Long = System.currentTimeMillis()
)

@Entity(tableName = "recordings")
data class RecordingEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val songId: String,
    val filePath: String,
    val durationMs: Long,
    val score: Int,
    val createdAt: Long = System.currentTimeMillis()
)

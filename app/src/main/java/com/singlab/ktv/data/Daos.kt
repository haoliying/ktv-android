package com.singlab.ktv.data

import androidx.room.Dao
import androidx.room.Delete
import androidx.room.Query
import androidx.room.Upsert
import kotlinx.coroutines.flow.Flow

@Dao
interface SongLibraryDao {
    @Query("SELECT * FROM song_libraries ORDER BY createdAt DESC")
    fun observeLibraries(): Flow<List<SongLibrary>>

    @Query("SELECT * FROM song_libraries ORDER BY createdAt DESC")
    suspend fun all(): List<SongLibrary>

    @Upsert
    suspend fun upsert(library: SongLibrary)

    @Delete
    suspend fun delete(library: SongLibrary)

    @Query("DELETE FROM songs WHERE libraryUri = :libraryUri")
    suspend fun deleteSongsByLibrary(libraryUri: String)
}

@Dao
interface SongDao {
    @Query("SELECT * FROM songs ORDER BY title COLLATE NOCASE ASC")
    fun observeAll(): Flow<List<SongEntity>>

    @Query(
        """
        SELECT * FROM songs
        WHERE title LIKE '%' || :keyword || '%'
           OR artist LIKE '%' || :keyword || '%'
           OR fileName LIKE '%' || :keyword || '%'
           OR path LIKE '%' || :keyword || '%'
        ORDER BY title COLLATE NOCASE ASC
        """
    )
    fun search(keyword: String): Flow<List<SongEntity>>

    @Query("SELECT * FROM songs WHERE id = :songId")
    suspend fun get(songId: String): SongEntity?

    @Upsert
    suspend fun upsertAll(songs: List<SongEntity>)

    @Upsert
    suspend fun upsert(song: SongEntity)
}

@Dao
interface LyricDao {
    @Query("SELECT * FROM lyrics WHERE songId = :songId")
    fun observe(songId: String): Flow<LyricEntity?>

    @Query("SELECT * FROM lyrics WHERE songId = :songId")
    suspend fun get(songId: String): LyricEntity?

    @Upsert
    suspend fun save(lyric: LyricEntity)
}

@Dao
interface ScoreDao {
    @Query("SELECT * FROM scores WHERE songId = :songId ORDER BY createdAt DESC LIMIT 20")
    fun observeBySong(songId: String): Flow<List<ScoreEntity>>

    @Upsert
    suspend fun save(score: ScoreEntity)
}

@Dao
interface RecordingDao {
    @Query("SELECT * FROM recordings WHERE songId = :songId ORDER BY createdAt DESC")
    fun observeBySong(songId: String): Flow<List<RecordingEntity>>

    @Query("SELECT * FROM recordings ORDER BY createdAt DESC LIMIT 1")
    fun observeLatest(): Flow<RecordingEntity?>

    @Upsert
    suspend fun save(recording: RecordingEntity)
}

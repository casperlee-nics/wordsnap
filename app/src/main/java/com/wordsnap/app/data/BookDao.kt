package com.wordsnap.app.data

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.Query
import kotlinx.coroutines.flow.Flow

@Dao
interface BookDao {
    @Query("SELECT * FROM books WHERE profileId = :profileId ORDER BY createdAt")
    fun getForProfile(profileId: Long): Flow<List<Book>>

    @Insert
    suspend fun insert(book: Book): Long

    @Query("UPDATE books SET clearedAt = :time WHERE id = :id AND clearedAt IS NULL")
    suspend fun markCleared(id: Long, time: Long)

    // 這本還沒全部學會（有新字、或有字變回沒記住）：拿掉通關紀錄
    @Query("UPDATE books SET clearedAt = NULL WHERE id = :id")
    suspend fun unmarkCleared(id: Long)

    @Query("DELETE FROM books WHERE id = :id")
    suspend fun delete(id: Long)

    @Query("DELETE FROM books WHERE profileId = :profileId")
    suspend fun deleteForProfile(profileId: Long)
}

package com.arvinsyt.loomfeed.core.database

import androidx.room3.Dao
import androidx.room3.Insert
import androidx.room3.OnConflictStrategy
import androidx.room3.Query
import kotlinx.coroutines.flow.Flow

@Dao
interface FolderDao {

    @Query("SELECT * FROM folders ORDER BY name COLLATE NOCASE ASC, id ASC")
    fun observeAll(): Flow<List<FolderEntity>>

    @Query("SELECT * FROM folders ORDER BY name COLLATE NOCASE ASC, id ASC")
    suspend fun getAll(): List<FolderEntity>

    @Query("SELECT * FROM folders WHERE id = :folderId LIMIT 1")
    fun observeById(folderId: Long): Flow<FolderEntity?>

    @Query("SELECT * FROM folders WHERE id = :folderId LIMIT 1")
    suspend fun getById(folderId: Long): FolderEntity?

    @Query("SELECT * FROM folders WHERE normalized_name = :normalizedName LIMIT 1")
    suspend fun getByNormalizedName(normalizedName: String): FolderEntity?

    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insert(folder: FolderEntity): Long

    @Query(
        """
        UPDATE folders
        SET name = :name,
            normalized_name = :normalizedName
        WHERE id = :folderId
        """,
    )
    suspend fun updateName(
        folderId: Long,
        name: String,
        normalizedName: String,
    ): Int

    @Query("DELETE FROM folders WHERE id = :folderId")
    suspend fun deleteById(folderId: Long): Int
}

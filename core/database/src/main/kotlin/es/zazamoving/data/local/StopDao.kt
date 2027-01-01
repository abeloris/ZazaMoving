package es.zazamoving.data.local

import androidx.room.Dao
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import kotlinx.coroutines.flow.Flow

@Dao
interface StopDao {
    @Query("SELECT * FROM stops")
    fun observeAll(): Flow<List<StopEntity>>

    @Query("SELECT * FROM stops WHERE `key` = :key")
    fun observe(key: String): Flow<StopEntity?>

    @Query("SELECT COUNT(*) FROM stops WHERE mode = :mode")
    suspend fun count(mode: String): Int

    @Query("DELETE FROM stops WHERE mode = :mode")
    suspend fun deleteMode(mode: String)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertAll(stops: List<StopEntity>)

    /** Sustituye todas las paradas de un modo de una vez, sin estado intermedio visible. */
    @Transaction
    suspend fun replaceMode(mode: String, stops: List<StopEntity>) {
        deleteMode(mode)
        insertAll(stops)
    }
}

package ca.locationswitcher.app.data

import android.content.Context
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Entity
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.Update
import ca.locationswitcher.app.geo.LatLon
import kotlinx.coroutines.flow.Flow

@Entity(tableName = "profiles")
data class Profile(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    val latitude: Double,
    val longitude: Double,
    val address: String? = null,
    val createdAt: Long,
    val lastUsedAt: Long? = null,
) {
    val point: LatLon get() = LatLon(latitude, longitude)
}

@Dao
interface ProfileDao {
    @Query("SELECT * FROM profiles ORDER BY COALESCE(lastUsedAt, createdAt) DESC, id DESC")
    fun observeAll(): Flow<List<Profile>>

    @Query("SELECT name FROM profiles")
    suspend fun names(): List<String>

    @Query("SELECT * FROM profiles WHERE id = :id")
    suspend fun byId(id: Long): Profile?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insert(profile: Profile): Long

    @Update
    suspend fun update(profile: Profile)

    @Query("UPDATE profiles SET lastUsedAt = :time WHERE id = :id")
    suspend fun markUsed(id: Long, time: Long)

    @Query("DELETE FROM profiles WHERE id = :id")
    suspend fun delete(id: Long)
}

@Database(entities = [Profile::class], version = 1, exportSchema = false)
abstract class AppDatabase : RoomDatabase() {
    abstract fun profiles(): ProfileDao

    companion object {
        fun open(context: Context): AppDatabase =
            Room.databaseBuilder(context, AppDatabase::class.java, "locations.db").build()
    }
}

/** First free "Location N" for profiles saved without a name. */
fun nextDefaultName(taken: Collection<String>): String =
    generateSequence(1) { it + 1 }.map { "Location $it" }.first { it !in taken }

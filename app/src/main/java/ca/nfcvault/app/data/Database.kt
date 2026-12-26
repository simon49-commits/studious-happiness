package ca.nfcvault.app.data

import androidx.room.ColumnInfo
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Embedded
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Relation
import androidx.room.RoomDatabase
import androidx.room.Transaction
import androidx.room.Update
import kotlinx.coroutines.flow.Flow

@Entity(tableName = "categories", indices = [Index("name", unique = true)])
data class CategoryEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    @ColumnInfo(collate = ColumnInfo.NOCASE) val name: String
)

@Entity(
    tableName = "tags",
    foreignKeys = [ForeignKey(CategoryEntity::class, ["id"], ["categoryId"], onDelete = ForeignKey.SET_NULL)],
    indices = [Index("categoryId"), Index("uid")]
)
data class TagEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val name: String,
    val uid: String,
    val kind: String,
    /** Comma-separated short technology names. */
    val techs: String,
    /** One "label<TAB>value" per line. */
    val details: String,
    val maxSize: Int?,
    val writable: Boolean?,
    val categoryId: Long?,
    val createdAt: Long,
    val updatedAt: Long
)

@Entity(
    tableName = "records",
    foreignKeys = [ForeignKey(TagEntity::class, ["id"], ["tagId"], onDelete = ForeignKey.CASCADE)],
    indices = [Index("tagId")]
)
class RecordEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val tagId: Long,
    val position: Int,
    val tnf: Int,
    val type: ByteArray,
    val recordId: ByteArray,
    val payload: ByteArray
)

class TagRow(
    @Embedded val tag: TagEntity,
    @Relation(parentColumn = "id", entityColumn = "tagId") val records: List<RecordEntity>,
    @Relation(parentColumn = "categoryId", entityColumn = "id") val category: CategoryEntity?
)

@Dao
interface VaultDao {
    @Transaction @Query("SELECT * FROM tags ORDER BY createdAt DESC, id DESC")
    fun observeTags(): Flow<List<TagRow>>

    @Transaction @Query("SELECT * FROM tags ORDER BY createdAt DESC, id DESC")
    suspend fun allTags(): List<TagRow>

    @Transaction @Query("SELECT * FROM tags WHERE id = :id")
    suspend fun tag(id: Long): TagRow?

    @Insert suspend fun insertTag(tag: TagEntity): Long
    @Update suspend fun updateTag(tag: TagEntity)
    @Query("DELETE FROM tags WHERE id = :id") suspend fun deleteTag(id: Long)
    @Query("DELETE FROM tags") suspend fun deleteAllTags()

    @Insert suspend fun insertRecords(records: List<RecordEntity>)
    @Query("DELETE FROM records WHERE tagId = :tagId") suspend fun deleteRecords(tagId: Long)

    @Query("SELECT * FROM categories ORDER BY name") fun observeCategories(): Flow<List<CategoryEntity>>
    @Query("SELECT * FROM categories WHERE name = :name LIMIT 1") suspend fun categoryByName(name: String): CategoryEntity?
    @Insert(onConflict = OnConflictStrategy.IGNORE) suspend fun insertCategory(category: CategoryEntity): Long
    @Query("DELETE FROM categories WHERE id = :id") suspend fun deleteCategory(id: Long)
    @Query("DELETE FROM categories") suspend fun deleteAllCategories()
}

@Database(entities = [TagEntity::class, RecordEntity::class, CategoryEntity::class], version = 1, exportSchema = false)
abstract class VaultDatabase : RoomDatabase() {
    abstract fun dao(): VaultDao
}

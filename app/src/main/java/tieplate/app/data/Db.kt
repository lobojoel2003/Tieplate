package tieplate.app.data

import android.content.Context
import androidx.room.ColumnInfo
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Entity
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.Upsert
import androidx.sqlite.db.SupportSQLiteDatabase
import kotlinx.coroutines.flow.Flow

/**
 * A sealed record exactly as signed. Rows are only ever inserted: SQLite
 * triggers created with the database refuse UPDATE and DELETE, the same rule
 * the server's ledger enforces.
 */
@Entity(tableName = "records")
data class RecordEntity(
    @PrimaryKey val recordId: String,
    val kind: String,
    val deviceId: String,
    val deviceSeq: Long,
    val signedAt: String,
    val recordHash: String,
    /** The canonical JSON of the whole signed record. */
    val json: String,
    /** LOCAL (sealed here), SERVER (pulled) or DEMO. */
    val origin: String,
    val storedAt: Long,
)

/** Upload receipts are kept apart from the records they describe. */
@Entity(tableName = "receipts")
data class ReceiptEntity(
    @PrimaryKey val recordId: String,
    val serverSeq: Long,
    val entryHash: String,
    val receivedAt: String,
    val warnings: String,
)

/** The one inspection being written. Drafts are editable; signing turns a draft into a record. */
@Entity(tableName = "drafts")
data class DraftEntity(
    @PrimaryKey val id: String,
    val json: String,
    val updatedAt: Long,
)

@Entity(tableName = "photos")
data class PhotoEntity(
    @PrimaryKey val sha256: String,
    val path: String,
    val mimeType: String,
    val sizeBytes: Long,
    val capturedAt: String,
    val uploaded: Boolean = false,
)

@Entity(tableName = "device_chain")
data class ChainEntity(
    @PrimaryKey val deviceId: String,
    val lastSeq: Long,
    val lastHash: String,
)

@Entity(tableName = "reference")
data class ReferenceEntity(
    @PrimaryKey val id: Int = 0,
    val json: String,
    @ColumnInfo(name = "fetched_at") val fetchedAt: Long,
)

@Dao
interface TieplateDao {
    @Insert(onConflict = OnConflictStrategy.ABORT)
    suspend fun insertRecord(r: RecordEntity)

    @Insert(onConflict = OnConflictStrategy.IGNORE)
    suspend fun insertRecordIfAbsent(r: RecordEntity): Long

    @Query("SELECT * FROM records ORDER BY signedAt")
    fun records(): Flow<List<RecordEntity>>

    @Query("SELECT * FROM records ORDER BY signedAt")
    suspend fun allRecords(): List<RecordEntity>

    @Query("SELECT * FROM records WHERE recordId = :id")
    suspend fun record(id: String): RecordEntity?

    @Query(
        "SELECT r.* FROM records r LEFT JOIN receipts c ON c.recordId = r.recordId " +
            "WHERE r.origin = 'LOCAL' AND c.recordId IS NULL ORDER BY r.deviceId, r.deviceSeq",
    )
    suspend fun pendingUploads(): List<RecordEntity>

    @Query("SELECT count(*) FROM records r LEFT JOIN receipts c ON c.recordId = r.recordId WHERE r.origin = 'LOCAL' AND c.recordId IS NULL")
    fun pendingCount(): Flow<Int>

    @Query("SELECT min(r.signedAt) FROM records r LEFT JOIN receipts c ON c.recordId = r.recordId WHERE r.origin = 'LOCAL' AND c.recordId IS NULL")
    fun oldestPending(): Flow<String?>

    @Upsert
    suspend fun saveReceipt(r: ReceiptEntity)

    @Query("SELECT * FROM receipts")
    fun receipts(): Flow<List<ReceiptEntity>>

    @Query("SELECT max(serverSeq) FROM receipts")
    suspend fun maxServerSeq(): Long?

    @Upsert
    suspend fun saveDraft(d: DraftEntity)

    @Query("SELECT * FROM drafts ORDER BY updatedAt DESC LIMIT 1")
    fun draft(): Flow<DraftEntity?>

    @Query("DELETE FROM drafts WHERE id = :id")
    suspend fun deleteDraft(id: String)

    @Upsert
    suspend fun savePhoto(p: PhotoEntity)

    @Query("SELECT * FROM photos WHERE uploaded = 0")
    suspend fun photosToUpload(): List<PhotoEntity>

    @Query("UPDATE photos SET uploaded = 1 WHERE sha256 = :sha")
    suspend fun markPhotoUploaded(sha: String)

    @Query("SELECT * FROM photos WHERE sha256 = :sha")
    suspend fun photo(sha: String): PhotoEntity?

    @Query("SELECT * FROM device_chain WHERE deviceId = :deviceId")
    suspend fun chain(deviceId: String): ChainEntity?

    @Upsert
    suspend fun saveChain(c: ChainEntity)

    @Upsert
    suspend fun saveReference(r: ReferenceEntity)

    @Query("SELECT * FROM reference WHERE id = 0")
    fun reference(): Flow<ReferenceEntity?>
}

@Database(
    entities = [RecordEntity::class, ReceiptEntity::class, DraftEntity::class, PhotoEntity::class, ChainEntity::class, ReferenceEntity::class],
    version = 1,
    exportSchema = true,
)
abstract class TieplateDatabase : RoomDatabase() {
    abstract fun dao(): TieplateDao

    companion object {
        /** Signed records are immutable on the device, as on the server. */
        val appendOnly =
            object : Callback() {
                override fun onCreate(db: SupportSQLiteDatabase) {
                    db.execSQL("CREATE TRIGGER records_no_update BEFORE UPDATE ON records BEGIN SELECT RAISE(ABORT, 'records are append-only'); END")
                    db.execSQL("CREATE TRIGGER records_no_delete BEFORE DELETE ON records BEGIN SELECT RAISE(ABORT, 'records are append-only'); END")
                    db.execSQL("CREATE TRIGGER receipts_no_delete BEFORE DELETE ON receipts BEGIN SELECT RAISE(ABORT, 'receipts are append-only'); END")
                }
            }

        fun open(
            context: Context,
            name: String = "tieplate.db",
        ): TieplateDatabase = Room.databaseBuilder(context, TieplateDatabase::class.java, name).addCallback(appendOnly).build()

        fun inMemory(context: Context): TieplateDatabase = Room.inMemoryDatabaseBuilder(context, TieplateDatabase::class.java).addCallback(appendOnly).build()
    }
}

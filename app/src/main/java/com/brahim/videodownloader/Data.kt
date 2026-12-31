package com.brahim.videodownloader

import android.content.Context
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Delete
import androidx.room.Entity
import androidx.room.Insert
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Room
import androidx.room.RoomDatabase
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow

/** سجل تحميل سابق، محلي فقط (SQLite عبر Room). */
@Entity(tableName = "history")
data class HistoryItem(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val title: String,
    val platform: String,
    val format: String,
    val quality: Int,
    val durationSec: Long,
    val sizeBytes: Long,
    /** content:// Uri من MediaStore أو مسار ملف على الأندرويد القديم */
    val uri: String,
    val thumbnailUrl: String? = null,
    val createdAt: Long
)

@Dao
interface HistoryDao {
    @Query("SELECT * FROM history ORDER BY createdAt DESC")
    fun observeAll(): Flow<List<HistoryItem>>

    @Insert
    suspend fun insert(item: HistoryItem): Long

    @Delete
    suspend fun delete(item: HistoryItem)
}

@Database(entities = [HistoryItem::class], version = 1, exportSchema = false)
abstract class AppDatabase : RoomDatabase() {
    abstract fun historyDao(): HistoryDao

    companion object {
        @Volatile
        private var instance: AppDatabase? = null

        fun get(context: Context): AppDatabase =
            instance ?: synchronized(this) {
                instance ?: Room.databaseBuilder(
                    context.applicationContext,
                    AppDatabase::class.java,
                    "video-downloader.db"
                ).build().also { instance = it }
            }
    }
}

/** نتيجة تحميل ناجح تعرضها الواجهة. */
data class ExtractResult(
    val title: String,
    val uploader: String?,
    val thumbnailUrl: String?,
    val platform: String,
    val format: String,
    val quality: Int,
    val durationSec: Long,
    val sizeBytes: Long,
    val uri: String,
    val savedWhere: String,
    val note: String? = null
)

sealed interface ExtractState {
    data object Idle : ExtractState
    data class Preparing(val message: String) : ExtractState
    data class Working(
        val stage: String,
        val progress: Float?, // null = غير محدد
        val title: String? = null
    ) : ExtractState

    data class Done(val result: ExtractResult) : ExtractState
    data class Failed(val message: String) : ExtractState
    data object Cancelled : ExtractState
}

/** حالة التحميل المشتركة بين الخدمة الأمامية والواجهة. */
object ExtractionState {
    val state = MutableStateFlow<ExtractState>(ExtractState.Idle)
    val engineReady = MutableStateFlow(false)
    val engineMessage = MutableStateFlow("جارٍ تحضير المحرك… أول تشغيل يفك ملفات كبيرة ويقدر يطوّل شوية.")
    val ytDlpVersion = MutableStateFlow<String?>(null)
}

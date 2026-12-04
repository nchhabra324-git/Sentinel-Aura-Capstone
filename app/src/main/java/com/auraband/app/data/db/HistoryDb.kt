package com.auraband.app.data.db

import android.content.Context
import androidx.room.Dao
import androidx.room.Database
import androidx.room.Embedded
import androidx.room.Entity
import androidx.room.ForeignKey
import androidx.room.Index
import androidx.room.Insert
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Relation
import androidx.room.Room
import androidx.room.RoomDatabase
import androidx.room.Transaction
import androidx.room.Update
import kotlinx.coroutines.flow.Flow

/** One alert episode: from the first PENDING/ALERT until CANCELLED or IDLE. */
@Entity(tableName = "alerts")
data class AlertEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val startedAt: Long,
    /** FALL, SCREAM, SOS or FALL+SCREAM (the latest source seen in this episode). */
    val source: String,
    /** Plain-language result shown in History, e.g. "Alert sent to 2 of 2 contacts". */
    val outcome: String,
    val latitude: Double? = null,
    val longitude: Double? = null,
    val accuracyM: Float? = null,
    val endedAt: Long? = null,
)

/** One SMS we tried to send, and whether it worked. */
@Entity(
    tableName = "sms_log",
    foreignKeys = [ForeignKey(AlertEntity::class, parentColumns = ["id"], childColumns = ["alertId"], onDelete = ForeignKey.CASCADE)],
    indices = [Index("alertId")],
)
data class SmsLogEntity(
    @PrimaryKey(autoGenerate = true) val id: Long = 0,
    val alertId: Long,
    val time: Long,
    /** "Alert", "Map link", "Update", "Live update", "I'm OK", "Location follow-up" */
    val kind: String,
    val contactName: String,
    val phone: String,
    val success: Boolean,
    val error: String? = null,
)

data class AlertWithSms(
    @Embedded val alert: AlertEntity,
    @Relation(parentColumn = "id", entityColumn = "alertId") val sms: List<SmsLogEntity>,
)

@Dao
interface AlertDao {
    @Insert suspend fun insertAlert(alert: AlertEntity): Long
    @Update suspend fun updateAlert(alert: AlertEntity)
    @Insert suspend fun insertSms(sms: SmsLogEntity)

    @Transaction
    @Query("SELECT * FROM alerts ORDER BY startedAt DESC")
    fun observeAll(): Flow<List<AlertWithSms>>

    @Query("DELETE FROM alerts")
    suspend fun clearAll()
}

@Database(entities = [AlertEntity::class, SmsLogEntity::class], version = 1, exportSchema = false)
abstract class AuraDatabase : RoomDatabase() {
    abstract fun alertDao(): AlertDao

    companion object {
        fun create(context: Context): AuraDatabase =
            Room.databaseBuilder(context.applicationContext, AuraDatabase::class.java, "aura.db").build()
    }
}

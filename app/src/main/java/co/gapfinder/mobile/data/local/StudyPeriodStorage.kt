package co.gapfinder.mobile.data.local

import androidx.room.Dao
import androidx.room.Entity
import androidx.room.Index
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Transaction
import co.gapfinder.mobile.domain.StudyPeriod
import co.gapfinder.mobile.domain.StudySync
import java.time.LocalDateTime

/**
 * Study period saved on the phone (Study Mode). The phone is the source: the screen and the Match tab
 * read from here, so the study mode works without connection. [sync] says what is missing on the backend.
 */
@Entity(tableName = "study_periods", indices = [Index("memberId")])
data class StudyPeriodEntity(
    @PrimaryKey val clientId: String,
    val memberId: Int,
    val serverId: Int?,
    val startsAt: LocalDateTime,
    val endsAt: LocalDateTime,
    val gapId: Int?,
    /** Name of [StudySync]: PENDING, SYNCED or REMOVING. */
    val sync: String,
)

@Dao
interface StudyPeriodDao {
    @Query("SELECT * FROM study_periods WHERE memberId = :memberId ORDER BY startsAt")
    suspend fun periodsOf(memberId: Int): List<StudyPeriodEntity>

    @Query("SELECT * FROM study_periods WHERE clientId = :clientId")
    suspend fun find(clientId: String): StudyPeriodEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun save(period: StudyPeriodEntity)

    @Query("DELETE FROM study_periods WHERE clientId = :clientId")
    suspend fun delete(clientId: String)

    @Query("DELETE FROM study_periods WHERE memberId = :memberId")
    suspend fun clear(memberId: Int)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun saveAll(periods: List<StudyPeriodEntity>)

    /** Replaces what the phone has for the user with the result of the merge, in one transaction. */
    @Transaction
    suspend fun replace(memberId: Int, periods: List<StudyPeriodEntity>) {
        clear(memberId)
        saveAll(periods)
    }
}

internal fun StudyPeriod.toEntity() = StudyPeriodEntity(
    clientId = clientId,
    memberId = memberId,
    serverId = serverId,
    startsAt = startsAt,
    endsAt = endsAt,
    gapId = gapId,
    sync = sync.name,
)

internal fun StudyPeriodEntity.toPeriod() = StudyPeriod(
    clientId = clientId,
    serverId = serverId,
    memberId = memberId,
    startsAt = startsAt,
    endsAt = endsAt,
    gapId = gapId,
    sync = runCatching { StudySync.valueOf(sync) }.getOrDefault(StudySync.Pending),
)

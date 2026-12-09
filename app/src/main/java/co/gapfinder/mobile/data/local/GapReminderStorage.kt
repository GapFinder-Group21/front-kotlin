package co.gapfinder.mobile.data.local

import androidx.room.Dao
import androidx.room.Entity
import androidx.room.Index
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.PrimaryKey
import androidx.room.Query
import androidx.room.Transaction
import java.time.LocalDateTime

/** En qué va un recordatorio de gap. */
enum class ReminderStatus { PLANNED, SHOWN, OPENED }

/**
 * Estrategia: local storage (Sprint 3, Nicolás Godoy). Un recordatorio de gap guardado en el teléfono.
 * Room guarda el plan de la semana (qué gap, a qué hora suena), así el recordatorio suena sin red y aunque se
 * cierre la app, y guarda cuándo se mostró y cuándo se tocó para reportarlo después al backend (BQ 19).
 * La clave es [clientId], el UUID que también recibe el backend, así el mismo recordatorio nunca queda dos veces.
 */
@Entity(tableName = "gap_reminders", indices = [Index("memberId")])
data class GapReminderEntity(
    @PrimaryKey val clientId: String,
    val memberId: Int,
    val gapId: Int,
    val gapStart: LocalDateTime,
    val gapEnd: LocalDateTime,
    /** Hora a la que suena: inicio del gap + [offsetMinutes]. */
    val fireAt: LocalDateTime,
    val offsetMinutes: Int,
    /** De dónde salió la hora: USER, GLOBAL, DEFAULT o START (los mismos nombres que el backend). */
    val timing: String,
    val status: ReminderStatus,
    val shownAt: LocalDateTime? = null,
    val openedAt: LocalDateTime? = null,
)

@Dao
abstract class GapReminderDao {
    /** Recordatorios que todavía van a sonar, del más próximo al más lejano. */
    @Query("SELECT * FROM gap_reminders WHERE memberId = :memberId AND status = 'PLANNED' AND fireAt >= :from ORDER BY fireAt")
    abstract suspend fun upcoming(memberId: Int, from: LocalDateTime): List<GapReminderEntity>

    /** Gaps que ya tuvieron recordatorio (mostrado o tocado): no se vuelven a planear. */
    @Query("SELECT gapId FROM gap_reminders WHERE memberId = :memberId AND status != 'PLANNED'")
    abstract suspend fun remindedGapIds(memberId: Int): List<Int>

    @Query("SELECT * FROM gap_reminders WHERE clientId = :clientId")
    abstract suspend fun byClientId(clientId: String): GapReminderEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    abstract suspend fun put(row: GapReminderEntity)

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    protected abstract suspend fun putAll(rows: List<GapReminderEntity>)

    @Query("DELETE FROM gap_reminders WHERE memberId = :memberId AND status = 'PLANNED'")
    protected abstract suspend fun dropPlanned(memberId: Int)

    /** Los ya mostrados de gaps que terminaron hace más de [before] ya no sirven (el backend los tiene). */
    @Query("DELETE FROM gap_reminders WHERE memberId = :memberId AND status != 'PLANNED' AND gapEnd < :before")
    abstract suspend fun dropOld(memberId: Int, before: LocalDateTime)

    /** Cambia el plan completo en una sola transacción: o queda el plan nuevo entero o el anterior. */
    @Transaction
    open suspend fun replacePlan(memberId: Int, rows: List<GapReminderEntity>) {
        dropPlanned(memberId)
        putAll(rows)
    }
}

package com.example.data.local

import androidx.room.Dao
import androidx.room.Delete
import androidx.room.Insert
import androidx.room.OnConflictStrategy
import androidx.room.Query
import androidx.room.Transaction
import androidx.room.Update
import com.example.data.model.HolidayEntity
import com.example.data.model.PeriodEntity
import com.example.data.model.TimetableEntity
import kotlinx.coroutines.flow.Flow

@Dao
interface TimetableDao {
    @Query("SELECT * FROM timetables ORDER BY isActive DESC, updatedAtEpochMs DESC")
    fun observeAllTimetables(): Flow<List<TimetableEntity>>

    @Query("SELECT * FROM timetables ORDER BY isActive DESC, updatedAtEpochMs DESC")
    suspend fun getAllTimetablesOnce(): List<TimetableEntity>

    @Query("SELECT * FROM timetables WHERE isActive = 1 LIMIT 1")
    fun observeActiveTimetable(): Flow<TimetableEntity?>

    @Query("SELECT * FROM timetables WHERE isActive = 1 LIMIT 1")
    suspend fun getActiveTimetable(): TimetableEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertTimetable(timetable: TimetableEntity): Long

    @Update
    suspend fun updateTimetable(timetable: TimetableEntity)

    @Query("UPDATE timetables SET isActive = 0")
    suspend fun clearActiveFlags()

    @Query("UPDATE timetables SET isActive = 1, updatedAtEpochMs = :now WHERE id = :timetableId")
    suspend fun setActiveTimetable(timetableId: Long, now: Long = System.currentTimeMillis())

    @Query("DELETE FROM timetables WHERE id = :timetableId")
    suspend fun deleteTimetableById(timetableId: Long)

    @Query(
        """
        SELECT p.* FROM periods p
        INNER JOIN timetables t ON p.timetableId = t.id
        WHERE t.isActive = 1
        ORDER BY p.dayOfWeek ASC, p.startMinutes ASC, p.periodNumber ASC
        """
    )
    fun observeActivePeriods(): Flow<List<PeriodEntity>>

    @Query(
        """
        SELECT p.* FROM periods p
        INNER JOIN timetables t ON p.timetableId = t.id
        WHERE t.isActive = 1
        ORDER BY p.dayOfWeek ASC, p.startMinutes ASC, p.periodNumber ASC
        """
    )
    suspend fun getActivePeriodsOnce(): List<PeriodEntity>

    @Query(
        """
        SELECT p.* FROM periods p
        INNER JOIN timetables t ON p.timetableId = t.id
        WHERE t.isActive = 1 AND p.dayOfWeek = :dayOfWeek
        ORDER BY p.startMinutes ASC, p.periodNumber ASC
        """
    )
    suspend fun getActivePeriodsForDayOnce(dayOfWeek: Int): List<PeriodEntity>

    @Query("SELECT * FROM periods WHERE id = :periodId LIMIT 1")
    suspend fun getPeriodById(periodId: Long): PeriodEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertPeriod(period: PeriodEntity): Long

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertPeriods(periods: List<PeriodEntity>)

    @Update
    suspend fun updatePeriod(period: PeriodEntity)

    @Delete
    suspend fun deletePeriod(period: PeriodEntity)

    @Query("DELETE FROM periods WHERE id = :periodId")
    suspend fun deletePeriodById(periodId: Long)

    @Query("DELETE FROM periods WHERE timetableId = :timetableId")
    suspend fun deletePeriodsForTimetable(timetableId: Long)

    @Transaction
    suspend fun createAndActivateTimetable(
        name: String,
        sourceType: String,
        periods: List<PeriodEntity>
    ): Long {
        clearActiveFlags()
        val id = insertTimetable(
            TimetableEntity(
                name = name.ifBlank { "My Timetable" },
                sourceType = sourceType,
                isActive = true
            )
        )
        insertPeriods(periods.map { it.copy(id = 0, timetableId = id) })
        return id
    }

    @Transaction
    suspend fun replaceActiveTimetable(
        timetableId: Long,
        newName: String,
        sourceType: String,
        periods: List<PeriodEntity>
    ) {
        deletePeriodsForTimetable(timetableId)
        updateTimetable(
            TimetableEntity(
                id = timetableId,
                name = newName.ifBlank { "My Timetable" },
                sourceType = sourceType,
                updatedAtEpochMs = System.currentTimeMillis(),
                isActive = true
            )
        )
        insertPeriods(periods.map { it.copy(id = 0, timetableId = timetableId) })
    }

    @Query("SELECT * FROM holidays ORDER BY dateKey ASC")
    fun observeHolidays(): Flow<List<HolidayEntity>>

    @Query("SELECT * FROM holidays WHERE dateKey = :dateKey LIMIT 1")
    suspend fun getHolidayByDate(dateKey: String): HolidayEntity?

    @Insert(onConflict = OnConflictStrategy.REPLACE)
    suspend fun insertHoliday(holiday: HolidayEntity)

    @Query("DELETE FROM holidays WHERE dateKey = :dateKey")
    suspend fun deleteHoliday(dateKey: String)
}

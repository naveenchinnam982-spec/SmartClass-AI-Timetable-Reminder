package com.example.data.repository

import com.example.data.local.TimetableDao
import com.example.data.model.DraftPeriod
import com.example.data.model.HolidayEntity
import com.example.data.model.PeriodEntity
import com.example.data.model.ScheduleValidator
import com.example.data.model.TimetableEntity
import kotlinx.coroutines.flow.Flow

class TimetableRepository(
    private val dao: TimetableDao
) {
    val allTimetables: Flow<List<TimetableEntity>> = dao.observeAllTimetables()
    val activeTimetable: Flow<TimetableEntity?> = dao.observeActiveTimetable()
    val activePeriods: Flow<List<PeriodEntity>> = dao.observeActivePeriods()
    val holidays: Flow<List<HolidayEntity>> = dao.observeHolidays()

    suspend fun getActivePeriodsOnce(): List<PeriodEntity> = dao.getActivePeriodsOnce()

    suspend fun getActivePeriodsForDayOnce(dayOfWeek: Int): List<PeriodEntity> =
        dao.getActivePeriodsForDayOnce(dayOfWeek)

    suspend fun getPeriodById(id: Long): PeriodEntity? = dao.getPeriodById(id)

    suspend fun getActiveTimetableOnce(): TimetableEntity? = dao.getActiveTimetable()

    suspend fun getAllTimetablesOnce(): List<TimetableEntity> = dao.getAllTimetablesOnce()

    suspend fun ensureActiveTimetable(defaultName: String = "My Timetable"): Long {
        val current = dao.getActiveTimetable()
        if (current != null) return current.id
        return dao.insertTimetable(
            TimetableEntity(
                name = defaultName,
                sourceType = "MANUAL",
                isActive = true
            )
        )
    }

    suspend fun saveExtractedTimetable(
        title: String,
        sourceType: String,
        drafts: List<DraftPeriod>,
        replaceActive: Boolean
    ): Long {
        val validDrafts = drafts.filter {
            it.isSelected &&
                it.subjectName.isNotBlank() &&
                it.startMinutes != null &&
                it.endMinutes != null &&
                it.endMinutes > it.startMinutes
        }
        val entities = validDrafts.map { d ->
            PeriodEntity(
                timetableId = 0,
                dayOfWeek = d.dayOfWeek,
                periodNumber = d.periodNumber,
                subjectName = d.subjectName.trim(),
                facultyName = d.facultyName.trim(),
                roomNumber = d.roomNumber.trim(),
                startMinutes = d.startMinutes!!,
                endMinutes = d.endMinutes!!,
                type = d.periodType.name,
                colorIndex = ScheduleValidator.colorIndexForSubject(d.subjectName, d.periodType),
                isReminderEnabled = true
            )
        }

        val currentActive = dao.getActiveTimetable()
        return if (replaceActive && currentActive != null) {
            dao.replaceActiveTimetable(
                timetableId = currentActive.id,
                newName = title,
                sourceType = sourceType,
                periods = entities
            )
            currentActive.id
        } else {
            dao.createAndActivateTimetable(
                name = title,
                sourceType = sourceType,
                periods = entities
            )
        }
    }

    suspend fun upsertPeriod(period: PeriodEntity): Long {
        val timetableId = if (period.timetableId == 0L) {
            ensureActiveTimetable()
        } else {
            period.timetableId
        }
        val colored = period.copy(
            timetableId = timetableId,
            colorIndex = ScheduleValidator.colorIndexForSubject(period.subjectName, period.periodType)
        )
        return if (colored.id == 0L) {
            dao.insertPeriod(colored)
        } else {
            dao.updatePeriod(colored)
            colored.id
        }
    }

    suspend fun deletePeriodById(periodId: Long) = dao.deletePeriodById(periodId)

    suspend fun activateTimetable(timetableId: Long) {
        dao.clearActiveFlags()
        dao.setActiveTimetable(timetableId)
    }

    suspend fun deleteTimetable(timetableId: Long) {
        dao.deleteTimetableById(timetableId)
    }

    suspend fun renameTimetable(timetable: TimetableEntity, newName: String) {
        dao.updateTimetable(
            timetable.copy(
                name = newName.trim().ifBlank { timetable.name },
                updatedAtEpochMs = System.currentTimeMillis()
            )
        )
    }

    suspend fun isHoliday(dateKey: String): HolidayEntity? = dao.getHolidayByDate(dateKey)

    suspend fun addHoliday(dateKey: String, label: String) {
        dao.insertHoliday(HolidayEntity(dateKey = dateKey, label = label.trim().ifBlank { "Holiday" }))
    }

    suspend fun removeHoliday(dateKey: String) = dao.deleteHoliday(dateKey)
}

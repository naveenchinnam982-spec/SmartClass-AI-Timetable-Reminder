package com.example.ui.viewmodel

import android.app.Application
import android.graphics.Bitmap
import android.net.Uri
import android.util.Log
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import com.example.SmartClassApp
import com.example.ai.ExtractionErrorCategory
import com.example.ai.ExtractionStage
import com.example.ai.ParsedUploadPayload
import com.example.ai.TimetableExtractionException
import com.example.ai.TimetableFileParser
import com.example.ai.UploadInputKind
import com.example.data.local.NotificationSoundMode
import com.example.data.local.ThemeMode
import com.example.data.local.UserPreferences
import com.example.data.local.VibrationPattern
import com.example.data.model.DayOfWeekType
import com.example.data.model.DraftPeriod
import com.example.data.model.HolidayEntity
import com.example.data.model.PeriodEntity
import com.example.data.model.PeriodType
import com.example.data.model.PeriodValidationIssue
import com.example.data.model.ScheduleValidator
import com.example.data.model.TimetableEntity
import com.example.data.model.TimeFormatUtils
import com.example.notification.NotificationHelper
import com.example.notification.NotificationSystemStatus
import com.example.notification.PermissionUtils
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.TimeoutCancellationException
import kotlinx.coroutines.delay
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.util.Calendar

private const val TAG = "SmartClassViewModel"

sealed interface AiExtractionUiState {
    data object Idle : AiExtractionUiState
    data class Processing(
        val currentStage: ExtractionStage,
        val statusMessage: String,
        val fileName: String,
        val inputKind: UploadInputKind,
        val pagesInfo: String? = null,
        val startedAtEpochMs: Long = System.currentTimeMillis()
    ) : AiExtractionUiState
    data class Success(
        val periodCount: Int,
        val warningCount: Int,
        val durationMs: Long = 0L,
        val modeLabel: String = ""
    ) : AiExtractionUiState
    data class Error(
        val errorTitle: String,
        val message: String,
        val fileName: String,
        val errorCategory: ExtractionErrorCategory = ExtractionErrorCategory.UNKNOWN,
        val isRetryable: Boolean = true
    ) : AiExtractionUiState
}

data class DraftPreviewState(
    val title: String = "My Timetable",
    val sourceType: String = "AI_IMAGE",
    val extractionNotes: String = "",
    val replaceActive: Boolean = true,
    val periods: List<DraftPeriod> = emptyList(),
    val validationIssues: Map<String, List<PeriodValidationIssue>> = emptyMap(),
    val isSaving: Boolean = false,
    val saveError: String? = null
) {
    val selectedCount: Int get() = periods.count { it.isSelected }
    val blockingCount: Int get() = validationIssues.values.flatten().count { it.isBlocking }
    val warningCount: Int get() = validationIssues.values.flatten().count { !it.isBlocking }
    val canSave: Boolean get() = selectedCount > 0 && blockingCount == 0 && !isSaving
}

data class SelectedUploadState(
    val fileName: String = "",
    val kind: UploadInputKind = UploadInputKind.IMAGE,
    val previewBitmap: Bitmap? = null,
    val mimeType: String = "",
    val fileSizeBytes: Long = 0L,
    val originalSizeBytes: Long = 0L,
    val imageWidth: Int = 0,
    val imageHeight: Int = 0,
    val pdfPageSummary: String? = null,
    val payload: ParsedUploadPayload? = null,
    val manualText: String = "",
    val parseError: String? = null,
    val isParsingFile: Boolean = false,
    val parsingStatusMessage: String = "Reading timetable..."
)

class SmartClassViewModel(application: Application) : AndroidViewModel(application) {
    private val app = application as SmartClassApp
    private val timetableRepo = app.timetableRepository
    private val prefsRepo = app.preferencesRepository
    private val alarmScheduler = app.alarmScheduler
    private val aiExtractor = app.aiExtractor

    val preferences: StateFlow<UserPreferences> = prefsRepo.preferences
        .stateIn(viewModelScope, SharingStarted.Eagerly, UserPreferences())

    val allTimetables: StateFlow<List<TimetableEntity>> = timetableRepo.allTimetables
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val activeTimetable: StateFlow<TimetableEntity?> = timetableRepo.activeTimetable
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), null)

    val activePeriods: StateFlow<List<PeriodEntity>> = timetableRepo.activePeriods
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    val holidays: StateFlow<List<HolidayEntity>> = timetableRepo.holidays
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5000), emptyList())

    private val _selectedWeekDay = MutableStateFlow(DayOfWeekType.today())
    val selectedWeekDay: StateFlow<DayOfWeekType> = _selectedWeekDay.asStateFlow()

    private val _currentTimeTick = MutableStateFlow(Calendar.getInstance())
    val currentTimeTick: StateFlow<Calendar> = _currentTimeTick.asStateFlow()

    private val _uploadState = MutableStateFlow(SelectedUploadState())
    val uploadState: StateFlow<SelectedUploadState> = _uploadState.asStateFlow()

    private val _aiState = MutableStateFlow<AiExtractionUiState>(AiExtractionUiState.Idle)
    val aiState: StateFlow<AiExtractionUiState> = _aiState.asStateFlow()

    private val _draftPreview = MutableStateFlow(DraftPreviewState())
    val draftPreview: StateFlow<DraftPreviewState> = _draftPreview.asStateFlow()

    private val _systemStatus = MutableStateFlow(PermissionUtils.getSystemStatus(application))
    val systemStatus: StateFlow<NotificationSystemStatus> = _systemStatus.asStateFlow()

    private val _scheduledAlarmCount = MutableStateFlow(alarmScheduler.getScheduledAlarmCount())
    val scheduledAlarmCount: StateFlow<Int> = _scheduledAlarmCount.asStateFlow()

    private val _statusToastMessage = MutableStateFlow<String?>(null)
    val statusToastMessage: StateFlow<String?> = _statusToastMessage.asStateFlow()

    private val _isOnline = MutableStateFlow(aiExtractor.isNetworkAvailable())
    val isOnline: StateFlow<Boolean> = _isOnline.asStateFlow()

    private val _isStartupReady = MutableStateFlow(false)
    val isStartupReady: StateFlow<Boolean> = _isStartupReady.asStateFlow()

    private val _startupHasTimetable = MutableStateFlow(false)
    val startupHasTimetable: StateFlow<Boolean> = _startupHasTimetable.asStateFlow()

    private var fileLoadJob: Job? = null
    private var extractionJob: Job? = null

    init {
        viewModelScope.launch {
            val loadedPrefs = prefsRepo.getCurrent()
            val savedPeriods = timetableRepo.getActivePeriodsOnce()
            val hasSaved = savedPeriods.isNotEmpty() || timetableRepo.getActiveTimetableOnce() != null
            if (hasSaved && !loadedPrefs.initialSetupCompleted) {
                prefsRepo.setInitialSetupCompleted(true)
            }
            _startupHasTimetable.value = hasSaved
            // Sync alarms on cold start only if fingerprint changed or registry is empty (prevents duplicate churn).
            if (hasSaved) {
                val count = alarmScheduler.rescheduleAll(force = false)
                _scheduledAlarmCount.value = count
            }
            _isStartupReady.value = true
        }
        viewModelScope.launch {
            var lastDateKey = TimeFormatUtils.formatDateKey()
            while (true) {
                val now = Calendar.getInstance()
                _currentTimeTick.value = now
                val currentDateKey = TimeFormatUtils.formatDateKey(now)
                if (currentDateKey != lastDateKey) {
                    lastDateKey = currentDateKey
                    syncAlarmsInternal()
                }
                delay(1_000L)
            }
        }
        refreshSystemStatus()
    }

    fun clearToast() {
        _statusToastMessage.value = null
    }

    fun showMessage(message: String) {
        _statusToastMessage.value = message
    }

    fun refreshSystemStatus() {
        _systemStatus.value = PermissionUtils.getSystemStatus(app)
        _scheduledAlarmCount.value = alarmScheduler.getScheduledAlarmCount()
        _isOnline.value = aiExtractor.isNetworkAvailable()
    }

    fun selectWeekDay(day: DayOfWeekType) {
        _selectedWeekDay.value = day
    }

    // --- Onboarding & Profile ---
    fun completeOnboarding(name: String, onDone: () -> Unit) {
        viewModelScope.launch {
            prefsRepo.completeOnboarding(name)
            syncAlarmsInternal()
            onDone()
        }
    }

    fun updateStudentName(name: String) {
        viewModelScope.launch { prefsRepo.updateStudentName(name) }
    }

    fun updateThemeMode(mode: ThemeMode) {
        viewModelScope.launch { prefsRepo.updateThemeMode(mode) }
    }

    // --- Upload & AI Extraction ---
    fun onPickerError(message: String) {
        Log.e(TAG, "File/Image picker failed: $message")
        _uploadState.update { it.copy(isParsingFile = false, parseError = message) }
    }

    fun onImagePicked(uri: Uri) {
        fileLoadJob?.cancel()
        fileLoadJob = viewModelScope.launch {
            Log.d(TAG, "Image selected: scheme=${uri.scheme}, authority=${uri.authority}")
            _uploadState.update {
                it.copy(
                    isParsingFile = true,
                    parseError = null,
                    parsingStatusMessage = "Reading and optimizing image..."
                )
            }
            TimetableFileParser.loadImage(app, uri)
                .onSuccess { payload ->
                    _uploadState.update {
                        it.copy(
                            fileName = payload.fileName,
                            kind = UploadInputKind.IMAGE,
                            previewBitmap = payload.bitmap,
                            mimeType = payload.mimeType,
                            fileSizeBytes = payload.sizeBytes,
                            originalSizeBytes = payload.originalSizeBytes,
                            imageWidth = payload.width,
                            imageHeight = payload.height,
                            pdfPageSummary = null,
                            payload = payload,
                            parseError = null,
                            isParsingFile = false
                        )
                    }
                }
                .onFailure { err ->
                    if (err is CancellationException) throw err
                    Log.e(TAG, "Image load failed for scheme=${uri.scheme}", err)
                    _uploadState.update {
                        it.copy(
                            isParsingFile = false,
                            parseError = err.localizedMessage ?: "Failed to read the selected image. Try another JPG, PNG, or WEBP file."
                        )
                    }
                }
        }
    }

    fun onDocumentPicked(uri: Uri) {
        fileLoadJob?.cancel()
        fileLoadJob = viewModelScope.launch {
            Log.d(TAG, "Document selected: scheme=${uri.scheme}, authority=${uri.authority}")
            _uploadState.update {
                it.copy(
                    isParsingFile = true,
                    parseError = null,
                    parsingStatusMessage = "Reading timetable..."
                )
            }
            TimetableFileParser.loadDocument(app, uri) { msg ->
                _uploadState.update { it.copy(parsingStatusMessage = msg) }
            }
                .onSuccess { payload ->
                    when (payload) {
                        is ParsedUploadPayload.ImagePayload -> _uploadState.update {
                            it.copy(
                                fileName = payload.fileName,
                                kind = UploadInputKind.IMAGE,
                                previewBitmap = payload.bitmap,
                                mimeType = payload.mimeType,
                                fileSizeBytes = payload.sizeBytes,
                                originalSizeBytes = payload.originalSizeBytes,
                                imageWidth = payload.width,
                                imageHeight = payload.height,
                                pdfPageSummary = null,
                                payload = payload,
                                parseError = null,
                                isParsingFile = false
                            )
                        }
                        is ParsedUploadPayload.PdfPayload -> _uploadState.update {
                            it.copy(
                                fileName = payload.fileName,
                                kind = UploadInputKind.PDF,
                                previewBitmap = payload.previewBitmap,
                                mimeType = "application/pdf",
                                fileSizeBytes = payload.optimizedSizeBytes,
                                originalSizeBytes = payload.originalSizeBytes,
                                imageWidth = 0,
                                imageHeight = 0,
                                pdfPageSummary = payload.processingSummary,
                                payload = payload,
                                parseError = null,
                                isParsingFile = false
                            )
                        }
                        is ParsedUploadPayload.TextPayload -> _uploadState.update {
                            it.copy(
                                fileName = payload.fileName,
                                kind = payload.kind,
                                previewBitmap = null,
                                mimeType = "text/plain",
                                fileSizeBytes = payload.extractedText.toByteArray(Charsets.UTF_8).size.toLong(),
                                originalSizeBytes = payload.originalSizeBytes,
                                imageWidth = 0,
                                imageHeight = 0,
                                pdfPageSummary = null,
                                payload = payload,
                                manualText = payload.extractedText,
                                parseError = null,
                                isParsingFile = false
                            )
                        }
                    }
                }
                .onFailure { err ->
                    if (err is CancellationException) throw err
                    Log.e(TAG, "Document load failed for scheme=${uri.scheme}", err)
                    _uploadState.update {
                        it.copy(
                            isParsingFile = false,
                            parseError = err.localizedMessage ?: "Failed to read document."
                        )
                    }
                }
        }
    }

    fun updateManualText(text: String) {
        _uploadState.update {
            it.copy(
                manualText = text,
                kind = UploadInputKind.TEXT,
                fileName = if (it.payload == null || it.kind == UploadInputKind.TEXT) "Pasted timetable text" else it.fileName,
                parseError = null
            )
        }
    }

    fun clearSelectedUpload() {
        fileLoadJob?.cancel()
        extractionJob?.cancel()
        _uploadState.value = SelectedUploadState()
        _aiState.value = AiExtractionUiState.Idle
    }

    fun cancelAiExtraction() {
        extractionJob?.cancel()
        extractionJob = null
        _aiState.value = AiExtractionUiState.Idle
        Log.i(TAG, "AI extraction canceled by user")
    }

    fun startAiExtraction(
        useTextInput: Boolean,
        forceRetry: Boolean = false,
        onNavigateToProcessing: () -> Unit
    ) {
        if (extractionJob?.isActive == true && !forceRetry) {
            Log.d(TAG, "Ignoring duplicate extraction trigger while already running")
            return
        }
        extractionJob?.cancel()

        val current = _uploadState.value
        val payload = if (useTextInput) {
            if (current.manualText.isBlank()) {
                _uploadState.update { it.copy(parseError = "Please paste your timetable text first.") }
                return
            }
            ParsedUploadPayload.TextPayload(
                fileName = "Pasted timetable text",
                kind = UploadInputKind.TEXT,
                extractedText = current.manualText.trim()
            )
        } else {
            val selected = current.payload ?: run {
                _uploadState.update { it.copy(parseError = "Please select an image, PDF, or Excel/CSV file first.") }
                return
            }
            if (selected is ParsedUploadPayload.ImagePayload && selected.imageBytes.isEmpty()) {
                _uploadState.update { it.copy(parseError = "The selected image has no readable data. Please pick another image.") }
                return
            }
            selected
        }

        val kind = when (payload) {
            is ParsedUploadPayload.ImagePayload -> UploadInputKind.IMAGE
            is ParsedUploadPayload.PdfPayload -> UploadInputKind.PDF
            is ParsedUploadPayload.TextPayload -> payload.kind
        }
        val fileName = when (payload) {
            is ParsedUploadPayload.ImagePayload -> payload.fileName
            is ParsedUploadPayload.PdfPayload -> payload.fileName
            is ParsedUploadPayload.TextPayload -> payload.fileName
        }
        val pagesInfo = if (payload is ParsedUploadPayload.PdfPayload) payload.processingSummary else null
        val startedAt = System.currentTimeMillis()

        _isOnline.value = aiExtractor.isNetworkAvailable()
        _aiState.value = AiExtractionUiState.Processing(
            currentStage = ExtractionStage.READING_FILE,
            statusMessage = "Reading uploaded file...",
            fileName = fileName,
            inputKind = kind,
            pagesInfo = pagesInfo,
            startedAtEpochMs = startedAt
        )
        onNavigateToProcessing()

        extractionJob = viewModelScope.launch {
            try {
                val result = aiExtractor.extractTimetableWithMetrics(payload) { progress ->
                    _aiState.value = AiExtractionUiState.Processing(
                        currentStage = progress.stage,
                        statusMessage = progress.detail,
                        fileName = fileName,
                        inputKind = kind,
                        pagesInfo = progress.pagesInfo ?: pagesInfo,
                        startedAtEpochMs = startedAt
                    )
                }
                val draft = result.draft
                val issues = ScheduleValidator.validateDrafts(draft.periods)
                _draftPreview.value = DraftPreviewState(
                    title = draft.suggestedTitle,
                    sourceType = draft.sourceType,
                    extractionNotes = draft.extractionNotes,
                    replaceActive = activeTimetable.value != null,
                    periods = draft.periods,
                    validationIssues = issues
                )
                val warnCount = issues.values.flatten().size
                _aiState.value = AiExtractionUiState.Success(
                    periodCount = draft.periods.size,
                    warningCount = warnCount,
                    durationMs = result.metrics.totalMs,
                    modeLabel = result.metrics.processingMode
                )
            } catch (e: TimeoutCancellationException) {
                Log.e(TAG, "AI extraction timed out", e)
                _aiState.value = AiExtractionUiState.Error(
                    errorTitle = ExtractionErrorCategory.TIMEOUT.title,
                    message = "Extraction timed out waiting for Gemini AI. Check your internet speed and retry, or upload a tighter screenshot.",
                    fileName = fileName,
                    errorCategory = ExtractionErrorCategory.TIMEOUT,
                    isRetryable = true
                )
            } catch (e: CancellationException) {
                throw e
            } catch (e: TimetableExtractionException) {
                Log.e(TAG, "AI extraction failed [${e.category}]: ${e.message}", e)
                _aiState.value = AiExtractionUiState.Error(
                    errorTitle = e.category.title,
                    message = e.message,
                    fileName = fileName,
                    errorCategory = e.category,
                    isRetryable = e.category.isRetryable
                )
            } catch (e: Exception) {
                Log.e(TAG, "AI timetable extraction failed", e)
                val classified = aiExtractor.classifyAiException(e)
                _aiState.value = AiExtractionUiState.Error(
                    errorTitle = classified.category.title,
                    message = classified.message,
                    fileName = fileName,
                    errorCategory = classified.category,
                    isRetryable = classified.category.isRetryable
                )
            } finally {
                extractionJob = null
            }
        }
    }

    fun resetAiState() {
        extractionJob?.cancel()
        extractionJob = null
        _aiState.value = AiExtractionUiState.Idle
    }

    // --- Draft Preview & Correction ---
    fun updateDraftTitle(title: String) {
        _draftPreview.update { it.copy(title = title) }
    }

    fun updateDraftReplaceActive(replace: Boolean) {
        _draftPreview.update { it.copy(replaceActive = replace) }
    }

    fun toggleDraftPeriodSelected(localId: String) {
        _draftPreview.update { state ->
            val updated = state.periods.map {
                if (it.localId == localId) it.copy(isSelected = !it.isSelected) else it
            }
            state.copy(periods = updated, validationIssues = ScheduleValidator.validateDrafts(updated))
        }
    }

    fun upsertDraftPeriod(draft: DraftPeriod) {
        _draftPreview.update { state ->
            val exists = state.periods.any { it.localId == draft.localId }
            val updated = if (exists) {
                state.periods.map { if (it.localId == draft.localId) draft.copy(aiWarning = null) else it }
            } else {
                state.periods + draft
            }.sortedWith(
                compareBy<DraftPeriod> { it.dayOfWeek }
                    .thenBy { it.startMinutes ?: Int.MAX_VALUE }
                    .thenBy { it.periodNumber }
            )
            state.copy(periods = updated, validationIssues = ScheduleValidator.validateDrafts(updated), saveError = null)
        }
    }

    fun deleteDraftPeriod(localId: String) {
        _draftPreview.update { state ->
            val updated = state.periods.filterNot { it.localId == localId }
            state.copy(periods = updated, validationIssues = ScheduleValidator.validateDrafts(updated), saveError = null)
        }
    }

    fun saveDraftTimetable(onSaved: () -> Unit) {
        val state = _draftPreview.value
        if (!state.canSave) {
            _draftPreview.update {
                it.copy(saveError = "Please fix missing timings or select at least one period before saving.")
            }
            return
        }

        viewModelScope.launch {
            _draftPreview.update { it.copy(isSaving = true, saveError = null) }
            try {
                timetableRepo.saveExtractedTimetable(
                    title = state.title.trim().ifBlank { "My Timetable" },
                    sourceType = state.sourceType,
                    drafts = state.periods,
                    replaceActive = state.replaceActive
                )
                prefsRepo.setInitialSetupCompleted(true)
                _startupHasTimetable.value = true
                val count = syncAlarmsInternal()
                _draftPreview.value = DraftPreviewState()
                _uploadState.value = SelectedUploadState()
                _aiState.value = AiExtractionUiState.Idle
                showMessage("Timetable saved! $count reminders scheduled.")
                onSaved()
            } catch (e: Exception) {
                Log.e(TAG, "Failed to save draft timetable", e)
                _draftPreview.update {
                    it.copy(isSaving = false, saveError = e.localizedMessage ?: "Failed to save timetable.")
                }
            }
        }
    }

    // --- Manual Period CRUD ---
    suspend fun loadPeriodForEdit(periodId: Long): PeriodEntity? =
        if (periodId > 0) timetableRepo.getPeriodById(periodId) else null

    fun savePeriod(
        existingId: Long,
        dayOfWeek: Int,
        periodNumber: Int,
        subjectName: String,
        facultyName: String,
        roomNumber: String,
        startMinutes: Int,
        endMinutes: Int,
        periodType: PeriodType,
        notes: String,
        reminderEnabled: Boolean,
        onSaved: () -> Unit
    ) {
        viewModelScope.launch {
            if (existingId > 0L) {
                alarmScheduler.cancelPeriodAlarms(existingId)
            }
            val activeId = activeTimetable.value?.id ?: timetableRepo.ensureActiveTimetable()
            timetableRepo.upsertPeriod(
                PeriodEntity(
                    id = existingId,
                    timetableId = activeId,
                    dayOfWeek = dayOfWeek,
                    periodNumber = periodNumber,
                    subjectName = subjectName.trim(),
                    facultyName = facultyName.trim(),
                    roomNumber = roomNumber.trim(),
                    startMinutes = startMinutes,
                    endMinutes = endMinutes,
                    type = periodType.name,
                    colorIndex = ScheduleValidator.colorIndexForSubject(subjectName, periodType),
                    notes = notes.trim(),
                    isReminderEnabled = reminderEnabled
                )
            )
            prefsRepo.setInitialSetupCompleted(true)
            _startupHasTimetable.value = true
            syncAlarmsInternal()
            showMessage(if (existingId == 0L) "Period added & reminder scheduled." else "Period updated & reminders synced.")
            onSaved()
        }
    }

    fun deletePeriod(periodId: Long, onDeleted: () -> Unit = {}) {
        viewModelScope.launch {
            alarmScheduler.cancelPeriodAlarms(periodId)
            timetableRepo.deletePeriodById(periodId)
            syncAlarmsInternal()
            showMessage("Period removed and alarm canceled.")
            onDeleted()
        }
    }

    // --- Timetable Versions ---
    fun activateTimetableVersion(timetableId: Long) {
        viewModelScope.launch {
            timetableRepo.activateTimetable(timetableId)
            val count = syncAlarmsInternal()
            showMessage("Switched active timetable ($count alarms scheduled).")
        }
    }

    fun deleteTimetableVersion(timetableId: Long) {
        viewModelScope.launch {
            timetableRepo.deleteTimetable(timetableId)
            val remaining = timetableRepo.getAllTimetablesOnce().filterNot { it.id == timetableId }
            if (remaining.isNotEmpty() && remaining.none { it.isActive }) {
                timetableRepo.activateTimetable(remaining.first().id)
            } else if (remaining.isEmpty()) {
                prefsRepo.setInitialSetupCompleted(false)
                _startupHasTimetable.value = false
            }
            syncAlarmsInternal()
            showMessage("Timetable deleted.")
        }
    }

    fun setDayTemporarilyDisabled(day: DayOfWeekType, disabled: Boolean) {
        viewModelScope.launch {
            prefsRepo.setDayTemporarilyDisabled(day.isoValue, disabled)
            syncAlarmsInternal()
            showMessage(
                if (disabled) "${day.displayName} reminders paused."
                else "${day.displayName} reminders restored."
            )
        }
    }

    fun restoreNormalTimetable() {
        viewModelScope.launch {
            prefsRepo.restoreAllDisabledDays()
            syncAlarmsInternal()
            showMessage("Normal weekly timetable restored.")
        }
    }

    fun renameTimetableVersion(timetable: TimetableEntity, newName: String) {
        viewModelScope.launch {
            timetableRepo.renameTimetable(timetable, newName)
            showMessage("Timetable renamed.")
        }
    }

    // --- Holidays ---
    fun addHoliday(dateKey: String, label: String) {
        viewModelScope.launch {
            timetableRepo.addHoliday(dateKey, label)
            showMessage("Holiday added for $dateKey.")
        }
    }

    fun removeHoliday(dateKey: String) {
        viewModelScope.launch {
            timetableRepo.removeHoliday(dateKey)
            showMessage("Holiday removed.")
        }
    }

    // --- Notification Settings ---
    fun updateNotificationsEnabled(enabled: Boolean) = updatePrefAndSync {
        prefsRepo.updateNotificationsEnabled(enabled)
    }

    fun updateMorningSummaryEnabled(enabled: Boolean) = updatePrefAndSync {
        prefsRepo.updateMorningSummaryEnabled(enabled)
    }

    fun updateMorningTime(hour: Int, minute: Int) = updatePrefAndSync {
        prefsRepo.updateMorningTime(hour, minute)
    }

    fun updateNoClassNotificationEnabled(enabled: Boolean) = updatePrefAndSync {
        prefsRepo.updateNoClassNotificationEnabled(enabled)
    }

    fun updateBeforeFiveMinEnabled(enabled: Boolean) = updatePrefAndSync {
        prefsRepo.updateBeforeFiveMinEnabled(enabled)
    }

    fun updateBeforeTenMinEnabled(enabled: Boolean) = updatePrefAndSync {
        prefsRepo.updateBeforeTenMinEnabled(enabled)
    }

    fun updateExactStartEnabled(enabled: Boolean) = updatePrefAndSync {
        prefsRepo.updateExactStartEnabled(enabled)
    }

    fun updateBreakNotificationsEnabled(enabled: Boolean) = updatePrefAndSync {
        prefsRepo.updateBreakNotificationsEnabled(enabled)
    }

    fun updateReminderMinutesBefore(minutes: Int) = updatePrefAndSync {
        prefsRepo.updateReminderMinutesBefore(minutes)
    }

    fun updateSoundMode(mode: NotificationSoundMode) = updatePrefAndSync {
        prefsRepo.updateSoundMode(mode)
    }

    fun updateCustomSound(uri: String, title: String) = updatePrefAndSync {
        prefsRepo.updateCustomSound(uri, title)
    }

    fun updateVibrationPattern(pattern: VibrationPattern) = updatePrefAndSync {
        prefsRepo.updateVibrationPattern(pattern)
    }

    fun updateSoundEnabled(enabled: Boolean) = updatePrefAndSync {
        prefsRepo.updateSoundEnabled(enabled)
    }

    fun updateVibrationEnabled(enabled: Boolean) = updatePrefAndSync {
        prefsRepo.updateVibrationEnabled(enabled)
    }

    fun updateHighPriorityEnabled(enabled: Boolean) = updatePrefAndSync {
        prefsRepo.updateHighPriorityEnabled(enabled)
    }

    fun sendTestNotification() {
        viewModelScope.launch {
            val prefs = prefsRepo.getCurrent()
            val posted = NotificationHelper.showTestNotification(app, prefs)
            showMessage(
                if (posted) "Test notification sent! Check your shade."
                else "Notification permission is not granted yet."
            )
            refreshSystemStatus()
        }
    }

    fun sendMorningPreviewNotification() {
        viewModelScope.launch {
            val prefs = prefsRepo.getCurrent()
            val today = DayOfWeekType.today()
            val todayPeriods = timetableRepo.getActivePeriodsForDayOnce(today.isoValue)
            val holiday = timetableRepo.isHoliday(TimeFormatUtils.formatDateKey())
            val posted = NotificationHelper.showMorningSummaryNotification(
                context = app,
                prefs = prefs,
                day = today,
                dayPeriods = todayPeriods,
                holidayLabel = holiday?.label
            )
            showMessage(
                when {
                    !posted && !PermissionUtils.getSystemStatus(app).postNotificationsGranted ->
                        "Notification permission is not granted yet."
                    !posted -> "No-class day alerts are turned off in settings."
                    todayPeriods.isEmpty() -> "Sent morning preview (no saved classes for ${today.displayName})."
                    else -> "Morning ${today.displayName} schedule preview sent!"
                }
            )
            refreshSystemStatus()
        }
    }

    fun syncAlarmsNow() {
        viewModelScope.launch {
            val count = syncAlarmsInternal()
            showMessage("Synced $count automatic reminders.")
        }
    }

    private fun updatePrefAndSync(block: suspend () -> Unit) {
        viewModelScope.launch {
            block()
            syncAlarmsInternal()
        }
    }

    private suspend fun syncAlarmsInternal(): Int {
        val count = alarmScheduler.rescheduleAll()
        _scheduledAlarmCount.value = count
        _systemStatus.value = PermissionUtils.getSystemStatus(app)
        return count
    }

    fun todayHolidayLabel(calendar: Calendar = _currentTimeTick.value): String? {
        val key = TimeFormatUtils.formatDateKey(calendar)
        return holidays.value.firstOrNull { it.dateKey == key }?.label
    }
}

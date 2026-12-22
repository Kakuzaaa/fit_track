package com.example.fitnesstracker.ui.quicklog

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.fitnesstracker.domain.model.Exercise
import com.example.fitnesstracker.domain.model.ExerciseCategory
import com.example.fitnesstracker.domain.model.TrackingType
import com.example.fitnesstracker.domain.model.WorkoutLog
import com.example.fitnesstracker.domain.repository.ExerciseRepository
import com.example.fitnesstracker.domain.repository.SettingsRepository
import com.example.fitnesstracker.domain.repository.WorkoutRepository
import com.example.fitnesstracker.util.CalorieCalculator
import com.example.fitnesstracker.util.Formatters
import com.example.fitnesstracker.util.OneRepMaxCalculator
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import java.time.LocalDate
import java.time.LocalTime
import java.time.ZoneId

/**
 * Событие успешного сохранения: новая запись или редактирование существующей,
 * с флагом установления личного рекорда (PR).
 */
data class SavedEvent(
    val log: WorkoutLog,
    val isEdit: Boolean,
    val isPersonalRecord: Boolean = false,
    val prDescription: String? = null
)

/**
 * Состояние BottomSheet быстрого добавления / редактирования подхода.
 */
data class QuickLogUiState(
    val query: String = "",
    val selectedCategory: ExerciseCategory? = null,
    val allExercises: List<Exercise> = emptyList(),
    val filteredExercises: List<Exercise> = emptyList(),
    val selected: Exercise? = null,
    val reps: Int = 10,
    val weightKg: Float = 8f,
    /** Длительность для статики (планка) — обязательна. */
    val durationMinutes: Float = 1f,
    /** Расстояние для кардио (км). */
    val distanceKm: Float = 3f,
    /** Длительность для кардио — необязательна: если null, считаем из расстояния и скорости. */
    val cardioDurationMinutes: Float? = null,
    val speedKmh: Float = 5f,
    val lastUsedWeightKg: Float? = null,
    val previewKcal: Int = 0,
    val showCreateDialog: Boolean = false,
    /** Запись в режиме редактирования (null — обычное добавление). */
    val editingLog: WorkoutLog? = null,
    /** Целевой день добавления записи (null — сегодня). */
    val targetDateEpochDay: Long? = null,
    /** Своё упражнение, открытое long-press'ом для правки/удаления. */
    val editingExercise: Exercise? = null,
    val showEditExerciseDialog: Boolean = false,
    /** Идёт сохранение записи — блокирует повторное нажатие «Сохранить». */
    val isSaving: Boolean = false,
    val saveError: String? = null
)

class QuickLogViewModel(
    private val exerciseRepository: ExerciseRepository,
    private val workoutRepository: WorkoutRepository,
    settingsRepository: SettingsRepository
) : ViewModel() {

    private val _state = MutableStateFlow(QuickLogUiState())
    val state: StateFlow<QuickLogUiState> = _state.asStateFlow()

    private val _saved = MutableSharedFlow<SavedEvent>(extraBufferCapacity = 1)
    val saved: SharedFlow<SavedEvent> = _saved.asSharedFlow()

    private var bodyWeightKg = CalorieCalculator.DEFAULT_BODY_WEIGHT_KG

    /** Текущая задача загрузки упражнения (отменяется при быстром переключении). */
    private var loadJob: Job? = null

    init {
        viewModelScope.launch {
            settingsRepository.settings.collect { userSettings ->
                bodyWeightKg = userSettings.bodyWeightKg
                recalculate()
            }
        }
        viewModelScope.launch {
            exerciseRepository.observeExercises().collect { exercises ->
                _state.update { recalculate(applyFilters(it.copy(allExercises = exercises))) }
            }
        }
    }

    fun onQueryChange(query: String) {
        _state.update { recalculate(applyFilters(it.copy(query = query))) }
    }

    fun onCategorySelect(category: ExerciseCategory?) {
        _state.update { recalculate(applyFilters(it.copy(selectedCategory = category))) }
    }

    fun selectExercise(exercise: Exercise) {
        loadJob?.cancel()
        // Выбор применяем сразу, а прошлый вес догружаем асинхронно и только если выбор не изменился.
        _state.update {
            recalculate(
                it.copy(
                    selected = exercise,
                    editingLog = null,
                    reps = defaultRepsFor(exercise),
                    weightKg = 8f,
                    lastUsedWeightKg = null,
                    durationMinutes = if (exercise.trackingType == TrackingType.DURATION) 1f else 30f,
                    distanceKm = defaultDistanceFor(exercise),
                    cardioDurationMinutes = null,
                    speedKmh = defaultSpeedFor(exercise),
                    showCreateDialog = false,
                    showEditExerciseDialog = false,
                    editingExercise = null,
                    saveError = null
                )
            )
        }
        if (exercise.trackingType != TrackingType.REPS_WEIGHT) return
        loadJob = viewModelScope.launch {
            val lastWeight = workoutRepository.getLastUsedWeight(exercise.id)
            _state.update { current ->
                // Не перезаписываем вес, если пользователь уже успел его изменить вручную.
                if (current.selected?.id != exercise.id || current.editingLog != null ||
                    current.lastUsedWeightKg != null || current.weightKg != 8f
                ) {
                    current
                } else {
                    recalculate(
                        current.copy(
                            weightKg = lastWeight ?: current.weightKg,
                            lastUsedWeightKg = lastWeight
                        )
                    )
                }
            }
        }
    }

    /**
     * Вход в режим редактирования существующей записи.
     */
    fun startEditing(log: WorkoutLog) {
        loadJob?.cancel()
        _state.update { it.copy(selected = null, editingLog = null, saveError = null) }
        loadJob = viewModelScope.launch {
            val exercise = exerciseRepository.getExercise(log.exerciseId) ?: return@launch
            _state.update {
                recalculate(
                    it.copy(
                        selected = exercise,
                        editingLog = log,
                        targetDateEpochDay = log.dateEpochDay,
                        reps = (log.reps ?: 10).coerceIn(0, 1000),
                        weightKg = (log.weightKg ?: 8f).let { w -> if (w.isFinite()) w.coerceIn(0f, 200f) else 8f },
                        lastUsedWeightKg = log.weightKg?.takeIf { w -> w.isFinite() },
                        durationMinutes = (log.durationMinutes ?: 1f).let { d -> if (d.isFinite()) d.coerceIn(0f, 600f) else 1f },
                        cardioDurationMinutes = log.durationMinutes
                            ?.takeIf { exercise.trackingType == TrackingType.CARDIO_SPEED && it.isFinite() && it > 0f }
                            ?.coerceIn(0f, 600f),
                        speedKmh = (log.speedKmh ?: defaultSpeedFor(exercise)).let { s ->
                            if (s.isFinite()) s.coerceIn(0.5f, 30f) else defaultSpeedFor(exercise)
                        },
                        distanceKm = (log.distanceKm ?: defaultDistanceFor(exercise)).let { d ->
                            if (d.isFinite()) d.coerceIn(0f, 200f) else defaultDistanceFor(exercise)
                        },
                        saveError = null
                    )
                )
            }
        }
    }

    fun clearSelection() {
        _state.update { recalculate(it.copy(selected = null, editingLog = null, saveError = null)) }
    }

    /**
     * Сброс перед открытием шита для НОВОЙ записи на сегодня.
     */
    fun prepareForNewEntry() {
        _state.update {
            recalculate(
                applyFilters(
                    it.copy(
                        selected = null,
                        editingLog = null,
                        targetDateEpochDay = null,
                        showCreateDialog = false,
                        showEditExerciseDialog = false,
                        editingExercise = null,
                        saveError = null
                    )
                )
            )
        }
    }

    /**
     * Открытие для добавления записи в конкретный прошлый день (из экрана истории).
     */
    fun openForDate(dateEpochDay: Long) {
        _state.update {
            recalculate(
                applyFilters(
                    it.copy(
                        selected = null,
                        editingLog = null,
                        targetDateEpochDay = dateEpochDay,
                        showCreateDialog = false,
                        showEditExerciseDialog = false,
                        editingExercise = null,
                        saveError = null
                    )
                )
            )
        }
    }

    /**
     * Открытие для добавления ещё одного подхода конкретного упражнения в выбранный день.
     */
    fun openForExerciseAndDate(exerciseId: Long, dateEpochDay: Long) {
        loadJob?.cancel()
        _state.update { it.copy(selected = null, editingLog = null, saveError = null) }
        loadJob = viewModelScope.launch {
            val exercise = exerciseRepository.getExercise(exerciseId) ?: return@launch
            _state.update {
                recalculate(
                    it.copy(
                        selected = exercise,
                        editingLog = null,
                        targetDateEpochDay = dateEpochDay,
                        reps = defaultRepsFor(exercise),
                        weightKg = 8f,
                        lastUsedWeightKg = null,
                        durationMinutes = if (exercise.trackingType == TrackingType.DURATION) 1f else 30f,
                        distanceKm = defaultDistanceFor(exercise),
                        cardioDurationMinutes = null,
                        speedKmh = defaultSpeedFor(exercise),
                        showCreateDialog = false,
                        showEditExerciseDialog = false,
                        editingExercise = null,
                        saveError = null
                    )
                )
            }
            if (exercise.trackingType == TrackingType.REPS_WEIGHT) {
                val lastWeight = workoutRepository.getLastUsedWeight(exercise.id)
                _state.update { current ->
                    if (current.selected?.id != exercise.id || current.editingLog != null ||
                        current.targetDateEpochDay != dateEpochDay ||
                        current.lastUsedWeightKg != null || current.weightKg != 8f
                    ) {
                        current
                    } else {
                        recalculate(
                            current.copy(
                                weightKg = lastWeight ?: current.weightKg,
                                lastUsedWeightKg = lastWeight
                            )
                        )
                    }
                }
            }
        }
    }

    /**
     * Открытие для записи упражнения из программы / шаблона тренировок с целевыми параметрами.
     */
    fun openForExerciseWithTargets(
        exerciseId: Long,
        targetReps: Int?,
        targetWeightKg: Float?,
        targetDurationMinutes: Float?
    ) {
        loadJob?.cancel()
        _state.update { it.copy(selected = null, editingLog = null, saveError = null) }
        loadJob = viewModelScope.launch {
            val exercise = exerciseRepository.getExercise(exerciseId) ?: return@launch
            _state.update {
                recalculate(
                    it.copy(
                        selected = exercise,
                        editingLog = null,
                        targetDateEpochDay = null,
                        reps = targetReps ?: defaultRepsFor(exercise),
                        weightKg = targetWeightKg ?: 8f,
                        lastUsedWeightKg = null,
                        durationMinutes = targetDurationMinutes ?: 1f,
                        distanceKm = defaultDistanceFor(exercise),
                        cardioDurationMinutes = null,
                        speedKmh = defaultSpeedFor(exercise),
                        showCreateDialog = false,
                        showEditExerciseDialog = false,
                        editingExercise = null,
                        saveError = null
                    )
                )
            }
            if (exercise.trackingType == TrackingType.REPS_WEIGHT) {
                val lastWeight = workoutRepository.getLastUsedWeight(exercise.id)
                _state.update { current ->
                    if (current.selected?.id != exercise.id || current.editingLog != null ||
                        current.lastUsedWeightKg != null ||
                        (targetWeightKg == null && current.weightKg != 8f)
                    ) {
                        current
                    } else {
                        recalculate(
                            current.copy(
                                weightKg = targetWeightKg ?: lastWeight ?: current.weightKg,
                                lastUsedWeightKg = lastWeight
                            )
                        )
                    }
                }
            }
        }
    }

    fun setReps(reps: Int) {
        _state.update { recalculate(it.copy(reps = reps.coerceIn(0, 1000))) }
    }

    fun setWeight(weightKg: Float) {
        val safe = if (weightKg.isFinite()) weightKg.coerceIn(0f, 200f) else 0f
        _state.update { recalculate(it.copy(weightKg = safe)) }
    }

    fun setDuration(minutes: Float) {
        val safe = if (minutes.isFinite()) minutes.coerceIn(0f, 600f) else 0f
        _state.update { recalculate(it.copy(durationMinutes = safe)) }
    }

    fun setDistance(distanceKm: Float) {
        val safe = if (distanceKm.isFinite()) distanceKm.coerceIn(0f, 200f) else 0f
        _state.update { recalculate(it.copy(distanceKm = safe)) }
    }

    fun changeDistance(delta: Float) {
        if (!delta.isFinite()) return
        _state.update { current ->
            val base = if (current.distanceKm.isFinite()) current.distanceKm else 0f
            val raw = base + delta
            val rounded = (kotlin.math.round(raw * 10f) / 10f).coerceIn(0.1f, 200f)
            recalculate(current.copy(distanceKm = rounded))
        }
    }

    fun setCardioDuration(minutes: Float?) {
        _state.update {
            // 0, отрицательные значения и нечисловой ввод трактуем как «не указано» — иначе
            // степпер «минус» обнулял бы расчёт по расстоянию и блокировал сохранение.
            val safe = if (minutes != null && minutes.isFinite() && minutes > 0f) {
                minutes.coerceIn(0f, 600f)
            } else {
                null
            }
            recalculate(it.copy(cardioDurationMinutes = safe))
        }
    }

    fun setSpeed(speedKmh: Float) {
        if (!speedKmh.isFinite()) return
        _state.update { recalculate(it.copy(speedKmh = speedKmh.coerceIn(0.5f, 30f))) }
    }

    fun showCreateDialog() {
        _state.update { it.copy(showCreateDialog = true) }
    }

    fun dismissCreateDialog() {
        _state.update { it.copy(showCreateDialog = false) }
    }

    /** Long-press по своему упражнению в списке — открыть правку/удаление. */
    fun onExerciseLongPress(exercise: Exercise) {
        if (!exercise.isCustom) return
        _state.update { it.copy(editingExercise = exercise, showEditExerciseDialog = true) }
    }

    fun dismissEditExerciseDialog() {
        _state.update { it.copy(showEditExerciseDialog = false, editingExercise = null) }
    }

    fun saveEditedExercise(
        name: String,
        category: ExerciseCategory,
        gripType: String?,
        trackingType: TrackingType
    ) {
        val original = _state.value.editingExercise ?: return
        // При смене типа учёта фактор пересчитывается под новый тип, иначе сохраняется прежний.
        val factor = if (trackingType == original.trackingType) {
            original.baseMetOrKcalFactor
        } else {
            CalorieCalculator.defaultKcalFactor(trackingType)
        }
        viewModelScope.launch {
            exerciseRepository.updateCustomExercise(
                original.copy(
                    name = name.trim(),
                    category = category,
                    gripType = gripType?.trim()?.takeIf { it.isNotEmpty() },
                    trackingType = trackingType,
                    baseMetOrKcalFactor = factor
                )
            )
            dismissEditExerciseDialog()
        }
    }

    fun deleteEditedExercise() {
        val exercise = _state.value.editingExercise ?: return
        viewModelScope.launch {
            exerciseRepository.deleteCustomExercise(exercise)
            dismissEditExerciseDialog()
        }
    }

    fun createCustomExercise(
        name: String,
        category: ExerciseCategory,
        gripType: String?,
        trackingType: TrackingType
    ) {
        viewModelScope.launch {
            val id = exerciseRepository.createCustomExercise(name, category, gripType, trackingType)
            dismissCreateDialog()
            exerciseRepository.getExercise(id)?.let { selectExercise(it) }
        }
    }

    /** Наблюдение за историей подходов конкретного упражнения для экрана прогресса. */
    fun observeLogsForExercise(exerciseId: Long): Flow<List<WorkoutLog>> =
        workoutRepository.observeLogsForExercise(exerciseId)

    fun save() {
        val current = _state.value
        val exercise = current.selected ?: return
        if (current.isSaving) return
        val kcal = current.previewKcal
        if (kcal <= 0) return
        val original = current.editingLog
        val targetDay = original?.dateEpochDay ?: current.targetDateEpochDay ?: LocalDate.now().toEpochDay()
        val timestamp = when {
            original != null -> original.timestamp
            current.targetDateEpochDay != null -> {
                val targetDate = LocalDate.ofEpochDay(current.targetDateEpochDay)
                targetDate.atTime(LocalTime.now()).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
            }
            else -> System.currentTimeMillis()
        }
        // Блокируем повторное нажатие «Сохранить» до завершения записи в БД.
        _state.update { it.copy(isSaving = true, saveError = null) }
        viewModelScope.launch {
            try {
                val log = WorkoutLog(
                    id = original?.id ?: 0L,
                    exerciseId = exercise.id,
                    exerciseNameSnapshot = exercise.displayName,
                    dateEpochDay = targetDay,
                    timestamp = timestamp,
                    reps = if (exercise.trackingType == TrackingType.REPS ||
                        exercise.trackingType == TrackingType.REPS_WEIGHT
                    ) {
                        current.reps.takeIf { it > 0 }
                    } else {
                        null
                    },
                    weightKg = if (exercise.trackingType == TrackingType.REPS_WEIGHT) current.weightKg else null,
                    durationMinutes = when (exercise.trackingType) {
                        TrackingType.CARDIO_SPEED -> current.cardioDurationMinutes
                        TrackingType.DURATION -> current.durationMinutes.takeIf { it > 0 }
                        else -> null
                    },
                    speedKmh = if (exercise.trackingType == TrackingType.CARDIO_SPEED) current.speedKmh else null,
                    distanceKm = if (exercise.trackingType == TrackingType.CARDIO_SPEED) {
                        current.distanceKm.takeIf { it > 0 }
                    } else {
                        null
                    },
                    caloriesBurned = kcal
                )
                var isPr = false
                var prDesc: String? = null

                if (original == null) {
                    val previousLogs = workoutRepository.getLogsForExercise(exercise.id)
                    if (previousLogs.isNotEmpty()) {
                        when (exercise.trackingType) {
                            TrackingType.REPS, TrackingType.REPS_WEIGHT -> {
                                val currentWeight = log.weightKg ?: 0f
                                val currentReps = log.reps ?: 0
                                val current1Rm = if (currentWeight > 0f && currentReps > 0) {
                                    OneRepMaxCalculator.calculate1RmEpley(currentWeight, currentReps)
                                } else {
                                    0f
                                }
                                val prevMaxWeight = previousLogs.mapNotNull { it.weightKg }.maxOrNull() ?: 0f
                                val prevMaxReps = previousLogs.mapNotNull { it.reps }.maxOrNull() ?: 0
                                val prevMax1Rm = previousLogs.mapNotNull {
                                    val w = it.weightKg ?: 0f
                                    val r = it.reps ?: 0
                                    if (w > 0f && r > 0) OneRepMaxCalculator.calculate1RmEpley(w, r) else null
                                }.maxOrNull() ?: 0f
                                when {
                                    current1Rm > 0f && prevMax1Rm > 0f && current1Rm > prevMax1Rm -> {
                                        isPr = true
                                        prDesc = "1RM: ${Formatters.number(current1Rm)} кг (ранее ${Formatters.number(prevMax1Rm)} кг)"
                                    }
                                    currentWeight > 0f && prevMaxWeight > 0f && currentWeight > prevMaxWeight -> {
                                        isPr = true
                                        prDesc = "Вес: ${Formatters.number(currentWeight)} кг (ранее ${Formatters.number(prevMaxWeight)} кг)"
                                    }
                                    currentReps > 0 && prevMaxReps > 0 && currentReps > prevMaxReps && (currentWeight >= prevMaxWeight) -> {
                                        isPr = true
                                        prDesc = "Повторения: $currentReps раз (ранее $prevMaxReps)"
                                    }
                                }
                            }
                            TrackingType.DURATION -> {
                                val currentDuration = log.durationMinutes ?: 0f
                                val prevMaxDuration = previousLogs.mapNotNull { it.durationMinutes }.maxOrNull() ?: 0f
                                if (currentDuration > 0f && prevMaxDuration > 0f && currentDuration > prevMaxDuration) {
                                    isPr = true
                                    prDesc = "Время: ${Formatters.minutes(currentDuration)} (ранее ${Formatters.minutes(prevMaxDuration)})"
                                }
                            }
                            TrackingType.CARDIO_SPEED -> {
                                val currentDistance = log.distanceKm ?: 0f
                                val prevMaxDistance = previousLogs.mapNotNull { it.distanceKm }.maxOrNull() ?: 0f
                                if (currentDistance > 0f && prevMaxDistance > 0f && currentDistance > prevMaxDistance) {
                                    isPr = true
                                    prDesc = "Дистанция: ${Formatters.number(currentDistance)} км (ранее ${Formatters.number(prevMaxDistance)} км)"
                                }
                            }
                        }
                    }
                    workoutRepository.insert(log)
                } else {
                    workoutRepository.update(log)
                }
                _saved.tryEmit(
                    SavedEvent(
                        log = log,
                        isEdit = original != null,
                        isPersonalRecord = isPr,
                        prDescription = prDesc
                    )
                )
                // Сбрасываем выбор, но оставляем поиск и фильтр — удобно записать следующий подход.
                _state.update {
                    recalculate(
                        applyFilters(
                            it.copy(
                                selected = null,
                                query = "",
                                editingLog = null,
                                isSaving = false,
                                saveError = null
                            )
                        )
                    )
                }
            } catch (e: CancellationException) {
                _state.update { it.copy(isSaving = false) }
                throw e
            } catch (_: Exception) {
                _state.update {
                    it.copy(isSaving = false, saveError = "Не удалось сохранить запись. Попробуйте ещё раз.")
                }
            }
        }
    }

    /** Пресеты скорости в зависимости от вида кардио. */
    fun speedPresets(exercise: Exercise): List<Float> = when {
        exercise.name.contains("ходьб", ignoreCase = true) -> listOf(4f, 5f, 6f)
        exercise.name.contains("бег", ignoreCase = true) -> listOf(8f, 10f, 12f)
        else -> listOf(4f, 5f, 6f, 8f, 10f, 12f)
    }

    /** Пресеты расстояния (км) в зависимости от вида кардио. */
    fun distancePresets(exercise: Exercise): List<Float> = when {
        exercise.name.contains("ходьб", ignoreCase = true) -> listOf(2f, 3f, 5f)
        exercise.name.contains("бег", ignoreCase = true) -> listOf(3f, 5f, 10f)
        else -> listOf(2f, 3f, 5f, 10f)
    }

    /** Эффективная длительность кардио: указанная или рассчитанная из расстояния. */
    fun effectiveCardioMinutes(state: QuickLogUiState): Double =
        state.cardioDurationMinutes?.toDouble()
            ?: CalorieCalculator.minutesFromDistance(state.distanceKm.toDouble(), state.speedKmh.toDouble())

    private fun defaultSpeedFor(exercise: Exercise): Float = when {
        exercise.name.contains("ходьб", ignoreCase = true) -> 5f
        exercise.name.contains("бег", ignoreCase = true) -> 10f
        else -> 8f
    }

    private fun defaultDistanceFor(exercise: Exercise): Float = when {
        exercise.name.contains("ходьб", ignoreCase = true) -> 3f
        exercise.name.contains("бег", ignoreCase = true) -> 5f
        else -> 4f
    }

    private fun defaultRepsFor(exercise: Exercise): Int = when {
        // Подтягивания: прямой средний (ID 8) и обратный на бицепс (ID 9) по умолчанию 8 повторений
        exercise.id == 8L || exercise.id == 9L -> 8
        exercise.name.contains("подтягиван", ignoreCase = true) &&
            (exercise.gripType?.contains("прямой средний", ignoreCase = true) == true ||
             exercise.gripType?.contains("обратный", ignoreCase = true) == true) -> 8
        else -> 10
    }

    private fun applyFilters(state: QuickLogUiState): QuickLogUiState {
        val query = state.query.trim()
        val filtered = state.allExercises.filter { exercise ->
            val matchesCategory = state.selectedCategory == null || exercise.category == state.selectedCategory
            val matchesQuery = query.isEmpty() ||
                exercise.name.contains(query, ignoreCase = true) ||
                (exercise.gripType?.contains(query, ignoreCase = true) == true) ||
                exercise.category.label.contains(query, ignoreCase = true)
            matchesCategory && matchesQuery
        }
        return state.copy(filteredExercises = filtered)
    }

    private fun recalculate(state: QuickLogUiState): QuickLogUiState =
        state.copy(previewKcal = computePreview(state))

    private fun recalculate() {
        _state.update { recalculate(it) }
    }

    private fun computePreview(state: QuickLogUiState): Int {
        val exercise = state.selected ?: return 0
        return when (exercise.trackingType) {
            TrackingType.REPS ->
                CalorieCalculator.repsKcal(bodyWeightKg, state.reps, exercise.baseMetOrKcalFactor)
            TrackingType.REPS_WEIGHT ->
                if (state.weightKg <= 0f || !state.weightKg.isFinite()) {
                    0
                } else {
                    CalorieCalculator.repsKcal(bodyWeightKg, state.reps, exercise.baseMetOrKcalFactor, state.weightKg)
                }
            TrackingType.CARDIO_SPEED ->
                CalorieCalculator.cardioKcal(
                    bodyWeightKg,
                    effectiveCardioMinutes(state),
                    state.speedKmh.toDouble()
                )
            TrackingType.DURATION ->
                CalorieCalculator.staticHoldKcal(bodyWeightKg, state.durationMinutes.toDouble(), exercise.baseMetOrKcalFactor)
        }
    }
}

package com.example.fitnesstracker.ui.profile

import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import com.example.fitnesstracker.domain.model.Exercise
import com.example.fitnesstracker.domain.model.ExerciseCategory
import com.example.fitnesstracker.domain.model.ThemeMode
import com.example.fitnesstracker.domain.model.TrackingType
import com.example.fitnesstracker.domain.model.UserSettings
import com.example.fitnesstracker.domain.model.WeightLog
import com.example.fitnesstracker.domain.model.WorkoutLog
import com.example.fitnesstracker.domain.model.WorkoutTemplate
import com.example.fitnesstracker.domain.model.WorkoutTemplateItem
import com.example.fitnesstracker.domain.repository.ExerciseRepository
import com.example.fitnesstracker.domain.repository.SettingsRepository
import com.example.fitnesstracker.domain.repository.WeightRepository
import com.example.fitnesstracker.domain.repository.WorkoutRepository
import com.example.fitnesstracker.util.AppUpdateManager
import com.example.fitnesstracker.util.CalorieCalculator
import com.example.fitnesstracker.util.DateFormats
import com.example.fitnesstracker.util.Formatters
import com.example.fitnesstracker.util.ReleaseInfo
import com.example.fitnesstracker.util.UpdateUiState
import java.io.File
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId
import java.util.Locale
import kotlin.math.abs
import kotlin.math.round
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext
import org.json.JSONArray
import org.json.JSONObject

enum class ExportFormat(val fileName: String, val mimeType: String) {
    JSON("fitness_history.json", "application/json"),
    CSV("fitness_history.csv", "text/csv")
}

/** Итог импорта резервной копии. */
data class ImportSummary(
    val importedLogs: Int = 0,
    val importedWeights: Int = 0,
    val importedTemplates: Int = 0,
    val skipped: Int = 0
) {
    val total: Int get() = importedLogs + importedWeights + importedTemplates
}

data class ProfileUiState(
    val weightText: String = "",
    val weightError: Boolean = false,
    val dailyGoalText: String = "0",
    val dailyGoalError: Boolean = false,
    val restTimerSeconds: Int = 0,
    val themeMode: ThemeMode = ThemeMode.SYSTEM
)

class ProfileViewModel(
    private val settingsRepository: SettingsRepository,
    private val workoutRepository: WorkoutRepository,
    private val exerciseRepository: ExerciseRepository,
    private val weightRepository: WeightRepository,
    private val appUpdateManager: AppUpdateManager
) : ViewModel() {

    private val _state = MutableStateFlow(ProfileUiState())
    val state: StateFlow<ProfileUiState> = _state.asStateFlow()

    val weightHistory: StateFlow<List<WeightLog>> = weightRepository.observeAll()
        .stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), emptyList())

    val updateState: StateFlow<UpdateUiState> = appUpdateManager.state

    /** Пользователь редактирует поле — не перезаписываем его настройками из DataStore. */
    private var weightDirty = false
    private var goalDirty = false

    fun checkForUpdates() {
        viewModelScope.launch {
            appUpdateManager.checkForUpdates()
        }
    }

    fun downloadUpdate(release: ReleaseInfo) {
        viewModelScope.launch {
            appUpdateManager.downloadUpdate(release)
        }
    }

    fun cancelDownload() {
        appUpdateManager.cancelDownload()
    }

    fun installUpdate(apkFile: File): Boolean {
        return appUpdateManager.installUpdate(apkFile)
    }

    fun getCurrentVersionName(): String = appUpdateManager.getCurrentVersionName()

    init {
        viewModelScope.launch {
            settingsRepository.settings.collect { settings ->
                _state.update { current ->
                    current.copy(
                        weightText = if (weightDirty) {
                            current.weightText
                        } else {
                            Formatters.number(settings.bodyWeightKg.toFloat())
                        },
                        weightError = if (weightDirty) current.weightError else false,
                        dailyGoalText = if (goalDirty) current.dailyGoalText else settings.dailyGoalKcal.toString(),
                        dailyGoalError = if (goalDirty) current.dailyGoalError else false,
                        restTimerSeconds = settings.restTimerSeconds,
                        themeMode = settings.themeMode
                    )
                }
            }
        }
    }

    fun onWeightChange(text: String) {
        weightDirty = true
        _state.update { it.copy(weightText = text, weightError = false) }
    }

    /** Сохранение веса; возвращает true, если валидация прошла и сохранение запущено. */
    fun saveWeight(): Boolean {
        val parsed = _state.value.weightText.trim().replace(',', '.').toDoubleOrNull()
        if (parsed == null || !parsed.isFinite() || parsed < MIN_WEIGHT_KG || parsed > MAX_WEIGHT_KG) {
            _state.update { it.copy(weightError = true) }
            return false
        }
        weightDirty = false
        viewModelScope.launch {
            settingsRepository.setBodyWeight(parsed)
            val today = LocalDate.now().toEpochDay()
            val latestToday = weightRepository.getLatestForDay(today)
            // Не плодим записи дневника, если сегодня уже сохранён тот же вес.
            if (latestToday == null || abs(latestToday.weightKg - parsed) >= 0.01) {
                weightRepository.addWeight(parsed, today)
            }
        }
        return true
    }

    fun deleteWeightEntry(id: Long) {
        viewModelScope.launch {
            weightRepository.deleteWeight(id)
            val latest = weightRepository.observeLatest().first()
            weightDirty = false
            settingsRepository.setBodyWeight(latest?.weightKg ?: UserSettings.DEFAULT_BODY_WEIGHT_KG)
        }
    }

    fun onDailyGoalChange(text: String) {
        goalDirty = true
        _state.update { it.copy(dailyGoalText = text, dailyGoalError = false) }
    }

    /** Сохранение дневной цели; 0 — выключить. Возвращает true при успешной валидации. */
    fun saveDailyGoal(): Boolean {
        val parsed = _state.value.dailyGoalText.trim().toIntOrNull()
        if (parsed == null || parsed < 0 || parsed > MAX_DAILY_GOAL_KCAL) {
            _state.update { it.copy(dailyGoalError = true) }
            return false
        }
        goalDirty = false
        viewModelScope.launch { settingsRepository.setDailyGoalKcal(parsed) }
        return true
    }

    fun setThemeMode(mode: ThemeMode) {
        viewModelScope.launch { settingsRepository.setThemeMode(mode) }
    }

    /** Длительность таймера отдыха; 0 — выключить. */
    fun setRestTimer(seconds: Int) {
        viewModelScope.launch { settingsRepository.setRestTimerSeconds(seconds) }
    }

    /** Асинхронно строит экспорт истории (JSON — полный бэкап, CSV — только тренировки). */
    suspend fun exportData(format: ExportFormat): String = withContext(Dispatchers.IO) {
        val logs = workoutRepository.getAllLogs().sortedBy { it.timestamp }
        when (format) {
            ExportFormat.JSON -> {
                val exercises = exerciseRepository.observeExercises().first()
                val weights = weightRepository.observeAll().first()
                val templates = workoutRepository.observeTemplates().first()
                val settings = settingsRepository.settings.first()
                buildJsonExport(logs, exercises, weights, templates, settings)
            }
            ExportFormat.CSV -> buildCsvExport(logs)
        }
    }

    /**
     * Импорт резервной копии JSON. Поддерживает как старый формат (только workouts),
     * так и полный бэкап v2 (тренировки, дневник веса, свои шаблоны, настройки).
     *
     * Некорректные строки пропускаются, дубликаты не вставляются повторно,
     * тренировки вставляются одной транзакцией.
     */
    suspend fun importFromJson(jsonText: String): ImportSummary = withContext(Dispatchers.IO) {
        val root = JSONObject(jsonText)
        val workouts = root.optJSONArray("workouts")
        val weightsArray = root.optJSONArray("weightLogs")
        val templatesArray = root.optJSONArray("templates")
        if (workouts == null && weightsArray == null && templatesArray == null) {
            throw IllegalArgumentException("В файле нет данных для импорта")
        }

        val zone = ZoneId.systemDefault()
        val bodyWeight = settingsRepository.settings.first().bodyWeightKg
        val exercises = exerciseRepository.observeExercises().first().toMutableList()
        val created = mutableMapOf<String, Exercise>()
        var skipped = 0

        // ── 1. Тренировки ──────────────────────────────────────────
        val existingLogKeys = workoutRepository.getAllLogs()
            .map { log -> logDedupeKey(log.exerciseNameSnapshot, log.timestamp, log.reps, log.weightKg, log.durationMinutes, log.speedKmh, log.distanceKm) }
            .toMutableSet()
        val logsToInsert = ArrayList<WorkoutLog>()
        if (workouts != null) {
            for (i in 0 until workouts.length()) {
                val item = workouts.optJSONObject(i)
                if (item == null) {
                    skipped++
                    continue
                }
                val name = item.optString("exercise", "").trim()
                if (name.isEmpty() || name.length > MAX_NAME_LENGTH) {
                    skipped++
                    continue
                }
                val localDateTime = DateFormats.parseDateTimeOrNull(item.optString("time", ""))
                    ?: DateFormats.parseDateOrNull(item.optString("date", ""))?.atStartOfDay()
                if (localDateTime == null) {
                    skipped++
                    continue
                }

                var invalid = false
                fun readFloat(key: String, min: Double, max: Double): Float? {
                    if (!item.has(key) || item.isNull(key)) return null
                    val value = item.optDouble(key)
                    if (!value.isFinite() || value < min || value > max) {
                        invalid = true
                        return null
                    }
                    return value.toFloat()
                }
                fun readInt(key: String, min: Int, max: Int): Int? {
                    if (!item.has(key) || item.isNull(key)) return null
                    val value = item.optDouble(key)
                    if (!value.isFinite() || value % 1.0 != 0.0 || value < min || value > max) {
                        invalid = true
                        return null
                    }
                    return value.toInt()
                }

                val reps = readInt("reps", 1, MAX_REPS)
                val weight = readFloat("weightKg", 0.0, MAX_WEIGHT_KG)
                val duration = readFloat("durationMinutes", 0.0, MAX_DURATION_MIN)
                val speed = readFloat("speedKmh", 0.0, MAX_SPEED_KMH)
                val distance = readFloat("distanceKm", 0.0, MAX_DISTANCE_KM)
                if (invalid) {
                    skipped++
                    continue
                }

                val trackingType = when {
                    speed != null || distance != null -> TrackingType.CARDIO_SPEED
                    duration != null && reps == null -> TrackingType.DURATION
                    weight != null -> TrackingType.REPS_WEIGHT
                    else -> TrackingType.REPS
                }
                val exercise = resolveExercise(name, trackingType, exercises, created)
                val timestamp = localDateTime.atZone(zone).toInstant().toEpochMilli()
                val dateEpochDay = localDateTime.toLocalDate().toEpochDay()
                val parsedCalories = item.optInt("calories", 0).takeIf { it in 1..MAX_CALORIES }
                val calories = parsedCalories ?: estimateCalories(
                    exercise.trackingType, exercise.baseMetOrKcalFactor, bodyWeight,
                    reps, weight, duration, speed, distance
                ).coerceIn(0, MAX_CALORIES)

                val key = logDedupeKey(name, timestamp, reps, weight, duration, speed, distance)
                if (!existingLogKeys.add(key)) {
                    skipped++
                    continue
                }
                logsToInsert.add(
                    WorkoutLog(
                        exerciseId = exercise.id,
                        exerciseNameSnapshot = name,
                        dateEpochDay = dateEpochDay,
                        timestamp = timestamp,
                        reps = reps,
                        weightKg = weight,
                        durationMinutes = duration,
                        speedKmh = speed,
                        distanceKm = distance,
                        caloriesBurned = calories
                    )
                )
            }
        }
        val importedLogs = if (logsToInsert.isNotEmpty()) {
            workoutRepository.insertAll(logsToInsert)
            logsToInsert.size
        } else {
            0
        }

        // ── 2. Дневник веса ────────────────────────────────────────
        val existingWeightKeys = weightRepository.observeAll().first()
            .map { weightDedupeKey(it.dateEpochDay, it.weightKg, it.timestamp) }
            .toMutableSet()
        val weightsToInsert = ArrayList<WeightLog>()
        if (weightsArray != null) {
            for (i in 0 until weightsArray.length()) {
                val item = weightsArray.optJSONObject(i)
                if (item == null) {
                    skipped++
                    continue
                }
                val localDateTime = DateFormats.parseDateTimeOrNull(item.optString("time", ""))
                    ?: DateFormats.parseDateOrNull(item.optString("date", ""))?.atStartOfDay()
                if (localDateTime == null) {
                    skipped++
                    continue
                }
                val weightKg = item.optDouble("weightKg", Double.NaN)
                if (!weightKg.isFinite() || weightKg < MIN_WEIGHT_KG || weightKg > MAX_WEIGHT_KG) {
                    skipped++
                    continue
                }
                val dateEpochDay = localDateTime.toLocalDate().toEpochDay()
                val timestamp = localDateTime.atZone(zone).toInstant().toEpochMilli()
                if (!existingWeightKeys.add(weightDedupeKey(dateEpochDay, weightKg, timestamp))) {
                    skipped++
                    continue
                }
                weightsToInsert.add(
                    WeightLog(id = 0L, dateEpochDay = dateEpochDay, weightKg = weightKg, timestamp = timestamp)
                )
            }
        }
        val importedWeights = if (weightsToInsert.isNotEmpty()) {
            weightRepository.addEntries(weightsToInsert)
            weightsToInsert.size
        } else {
            0
        }
        if (importedWeights > 0) {
            weightRepository.observeLatest().first()?.let { settingsRepository.setBodyWeight(it.weightKg) }
        }

        // ── 3. Свои шаблоны тренировок ─────────────────────────────
        val existingTitles = workoutRepository.observeTemplates().first()
            .map { it.title.trim().lowercase(Locale.ROOT) }
            .toMutableSet()
        var importedTemplates = 0
        if (templatesArray != null) {
            for (i in 0 until templatesArray.length()) {
                val item = templatesArray.optJSONObject(i)
                if (item == null) {
                    skipped++
                    continue
                }
                val title = item.optString("title", "").trim()
                if (title.isEmpty() || title.length > MAX_TITLE_LENGTH) {
                    skipped++
                    continue
                }
                if (!existingTitles.add(title.lowercase(Locale.ROOT))) {
                    skipped++
                    continue
                }
                val itemsArray = item.optJSONArray("items")
                val templateItems = ArrayList<WorkoutTemplateItem>()
                if (itemsArray != null) {
                    for (j in 0 until itemsArray.length()) {
                        val iObj = itemsArray.optJSONObject(j) ?: continue
                        val exName = iObj.optString("exercise", "").trim()
                        if (exName.isEmpty() || exName.length > MAX_NAME_LENGTH) continue
                        val storedTracking = iObj.optString("tracking", "")
                            .let { stored -> TrackingType.entries.firstOrNull { it.name == stored } }
                        val targetSets = iObj.optInt("targetSets", 3).coerceIn(1, 20)
                        val targetReps = if (iObj.has("targetReps") && !iObj.isNull("targetReps")) {
                            iObj.optInt("targetReps", 10).takeIf { it in 1..MAX_REPS }
                        } else {
                            null
                        }
                        val targetWeight = if (iObj.has("targetWeightKg") && !iObj.isNull("targetWeightKg")) {
                            iObj.optDouble("targetWeightKg", Double.NaN)
                                .takeIf { it.isFinite() && it in 0.0..MAX_WEIGHT_KG }
                                ?.toFloat()
                        } else {
                            null
                        }
                        val targetDuration = if (iObj.has("targetDurationMinutes") && !iObj.isNull("targetDurationMinutes")) {
                            iObj.optDouble("targetDurationMinutes", Double.NaN)
                                .takeIf { it.isFinite() && it in 0.0..MAX_DURATION_MIN }
                                ?.toFloat()
                        } else {
                            null
                        }
                        val tracking = storedTracking ?: when {
                            targetDuration != null && targetReps == null -> TrackingType.DURATION
                            targetWeight != null && targetReps != null -> TrackingType.REPS_WEIGHT
                            targetReps != null -> TrackingType.REPS
                            else -> TrackingType.CARDIO_SPEED
                        }
                        val exercise = resolveExercise(exName, tracking, exercises, created)
                        templateItems.add(
                            WorkoutTemplateItem(
                                exerciseId = exercise.id,
                                exerciseName = exName,
                                orderIndex = templateItems.size,
                                targetSets = targetSets,
                                targetReps = targetReps,
                                targetWeightKg = targetWeight,
                                targetDurationMinutes = targetDuration
                            )
                        )
                    }
                }
                if (templateItems.isEmpty()) {
                    skipped++
                    continue
                }
                workoutRepository.saveTemplate(
                    WorkoutTemplate(
                        title = title,
                        description = item.optString("description", "").trim().take(MAX_DESCRIPTION_LENGTH),
                        iconName = item.optString("iconName", "fitness").take(50).ifBlank { "fitness" },
                        isDefault = false,
                        items = templateItems
                    )
                )
                importedTemplates++
            }
        }

        // ── 4. Настройки (если есть в бэкапе) ──────────────────────
        root.optJSONObject("settings")?.let { settings ->
            settings.optDouble("bodyWeightKg", Double.NaN)
                .takeIf { it.isFinite() && it in MIN_WEIGHT_KG..MAX_WEIGHT_KG }
                ?.let { settingsRepository.setBodyWeight(it) }
            settings.optInt("dailyGoalKcal", -1)
                .takeIf { it in 0..MAX_DAILY_GOAL_KCAL }
                ?.let { settingsRepository.setDailyGoalKcal(it) }
            settings.optInt("restTimerSeconds", -1)
                .takeIf { it in 0..MAX_REST_TIMER_SECONDS }
                ?.let { settingsRepository.setRestTimerSeconds(it) }
            ThemeMode.entries.firstOrNull { it.name == settings.optString("themeMode") }
                ?.let { settingsRepository.setThemeMode(it) }
        }
        weightDirty = false
        goalDirty = false
        ImportSummary(
            importedLogs = importedLogs,
            importedWeights = importedWeights,
            importedTemplates = importedTemplates,
            skipped = skipped
        )
    }

    suspend fun clearAllLogs() {
        workoutRepository.clearAllLogs()
    }

    /**
     * Поиск упражнения по полному имени «название · хват» или по названию;
     * отсутствующие создаются как свои — один раз за импорт (кэш [created]).
     */
    private suspend fun resolveExercise(
        name: String,
        trackingType: TrackingType,
        exercises: MutableList<Exercise>,
        created: MutableMap<String, Exercise>
    ): Exercise {
        val cacheKey = name.lowercase(Locale.ROOT)
        created[cacheKey]?.let { return it }

        val existing = exercises.firstOrNull { it.displayName.equals(name, ignoreCase = true) }
            ?: run {
                val baseName = name.substringBefore(" · ").trim()
                val grip = if (name.contains(" · ")) name.substringAfter(" · ").trim() else null
                exercises.firstOrNull {
                    it.name.equals(baseName, ignoreCase = true) &&
                        (grip == null || it.gripType.equals(grip, ignoreCase = true))
                }
            }
        if (existing != null) {
            created[cacheKey] = existing
            return existing
        }

        val baseName = name.substringBefore(" · ").trim().take(MAX_NAME_LENGTH)
        val grip = if (name.contains(" · ")) {
            name.substringAfter(" · ").trim().take(MAX_GRIP_LENGTH).takeIf { it.isNotEmpty() }
        } else {
            null
        }
        val category = when (trackingType) {
            TrackingType.CARDIO_SPEED -> ExerciseCategory.CARDIO
            TrackingType.DURATION -> ExerciseCategory.ABS
            TrackingType.REPS_WEIGHT -> ExerciseCategory.DUMBBELLS
            TrackingType.REPS -> ExerciseCategory.BODYWEIGHT
        }
        val id = exerciseRepository.createCustomExercise(
            name = baseName,
            category = category,
            gripType = grip,
            trackingType = trackingType
        )
        val createdExercise = Exercise(
            id = id,
            name = baseName,
            category = category,
            gripType = grip,
            trackingType = trackingType,
            baseMetOrKcalFactor = CalorieCalculator.defaultKcalFactor(trackingType),
            isCustom = true
        )
        exercises.add(createdExercise)
        created[cacheKey] = createdExercise
        return createdExercise
    }

    private fun estimateCalories(
        trackingType: TrackingType,
        baseFactor: Double,
        bodyWeight: Double,
        reps: Int?,
        weight: Float?,
        duration: Float?,
        speed: Float?,
        distance: Float?
    ): Int = when (trackingType) {
        TrackingType.REPS ->
            CalorieCalculator.repsKcal(bodyWeight, reps ?: 0, baseFactor)
        TrackingType.REPS_WEIGHT ->
            CalorieCalculator.repsKcal(bodyWeight, reps ?: 0, baseFactor, weight)
        TrackingType.CARDIO_SPEED -> {
            val minutes = duration?.toDouble()
                ?: CalorieCalculator.minutesFromDistance(
                    (distance ?: 0f).toDouble(),
                    (speed ?: 0f).toDouble()
                )
            CalorieCalculator.cardioKcal(bodyWeight, minutes, (speed ?: 0f).toDouble())
        }
        TrackingType.DURATION ->
            CalorieCalculator.staticHoldKcal(bodyWeight, (duration ?: 0f).toDouble(), baseFactor)
    }

    private fun buildJsonExport(
        logs: List<WorkoutLog>,
        exercises: List<Exercise>,
        weights: List<WeightLog>,
        templates: List<WorkoutTemplate>,
        settings: UserSettings
    ): String {
        val zone = ZoneId.systemDefault()
        val root = JSONObject()
        root.put("app", "Фитнес-трекер")
        root.put("formatVersion", 2)
        root.put("exportedAt", Instant.now().toString())

        val settingsObject = JSONObject()
        settingsObject.put("bodyWeightKg", settings.bodyWeightKg)
        settingsObject.put("themeMode", settings.themeMode.name)
        settingsObject.put("dailyGoalKcal", settings.dailyGoalKcal)
        settingsObject.put("restTimerSeconds", settings.restTimerSeconds)
        root.put("settings", settingsObject)

        val workouts = JSONArray()
        logs.forEach { log ->
            val item = JSONObject()
            item.put("date", DateFormats.formatDate(LocalDate.ofEpochDay(log.dateEpochDay)))
            item.put("time", DateFormats.formatDateTime(Instant.ofEpochMilli(log.timestamp).atZone(zone).toLocalDateTime()))
            item.put("exercise", log.exerciseNameSnapshot)
            log.reps?.let { item.put("reps", it) }
            log.weightKg?.takeIf { it.isFinite() }?.let { item.put("weightKg", it.toDouble()) }
            log.durationMinutes?.takeIf { it.isFinite() }?.let { item.put("durationMinutes", it.toDouble()) }
            log.speedKmh?.takeIf { it.isFinite() }?.let { item.put("speedKmh", it.toDouble()) }
            log.distanceKm?.takeIf { it.isFinite() }?.let { item.put("distanceKm", it.toDouble()) }
            item.put("calories", log.caloriesBurned)
            workouts.put(item)
        }
        root.put("workouts", workouts)

        val weightsArray = JSONArray()
        weights.sortedBy { it.timestamp }.forEach { entry ->
            val item = JSONObject()
            item.put("date", DateFormats.formatDate(LocalDate.ofEpochDay(entry.dateEpochDay)))
            item.put("time", DateFormats.formatDateTime(Instant.ofEpochMilli(entry.timestamp).atZone(zone).toLocalDateTime()))
            item.put("weightKg", entry.weightKg)
            weightsArray.put(item)
        }
        root.put("weightLogs", weightsArray)

        val exercisesArray = JSONArray()
        exercises.forEach { exercise ->
            val item = JSONObject()
            item.put("id", exercise.id)
            item.put("name", exercise.name)
            item.put("category", exercise.category.name)
            exercise.gripType?.let { item.put("grip", it) }
            item.put("tracking", exercise.trackingType.name)
            exercisesArray.put(item)
        }
        root.put("exercises", exercisesArray)

        val exercisesById = exercises.associateBy { it.id }
        val templatesArray = JSONArray()
        templates.filter { !it.isDefault }.forEach { template ->
            val tObj = JSONObject()
            tObj.put("title", template.title)
            tObj.put("description", template.description)
            tObj.put("iconName", template.iconName)
            val itemsArray = JSONArray()
            template.items.forEach { item ->
                val iObj = JSONObject()
                iObj.put("exercise", item.exerciseName)
                exercisesById[item.exerciseId]?.let { iObj.put("tracking", it.trackingType.name) }
                iObj.put("targetSets", item.targetSets)
                item.targetReps?.let { iObj.put("targetReps", it) }
                item.targetWeightKg?.takeIf { w -> w.isFinite() }?.let { iObj.put("targetWeightKg", it.toDouble()) }
                item.targetDurationMinutes?.takeIf { d -> d.isFinite() }?.let { iObj.put("targetDurationMinutes", it.toDouble()) }
                itemsArray.put(iObj)
            }
            tObj.put("items", itemsArray)
            templatesArray.put(tObj)
        }
        root.put("templates", templatesArray)

        return root.toString(2)
    }

    private fun buildCsvExport(logs: List<WorkoutLog>): String {
        val header = listOf(
            "Дата", "Время", "Упражнение", "Повторения",
            "Вес,кг", "Длительность,мин", "Скорость,км/ч", "Расстояние,км", "Ккал"
        )
        val builder = StringBuilder(header.joinToString(",") { csvEscape(it) }).append("\n")
        val zone = ZoneId.systemDefault()
        logs.forEach { log ->
            val row = listOf(
                DateFormats.csvDate(LocalDate.ofEpochDay(log.dateEpochDay)),
                DateFormats.csvTime(log.timestamp, zone),
                log.exerciseNameSnapshot,
                log.reps?.toString() ?: "",
                log.weightKg?.let { Formatters.number(it) } ?: "",
                log.durationMinutes?.let { Formatters.number(it) } ?: "",
                log.speedKmh?.let { Formatters.number(it) } ?: "",
                log.distanceKm?.let { Formatters.number(it) } ?: "",
                log.caloriesBurned.toString()
            )
            builder.append(row.joinToString(",") { csvEscape(it) }).append("\n")
        }
        return builder.toString()
    }

    /**
     * Экранирование CSV: кавычки/разделители/переводы строк + защита от формульных
     * инъекций (ячейки, начинающиеся с =, +, -, @, таба или CR, получают апостроф).
     */
    private fun csvEscape(value: String): String {
        val safe = if (value.isNotEmpty() && value[0] in charArrayOf('=', '+', '-', '@', '\t', '\r')) {
            "'$value"
        } else {
            value
        }
        val needsQuotes = safe.any { it == ',' || it == '"' || it == '\n' || it == '\r' }
        return if (needsQuotes) "\"" + safe.replace("\"", "\"\"") + "\"" else safe
    }

    private fun logDedupeKey(
        name: String,
        timestamp: Long,
        reps: Int?,
        weight: Float?,
        duration: Float?,
        speed: Float?,
        distance: Float?
    ): String {
        fun f(value: Float?): String =
            value?.takeIf { it.isFinite() }?.let { round(it * 100f) / 100f }?.toString() ?: "-"
        // В экспорте время хранится с точностью до минуты, поэтому сравниваем минутные интервалы:
        // иначе повторный импорт собственного экспорта создавал бы дубликаты.
        val minuteBucket = timestamp / 60_000L
        return "${name.trim().lowercase(Locale.ROOT)}|$minuteBucket|${reps ?: "-"}|${f(weight)}|${f(duration)}|${f(speed)}|${f(distance)}"
    }

    private fun weightDedupeKey(dateEpochDay: Long, weightKg: Double, timestamp: Long): String =
        "$dateEpochDay|${round(weightKg * 100.0) / 100.0}|${timestamp / 60_000L}"

    private companion object {
        const val MIN_WEIGHT_KG = 30.0
        const val MAX_WEIGHT_KG = 250.0
        const val MAX_DAILY_GOAL_KCAL = 10_000
        const val MAX_REST_TIMER_SECONDS = 600
        const val MAX_REPS = 10_000
        const val MAX_DURATION_MIN = 1_440.0
        const val MAX_SPEED_KMH = 100.0
        const val MAX_DISTANCE_KM = 1_000.0
        const val MAX_CALORIES = 100_000
        const val MAX_NAME_LENGTH = 100
        const val MAX_GRIP_LENGTH = 60
        const val MAX_TITLE_LENGTH = 100
        const val MAX_DESCRIPTION_LENGTH = 300
    }
}

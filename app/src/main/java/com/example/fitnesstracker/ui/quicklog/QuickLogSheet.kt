package com.example.fitnesstracker.ui.quicklog

import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.filled.ArrowBack
import androidx.compose.material.icons.automirrored.filled.KeyboardArrowRight
import androidx.compose.material.icons.filled.Add
import androidx.compose.material.icons.filled.Close
import androidx.compose.material.icons.filled.Remove
import androidx.compose.material.icons.filled.Search
import androidx.compose.material.icons.automirrored.filled.TrendingUp
import androidx.compose.material.icons.outlined.Info
import androidx.compose.material3.Button
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.FilledTonalIconButton
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.ModalBottomSheet
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Slider
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.text.input.KeyboardType
import androidx.compose.ui.text.style.TextAlign
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.example.fitnesstracker.domain.model.Exercise
import com.example.fitnesstracker.domain.model.ExerciseCategory
import com.example.fitnesstracker.domain.model.ExerciseProgressions
import com.example.fitnesstracker.domain.model.TrackingType
import com.example.fitnesstracker.domain.model.WorkoutLog
import com.example.fitnesstracker.data.guides.ExerciseGuides
import com.example.fitnesstracker.ui.components.PlateCalculatorDialog
import androidx.compose.foundation.ExperimentalFoundationApi
import androidx.compose.foundation.combinedClickable
import com.example.fitnesstracker.ui.components.categoryIcon
import com.example.fitnesstracker.util.AthleteStandards
import com.example.fitnesstracker.util.Formatters
import java.time.LocalDate
import kotlin.math.roundToInt

/** Промежуточный или полный десятичный ввод: «8», «8,», «8,5», «,5» (но не одна точка/запятая). */
private val DECIMAL_INPUT_REGEX = Regex("(\\d+[.,]?\\d*|[.,]\\d+)")

/**
 * BottomSheet быстрого добавления / редактирования: поиск + чипсы категорий
 * -> компактная форма ввода с живым расчётом калорий -> «Сохранить».
 */
@OptIn(ExperimentalMaterial3Api::class)
@Composable
fun QuickLogSheet(viewModel: QuickLogViewModel, onDismiss: () -> Unit) {
    val state by viewModel.state.collectAsStateWithLifecycle()

    ModalBottomSheet(onDismissRequest = onDismiss) {
        Column(
            modifier = Modifier
                .fillMaxWidth()
                .navigationBarsPadding()
                .padding(horizontal = 16.dp)
        ) {
            val selected = state.selected
            if (selected == null) {
                ExercisePickerContent(state = state, viewModel = viewModel)
            } else {
                ExerciseFormContent(exercise = selected, state = state, viewModel = viewModel)
            }
            Spacer(modifier = Modifier.height(12.dp))
        }
    }

    if (state.showCreateDialog) {
        CreateExerciseDialog(
            onDismiss = { viewModel.dismissCreateDialog() },
            onCreate = { name, category, grip, trackingType ->
                viewModel.createCustomExercise(name, category, grip, trackingType)
            }
        )
    }

    val editingExercise = state.editingExercise
    if (state.showEditExerciseDialog && editingExercise != null) {
        EditExerciseDialog(
            exercise = editingExercise,
            onSave = viewModel::saveEditedExercise,
            onDelete = viewModel::deleteEditedExercise,
            onDismiss = viewModel::dismissEditExerciseDialog
        )
    }
}

// ─────────────────────────── Выбор упражнения ───────────────────────────

@Composable
private fun ExercisePickerContent(state: QuickLogUiState, viewModel: QuickLogViewModel) {
    var techniqueExercise by remember { mutableStateOf<Exercise?>(null) }
    var progressExercise by remember { mutableStateOf<Exercise?>(null) }

    Row(
        modifier = Modifier.fillMaxWidth(),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = "Записать упражнение",
                style = MaterialTheme.typography.titleLarge,
                fontWeight = FontWeight.SemiBold
            )
            val targetDay = state.targetDateEpochDay
            if (targetDay != null && targetDay != LocalDate.now().toEpochDay()) {
                Text(
                    text = "Запись на: ${Formatters.dayTitle(targetDay)}",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.primary,
                    fontWeight = FontWeight.Medium
                )
            }
        }
        IconButton(onClick = { viewModel.showCreateDialog() }) {
            Icon(imageVector = Icons.Filled.Add, contentDescription = "Своё упражнение")
        }
    }

    OutlinedTextField(
        value = state.query,
        onValueChange = { viewModel.onQueryChange(it) },
        modifier = Modifier.fillMaxWidth(),
        placeholder = { Text(text = "Поиск упражнения") },
        leadingIcon = { Icon(imageVector = Icons.Filled.Search, contentDescription = null) },
        singleLine = true,
        shape = RoundedCornerShape(16.dp)
    )

    Spacer(modifier = Modifier.height(12.dp))

    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        item {
            FilterChip(
                selected = state.selectedCategory == null,
                onClick = { viewModel.onCategorySelect(null) },
                label = { Text(text = "Все") }
            )
        }
        items(ExerciseCategory.entries) { category ->
            FilterChip(
                selected = state.selectedCategory == category,
                onClick = { viewModel.onCategorySelect(category) },
                label = { Text(text = category.label) }
            )
        }
    }

    Spacer(modifier = Modifier.height(12.dp))

    LazyColumn(
        modifier = Modifier
            .fillMaxWidth()
            .heightIn(max = 420.dp),
        verticalArrangement = Arrangement.spacedBy(2.dp)
    ) {
        items(state.filteredExercises, key = { it.id }) { exercise ->
            ExerciseListItem(
                exercise = exercise,
                onClick = { viewModel.selectExercise(exercise) },
                onLongClick = { viewModel.onExerciseLongPress(exercise) },
                onShowTechnique = { techniqueExercise = exercise },
                onShowProgress = { progressExercise = exercise }
            )
        }
        item(key = "create_custom") {
            AddCustomExerciseItem(onClick = { viewModel.showCreateDialog() })
        }
        if (state.allExercises.any { it.isCustom }) {
            item(key = "custom_hint") {
                Text(
                    text = "Долгое нажатие на «своё» упражнение — изменить или удалить",
                    style = MaterialTheme.typography.bodySmall,
                    color = MaterialTheme.colorScheme.onSurfaceVariant.copy(alpha = 0.7f),
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 4.dp)
                )
            }
        }
    }

    techniqueExercise?.let { ex ->
        val guide = ExerciseGuides.guideFor(ex.id)
        if (guide != null) {
            ExerciseTechniqueSheet(
                exercise = ex,
                guide = guide,
                onDismiss = { techniqueExercise = null }
            )
        }
    }

    progressExercise?.let { ex ->
        val logsFlow = remember(ex.id) { viewModel.observeLogsForExercise(ex.id) }
        val logs: List<WorkoutLog> by logsFlow.collectAsStateWithLifecycle(initialValue = emptyList())
        ExerciseProgressSheet(
            exercise = ex,
            logs = logs,
            onDismiss = { progressExercise = null }
        )
    }
}

@OptIn(ExperimentalFoundationApi::class)
@Composable
private fun ExerciseListItem(
    exercise: Exercise,
    onClick: () -> Unit,
    onLongClick: () -> Unit,
    onShowTechnique: (() -> Unit)? = null,
    onShowProgress: (() -> Unit)? = null
) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .combinedClickable(
                onClick = onClick,
                onLongClick = onLongClick
            )
            .padding(horizontal = 12.dp, vertical = 8.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            modifier = Modifier
                .size(40.dp)
                .clip(CircleShape)
                .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.12f)),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = categoryIcon(exercise.category),
                contentDescription = null,
                tint = MaterialTheme.colorScheme.primary,
                modifier = Modifier.size(22.dp)
            )
        }
        Spacer(modifier = Modifier.width(12.dp))
        Column(modifier = Modifier.weight(1f)) {
            Text(
                text = exercise.name,
                style = MaterialTheme.typography.bodyLarge,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
            Text(
                text = exerciseSubtitle(exercise),
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis
            )
        }
        if (onShowProgress != null) {
            Surface(
                shape = CircleShape,
                color = MaterialTheme.colorScheme.secondary.copy(alpha = 0.12f),
                modifier = Modifier
                    .size(32.dp)
                    .clip(CircleShape)
                    .clickable(onClick = onShowProgress)
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.TrendingUp,
                        contentDescription = "Прогресс и 1RM",
                        tint = MaterialTheme.colorScheme.secondary,
                        modifier = Modifier.size(18.dp)
                    )
                }
            }
        }
        if (onShowTechnique != null && ExerciseGuides.hasGuide(exercise.id)) {
            Spacer(modifier = Modifier.width(6.dp))
            Surface(
                shape = CircleShape,
                color = MaterialTheme.colorScheme.primary.copy(alpha = 0.12f),
                modifier = Modifier
                    .size(32.dp)
                    .clip(CircleShape)
                    .clickable(onClick = onShowTechnique)
            ) {
                Box(contentAlignment = Alignment.Center) {
                    Icon(
                        imageVector = Icons.Outlined.Info,
                        contentDescription = "Техника выполнения",
                        tint = MaterialTheme.colorScheme.primary,
                        modifier = Modifier.size(18.dp)
                    )
                }
            }
        }
    }
}

private fun exerciseSubtitle(exercise: Exercise): String {
    val guide = ExerciseGuides.guideFor(exercise.id)
    val muscles = guide?.primaryMuscles?.take(2)?.joinToString(", ")
    val detail = exercise.gripType ?: exercise.category.label
    val text = when {
        muscles != null && exercise.gripType != null -> "$detail · $muscles"
        muscles != null -> "$muscles · $detail"
        else -> detail
    }
    return if (exercise.isCustom) "$text · своё" else text
}

@Composable
private fun AddCustomExerciseItem(onClick: () -> Unit) {
    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(16.dp))
            .clickable(onClick = onClick)
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Box(
            modifier = Modifier
                .size(40.dp)
                .clip(CircleShape)
                .background(MaterialTheme.colorScheme.secondary.copy(alpha = 0.15f)),
            contentAlignment = Alignment.Center
        ) {
            Icon(
                imageVector = Icons.Filled.Add,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.secondary,
                modifier = Modifier.size(22.dp)
            )
        }
        Spacer(modifier = Modifier.width(12.dp))
        Column {
            Text(text = "Создать своё упражнение", style = MaterialTheme.typography.bodyLarge)
            Text(
                text = "Если нужного нет в списке",
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.onSurfaceVariant
            )
        }
    }
}

// ─────────────────────────── Форма ввода ───────────────────────────

@Composable
private fun ExerciseFormContent(exercise: Exercise, state: QuickLogUiState, viewModel: QuickLogViewModel) {
    var showTechnique by remember { mutableStateOf(false) }
    var showProgress by remember { mutableStateOf(false) }

    // Форма прокручивается: на невысоких экранах и при крупном шрифте кнопка «Сохранить»
    // остаётся доступной над системной навигационной панелью.
    Column(modifier = Modifier.verticalScroll(rememberScrollState())) {
        Row(
            modifier = Modifier.fillMaxWidth(),
            verticalAlignment = Alignment.CenterVertically
        ) {
            IconButton(onClick = { viewModel.clearSelection() }, enabled = !state.isSaving) {
                Icon(
                    imageVector = Icons.AutoMirrored.Filled.ArrowBack,
                    contentDescription = "К списку упражнений"
                )
            }
            Column(modifier = Modifier.weight(1f)) {
                if (state.editingLog != null) {
                    val dateStr = Formatters.dayTitle(state.editingLog.dateEpochDay)
                    Text(
                        text = "Редактирование записи ($dateStr)",
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.secondary,
                        fontWeight = FontWeight.Medium
                    )
                } else {
                    val targetDay = state.targetDateEpochDay
                    if (targetDay != null && targetDay != LocalDate.now().toEpochDay()) {
                        Text(
                            text = "Запись на: ${Formatters.dayTitle(targetDay)}",
                            style = MaterialTheme.typography.labelMedium,
                            color = MaterialTheme.colorScheme.primary,
                            fontWeight = FontWeight.Medium
                        )
                    }
                }
                Text(
                    text = exercise.name,
                    style = MaterialTheme.typography.titleLarge,
                    fontWeight = FontWeight.SemiBold,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis
                )
                exercise.gripType?.let { grip ->
                    Text(
                        text = grip,
                        style = MaterialTheme.typography.bodyMedium,
                        color = MaterialTheme.colorScheme.onSurfaceVariant
                    )
                }
            }
            IconButton(onClick = { showProgress = true }) {
                Icon(
                    imageVector = Icons.AutoMirrored.Filled.TrendingUp,
                    contentDescription = "Прогресс и 1RM",
                    tint = MaterialTheme.colorScheme.secondary
                )
            }
            if (ExerciseGuides.hasGuide(exercise.id)) {
                IconButton(onClick = { showTechnique = true }) {
                    Icon(
                        imageVector = Icons.Outlined.Info,
                        contentDescription = "Техника выполнения",
                        tint = MaterialTheme.colorScheme.primary
                    )
                }
            }
        }

        if (ExerciseGuides.hasGuide(exercise.id)) {
            val guide = ExerciseGuides.guideFor(exercise.id)
            Spacer(modifier = Modifier.height(6.dp))
            Surface(
                shape = RoundedCornerShape(14.dp),
                color = MaterialTheme.colorScheme.primary.copy(alpha = 0.12f),
                modifier = Modifier
                    .fillMaxWidth()
                    .clip(RoundedCornerShape(14.dp))
                    .clickable { showTechnique = true }
            ) {
                Row(
                    modifier = Modifier.padding(horizontal = 12.dp, vertical = 9.dp),
                    verticalAlignment = Alignment.CenterVertically
                ) {
                    Box(
                        modifier = Modifier
                            .size(32.dp)
                            .clip(CircleShape)
                            .background(MaterialTheme.colorScheme.primary.copy(alpha = 0.2f)),
                        contentAlignment = Alignment.Center
                    ) {
                        Icon(
                            imageVector = Icons.Outlined.Info,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.primary,
                            modifier = Modifier.size(18.dp)
                        )
                    }
                    Spacer(modifier = Modifier.width(10.dp))
                    Column(modifier = Modifier.weight(1f)) {
                        Text(
                            text = "Техника выполнения и анимация",
                            style = MaterialTheme.typography.labelLarge,
                            fontWeight = FontWeight.SemiBold,
                            color = MaterialTheme.colorScheme.primary
                        )
                        guide?.let {
                            Text(
                                text = it.primaryMuscles.joinToString(" · "),
                                style = MaterialTheme.typography.bodySmall,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                                maxLines = 1,
                                overflow = TextOverflow.Ellipsis
                            )
                        }
                    }
                    Icon(
                        imageVector = Icons.AutoMirrored.Filled.KeyboardArrowRight,
                        contentDescription = null,
                        tint = MaterialTheme.colorScheme.primary.copy(alpha = 0.7f),
                        modifier = Modifier.size(20.dp)
                    )
                }
            }
            Spacer(modifier = Modifier.height(10.dp))
        } else {
            Spacer(modifier = Modifier.height(8.dp))
        }

        when (exercise.trackingType) {
            TrackingType.REPS -> RepsForm(state = state, viewModel = viewModel)
            TrackingType.REPS_WEIGHT -> {
                RepsForm(state = state, viewModel = viewModel)
                Spacer(modifier = Modifier.height(16.dp))
                WeightForm(exercise = exercise, state = state, viewModel = viewModel)
            }
            TrackingType.CARDIO_SPEED -> CardioForm(exercise = exercise, state = state, viewModel = viewModel)
            TrackingType.DURATION -> DurationForm(state = state, viewModel = viewModel)
        }

        if (exercise.trackingType == TrackingType.REPS || exercise.trackingType == TrackingType.REPS_WEIGHT) {
            Spacer(modifier = Modifier.height(12.dp))
            ProgressionHint(exercise = exercise, state = state, viewModel = viewModel)
        }

        Spacer(modifier = Modifier.height(20.dp))

        Text(
            text = "Примерный расход: ~${state.previewKcal} ккал",
            style = MaterialTheme.typography.titleMedium,
            fontWeight = FontWeight.SemiBold,
            color = MaterialTheme.colorScheme.primary,
            textAlign = TextAlign.Center,
            modifier = Modifier.fillMaxWidth()
        )

        val levelValue: Float? = when (exercise.trackingType) {
            TrackingType.REPS -> state.reps.toFloat().takeIf { it > 0f }
            TrackingType.DURATION -> (state.durationMinutes * 60f).takeIf { it > 0f }
            else -> null
        }
        levelValue?.let { value ->
            AthleteStandards.levelFor(exercise.id, value)?.let { level ->
                Spacer(modifier = Modifier.height(8.dp))
                Text(
                    text = "🏅 Уровень: ${level.label}",
                    style = MaterialTheme.typography.labelLarge,
                    color = MaterialTheme.colorScheme.secondary,
                    textAlign = TextAlign.Center,
                    modifier = Modifier.fillMaxWidth()
                )
            }
        }

        state.saveError?.let { error ->
            Spacer(modifier = Modifier.height(10.dp))
            Text(
                text = error,
                style = MaterialTheme.typography.bodySmall,
                color = MaterialTheme.colorScheme.error,
                textAlign = TextAlign.Center,
                modifier = Modifier.fillMaxWidth()
            )
        }

        Spacer(modifier = Modifier.height(16.dp))

        Button(
            onClick = { viewModel.save() },
            enabled = state.previewKcal > 0 && !state.isSaving,
            modifier = Modifier
                .fillMaxWidth()
                .height(56.dp),
            shape = RoundedCornerShape(16.dp)
        ) {
            Text(
                text = when {
                    state.isSaving -> "Сохранение…"
                    state.editingLog != null -> "Сохранить изменения"
                    else -> "Сохранить"
                },
                style = MaterialTheme.typography.titleMedium
            )
        }
    }

    if (showTechnique) {
        val guide = ExerciseGuides.guideFor(exercise.id)
        if (guide != null) {
            ExerciseTechniqueSheet(
                exercise = exercise,
                guide = guide,
                onDismiss = { showTechnique = false }
            )
        }
    }

    if (showProgress) {
        val logsFlow = remember(exercise.id) { viewModel.observeLogsForExercise(exercise.id) }
        val logs: List<WorkoutLog> by logsFlow.collectAsStateWithLifecycle(initialValue = emptyList())
        ExerciseProgressSheet(
            exercise = exercise,
            logs = logs,
            onDismiss = { showProgress = false }
        )
    }
}

@Composable
private fun SectionLabel(text: String) {
    Text(
        text = text,
        style = MaterialTheme.typography.labelLarge,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(bottom = 6.dp)
    )
}

@Composable
private fun ChipSelectorRow(options: List<String>, selectedValue: String, onSelect: (String) -> Unit) {
    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
        items(options) { option ->
            FilterChip(
                selected = option == selectedValue,
                onClick = { onSelect(option) },
                label = { Text(text = option) }
            )
        }
    }
}

@Composable
private fun NumberField(
    value: String,
    suffix: String,
    width: Dp = 110.dp,
    decimal: Boolean = false,
    onValueChange: (String) -> Unit
) {
    var text by remember(value) { mutableStateOf(value) }
    OutlinedTextField(
        value = text,
        onValueChange = { input ->
            text = input
            onValueChange(input)
        },
        suffix = { Text(text = suffix) },
        singleLine = true,
        keyboardOptions = KeyboardOptions(
            keyboardType = if (decimal) KeyboardType.Decimal else KeyboardType.Number
        ),
        shape = RoundedCornerShape(12.dp),
        modifier = Modifier.width(width)
    )
}

@Composable
private fun StepperRow(
    minusIcon: ImageVector,
    plusIcon: ImageVector,
    minusDescription: String,
    plusDescription: String,
    onMinus: () -> Unit,
    onPlus: () -> Unit,
    field: @Composable () -> Unit
) {
    Row(verticalAlignment = Alignment.CenterVertically) {
        FilledTonalIconButton(onClick = onMinus) {
            Icon(imageVector = minusIcon, contentDescription = minusDescription)
        }
        Spacer(modifier = Modifier.width(10.dp))
        Box(modifier = Modifier.weight(1f), contentAlignment = Alignment.Center) { field() }
        Spacer(modifier = Modifier.width(10.dp))
        FilledTonalIconButton(onClick = onPlus) {
            Icon(imageVector = plusIcon, contentDescription = plusDescription)
        }
    }
}

// ── Повторения ──

private val repPresets = listOf(5, 8, 10, 12, 15, 20, 25)

@Composable
private fun RepsForm(state: QuickLogUiState, viewModel: QuickLogViewModel) {
    SectionLabel(text = "Повторения")
    ChipSelectorRow(
        options = repPresets.map { "$it" },
        selectedValue = state.reps.toString(),
        onSelect = { it.toIntOrNull()?.let(viewModel::setReps) }
    )
    Spacer(modifier = Modifier.height(10.dp))
    StepperRow(
        minusIcon = Icons.Filled.Remove,
        plusIcon = Icons.Filled.Add,
        minusDescription = "Минус повторение",
        plusDescription = "Плюс повторение",
        onMinus = { viewModel.setReps(state.reps - 1) },
        onPlus = { viewModel.setReps(state.reps + 1) },
        field = {
            NumberField(
                value = state.reps.toString(),
                suffix = "повт.",
                onValueChange = { input ->
                    if (input.isBlank()) {
                        viewModel.setReps(0)
                    } else {
                        val parsed = input.toIntOrNull()
                        if (parsed != null) viewModel.setReps(parsed) else viewModel.setReps(0)
                    }
                }
            )
        }
    )
}

// ── Вес гантелей / штанги ──

private val dumbbellWeightPresets = listOf(2f, 4f, 6f, 8f, 10f, 12f, 16f, 20f, 24f)
private val barbellWeightPresets = listOf(30f, 40f, 50f, 60f, 70f, 80f, 100f, 120f)

@Composable
private fun WeightForm(exercise: Exercise, state: QuickLogUiState, viewModel: QuickLogViewModel) {
    var showPlateCalc by remember { mutableStateOf(false) }
    // Только настоящие упражнения со штангой: «жим гантелей» или «приседания с гантелями»
    // не должны получать пресеты штанги и калькулятор блинов.
    val isBarbell = exercise.category == ExerciseCategory.BARBELL

    val label = if (isBarbell) "Вес штанги (кг)" else "Вес отягощения (кг)"
    val basePresets = if (isBarbell) barbellWeightPresets else dumbbellWeightPresets

    Row(
        modifier = Modifier.fillMaxWidth(),
        horizontalArrangement = Arrangement.SpaceBetween,
        verticalAlignment = Alignment.CenterVertically
    ) {
        SectionLabel(text = label)
        if (isBarbell) {
            FilledTonalButton(
                onClick = { showPlateCalc = true },
                shape = RoundedCornerShape(12.dp),
                contentPadding = androidx.compose.foundation.layout.PaddingValues(horizontal = 10.dp, vertical = 4.dp),
                modifier = Modifier.height(34.dp)
            ) {
                Text(text = "🏋️ Блины", style = MaterialTheme.typography.labelMedium)
            }
        }
    }

    val options = buildList {
        state.lastUsedWeightKg?.let { last ->
            if (basePresets.none { it == last }) add(last)
        }
        addAll(basePresets)
    }
    ChipSelectorRow(
        options = options.map { Formatters.number(it) },
        selectedValue = Formatters.number(state.weightKg),
        onSelect = { it.replace(',', '.').toFloatOrNull()?.let(viewModel::setWeight) }
    )
    state.lastUsedWeightKg?.let { lastWeight ->
        Text(
            text = "Сохранён прошлый вес: ${Formatters.number(lastWeight)} кг",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(top = 4.dp)
        )
    }
    Spacer(modifier = Modifier.height(10.dp))
    val step = if (isBarbell) 2.5f else 0.5f
    StepperRow(
        minusIcon = Icons.Filled.Remove,
        plusIcon = Icons.Filled.Add,
        minusDescription = "Меньше вес",
        plusDescription = "Больше вес",
        onMinus = { viewModel.setWeight(maxOf(0f, state.weightKg - step)) },
        onPlus = { viewModel.setWeight(state.weightKg + step) },
        field = {
            NumberField(
                value = Formatters.number(state.weightKg),
                suffix = "кг",
                decimal = true,
                onValueChange = { input ->
                    val normalized = input.replace(',', '.')
                    when {
                        input.isBlank() -> viewModel.setWeight(0f)
                        normalized.matches(DECIMAL_INPUT_REGEX) ->
                            normalized.toFloatOrNull()?.let(viewModel::setWeight)
                        else -> viewModel.setWeight(0f)
                    }
                }
            )
        }
    )

    if (showPlateCalc) {
        PlateCalculatorDialog(
            initialWeightKg = state.weightKg,
            onApplyWeight = { newWeight ->
                viewModel.setWeight(newWeight)
            },
            onDismiss = { showPlateCalc = false }
        )
    }
}

// ── Кардио: скорость + расстояние, длительность необязательна ──

@Composable
private fun CardioForm(exercise: Exercise, state: QuickLogUiState, viewModel: QuickLogViewModel) {
    SectionLabel(text = "Скорость (км/ч)")
    ChipSelectorRow(
        options = viewModel.speedPresets(exercise).map { Formatters.number(it) },
        selectedValue = Formatters.number(state.speedKmh),
        onSelect = { it.replace(',', '.').toFloatOrNull()?.let(viewModel::setSpeed) }
    )
    Text(
        text = "Точная скорость: ${Formatters.number(state.speedKmh)} км/ч",
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(top = 8.dp)
    )
    Slider(
        value = state.speedKmh,
        onValueChange = { viewModel.setSpeed((it * 10).roundToInt() / 10f) },
        valueRange = 1f..20f,
        steps = 37
    )

    Spacer(modifier = Modifier.height(12.dp))

    SectionLabel(text = "Расстояние (км)")
    ChipSelectorRow(
        options = viewModel.distancePresets(exercise).map { Formatters.number(it) },
        selectedValue = Formatters.number(state.distanceKm),
        onSelect = { it.replace(',', '.').toFloatOrNull()?.let(viewModel::setDistance) }
    )
    Spacer(modifier = Modifier.height(10.dp))
    StepperRow(
        minusIcon = Icons.Filled.Remove,
        plusIcon = Icons.Filled.Add,
        minusDescription = "Минус 0.1 км",
        plusDescription = "Плюс 0.1 км",
        onMinus = { viewModel.changeDistance(-0.1f) },
        onPlus = { viewModel.changeDistance(0.1f) },
        field = {
            NumberField(
                value = Formatters.number(state.distanceKm),
                suffix = "км",
                decimal = true,
                onValueChange = { input ->
                    val normalized = input.replace(',', '.')
                    when {
                        input.isBlank() -> viewModel.setDistance(0f)
                        normalized.matches(DECIMAL_INPUT_REGEX) ->
                            normalized.toFloatOrNull()?.let(viewModel::setDistance)
                        else -> viewModel.setDistance(0f)
                    }
                }
            )
        }
    )

    Spacer(modifier = Modifier.height(16.dp))

    SectionLabel(text = "Длительность (мин) — необязательно")
    Row(horizontalArrangement = Arrangement.spacedBy(8.dp), modifier = Modifier.fillMaxWidth()) {
        FilterChip(
            selected = state.cardioDurationMinutes == null,
            onClick = { viewModel.setCardioDuration(null) },
            label = { Text(text = "Не указывать") }
        )
        LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
            items(listOf(10, 15, 20, 30, 45, 60)) { minutes ->
                FilterChip(
                    selected = state.cardioDurationMinutes == minutes.toFloat(),
                    onClick = { viewModel.setCardioDuration(minutes.toFloat()) },
                    label = { Text(text = "$minutes") }
                )
            }
        }
    }
    Spacer(modifier = Modifier.height(10.dp))
    StepperRow(
        minusIcon = Icons.Filled.Remove,
        plusIcon = Icons.Filled.Add,
        minusDescription = "Минус 5 минут",
        plusDescription = "Плюс 5 минут",
        onMinus = { viewModel.setCardioDuration((state.cardioDurationMinutes ?: 0f) - 5f) },
        onPlus = { viewModel.setCardioDuration((state.cardioDurationMinutes ?: 0f) + 5f) },
        field = {
            NumberField(
                value = state.cardioDurationMinutes?.let { Formatters.number(it) } ?: "",
                suffix = "мин",
                decimal = true,
                onValueChange = { input ->
                    val normalized = input.replace(',', '.')
                    when {
                        input.isBlank() -> viewModel.setCardioDuration(null)
                        normalized.matches(DECIMAL_INPUT_REGEX) ->
                            normalized.toFloatOrNull()?.let(viewModel::setCardioDuration)
                        else -> viewModel.setCardioDuration(null)
                    }
                }
            )
        }
    )
    if (state.cardioDurationMinutes == null && state.distanceKm > 0f && state.speedKmh > 0f) {
        Text(
            text = "Длительность не указана — рассчитаем из расстояния: " +
                "≈ ${Formatters.minutes(viewModel.effectiveCardioMinutes(state).toFloat())}",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(top = 6.dp)
        )
    }
}

// ── Статика (планка) ──

private val durationPresets = listOf(0.5f, 1f, 1.5f, 2f, 3f, 5f)

@Composable
private fun DurationForm(state: QuickLogUiState, viewModel: QuickLogViewModel) {
    SectionLabel(text = "Длительность")
    ChipSelectorRow(
        options = durationPresets.map { Formatters.number(it) },
        selectedValue = Formatters.number(state.durationMinutes),
        onSelect = { it.replace(',', '.').toFloatOrNull()?.let(viewModel::setDuration) }
    )
    Spacer(modifier = Modifier.height(10.dp))
    StepperRow(
        minusIcon = Icons.Filled.Remove,
        plusIcon = Icons.Filled.Add,
        minusDescription = "Минус 15 секунд",
        plusDescription = "Плюс 15 секунд",
        onMinus = { viewModel.setDuration(state.durationMinutes - 0.25f) },
        onPlus = { viewModel.setDuration(state.durationMinutes + 0.25f) },
        field = {
            NumberField(
                value = Formatters.number(state.durationMinutes),
                suffix = "мин",
                decimal = true,
                onValueChange = { input ->
                    val normalized = input.replace(',', '.')
                    when {
                        input.isBlank() -> viewModel.setDuration(0f)
                        normalized.matches(DECIMAL_INPUT_REGEX) ->
                            normalized.toFloatOrNull()?.let(viewModel::setDuration)
                        else -> viewModel.setDuration(0f)
                    }
                }
            )
        }
    )
    Text(
        text = "Шаг кнопок: 15 секунд",
        style = MaterialTheme.typography.bodySmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(top = 6.dp)
    )
}

/**
 * Подсказка прогрессии калистеники: следующий уровень цепочки, к которому
 * можно перейти одним тапом (упражнения пакета должны быть импортированы).
 */
@Composable
private fun ProgressionHint(exercise: Exercise, state: QuickLogUiState, viewModel: QuickLogViewModel) {
    val chain = ExerciseProgressions.chainFor(exercise.id) ?: return
    val nextId = chain.nextAfter(exercise.id) ?: return
    val next = state.allExercises.firstOrNull { it.id == nextId } ?: return

    Row(
        modifier = Modifier
            .fillMaxWidth()
            .clip(RoundedCornerShape(12.dp))
            .clickable { viewModel.selectExercise(next) }
            .background(MaterialTheme.colorScheme.secondary.copy(alpha = 0.10f))
            .padding(horizontal = 12.dp, vertical = 10.dp),
        verticalAlignment = Alignment.CenterVertically
    ) {
        Text(
            text = (if (state.reps >= 15) "Делаешь легко? " else "") + "Следующий уровень: ",
            style = MaterialTheme.typography.bodySmall,
            color = MaterialTheme.colorScheme.onSurfaceVariant
        )
        Text(
            text = "${next.displayName} →",
            style = MaterialTheme.typography.bodySmall,
            fontWeight = FontWeight.SemiBold,
            color = MaterialTheme.colorScheme.secondary
        )
    }
}

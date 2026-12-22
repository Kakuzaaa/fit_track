package com.example.fitnesstracker.data.repository

import com.example.fitnesstracker.data.local.dao.WeightLogDao
import com.example.fitnesstracker.data.local.entity.WeightLogEntity
import com.example.fitnesstracker.domain.model.WeightLog
import com.example.fitnesstracker.domain.repository.WeightRepository
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.map

class WeightRepositoryImpl(private val dao: WeightLogDao) : WeightRepository {

    override fun observeAll(): Flow<List<WeightLog>> = dao.observeAll().map { list ->
        list.map { it.toDomain() }
    }

    override fun observeLatest(): Flow<WeightLog?> = dao.observeLatest().map { entity ->
        entity?.toDomain()
    }

    override suspend fun getLatestForDay(dateEpochDay: Long): WeightLog? =
        dao.getLatestForDay(dateEpochDay)?.toDomain()

    override suspend fun addWeight(weightKg: Double, dateEpochDay: Long): Long {
        require(weightKg.isFinite() && weightKg in 30.0..250.0) { "Вес должен быть от 30 до 250 кг" }
        return dao.insert(
            WeightLogEntity(
                dateEpochDay = dateEpochDay,
                weightKg = weightKg,
                timestamp = System.currentTimeMillis()
            )
        )
    }

    override suspend fun addEntries(entries: List<WeightLog>) {
        if (entries.isEmpty()) return
        dao.insertAll(
            entries.map {
                WeightLogEntity(
                    id = 0L,
                    dateEpochDay = it.dateEpochDay,
                    weightKg = it.weightKg,
                    timestamp = it.timestamp
                )
            }
        )
    }

    override suspend fun deleteWeight(id: Long) {
        dao.deleteById(id)
    }

    private fun WeightLogEntity.toDomain(): WeightLog =
        WeightLog(id = id, dateEpochDay = dateEpochDay, weightKg = weightKg, timestamp = timestamp)
}

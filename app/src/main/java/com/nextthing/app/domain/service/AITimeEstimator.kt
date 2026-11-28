package com.nextthing.app.domain.service

import com.nextthing.app.domain.model.Task

data class TimeEstimate(
    val estimatedMinutes: Int,
    val reasoning: String,
    val similarTaskCount: Int,
    val references: List<EstimateReference> = emptyList()
)

data class EstimateReference(val title: String, val minutes: Long)

interface AITimeEstimator {
    suspend fun estimateTime(
        taskTitle: String,
        taskDescription: String,
        categoryName: String?,
        recentCompletedTasks: List<Task>
    ): Result<TimeEstimate>
}

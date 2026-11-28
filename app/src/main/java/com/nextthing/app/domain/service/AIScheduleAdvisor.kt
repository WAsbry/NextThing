package com.nextthing.app.domain.service

import com.nextthing.app.domain.model.Task

data class ScheduleAdvice(
    val summary: String,
    val suggestions: List<String>,
    val todayPending: List<Task> = emptyList(),
    val overdueCount: Int = 0
)

interface AIScheduleAdvisor {
    suspend fun analyzeSchedule(
        overdueTasks: List<Task>,
        todayTasks: List<Task>,
        urgentTasks: List<Task>
    ): Result<ScheduleAdvice>
}

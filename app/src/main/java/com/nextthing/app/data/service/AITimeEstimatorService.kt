package com.nextthing.app.data.service

import com.google.gson.Gson
import com.nextthing.app.domain.model.Task
import com.nextthing.app.domain.service.AITimeEstimator
import com.nextthing.app.domain.service.TimeEstimate
import timber.log.Timber
import java.time.temporal.ChronoUnit
import javax.inject.Inject
import javax.inject.Singleton

@Singleton
class AITimeEstimatorService @Inject constructor(
    private val aiCompletionClient: AICompletionClient,
    private val gson: Gson
) : AITimeEstimator {

    override suspend fun estimateTime(
        taskTitle: String,
        taskDescription: String,
        categoryName: String?,
        recentCompletedTasks: List<Task>
    ): Result<TimeEstimate> {
        return try {
            val history = recentCompletedTasks.take(20)
            val reply = aiCompletionClient.complete(buildPrompt(taskTitle, taskDescription, categoryName, history)).getOrThrow()
            val obj = AIJsonHelper.parseAIJson(gson, reply)
            val references = obj.get("referenceIds")?.takeIf { it.isJsonArray }?.asJsonArray
                ?.mapNotNull { runCatching { it.asString }.getOrNull() }.orEmpty().distinct()
                .mapNotNull { id -> history.firstOrNull { it.id == id } }
                .map { com.nextthing.app.domain.service.EstimateReference(it.title, historyMinutes(it)) }
            Result.success(
                TimeEstimate(
                    estimatedMinutes = obj.get("estimatedMinutes")?.asInt ?: 60,
                    reasoning = obj.get("reasoning")?.asString ?: "",
                    similarTaskCount = if (references.isNotEmpty()) references.size else obj.get("similarTaskCount")?.asInt ?: 0,
                    references = references
                )
            )
        } catch (e: Exception) {
            Timber.tag("AI-Time").e(e, "Time estimation failed")
            Result.failure(Exception("AI time estimation failed: ${e.message}"))
        }
    }

    private fun historyMinutes(task: Task): Long = if (task.actualDuration > 0) task.actualDuration.toLong()
        else ChronoUnit.MINUTES.between(task.createdAt, task.completedAt ?: task.updatedAt).coerceAtLeast(0)

    private fun buildPrompt(
        taskTitle: String,
        taskDescription: String,
        categoryName: String?,
        recentCompletedTasks: List<Task>
    ): String {
        return buildString {
            appendLine("Estimate how many minutes the task will take. Use similar historical completed tasks when possible.")
            appendLine("Explain the estimate briefly in Chinese. List only the IDs of historical tasks actually used. Use [] if none.")
            appendLine("Return only JSON: {\"estimatedMinutes\":120,\"reasoning\":\"...\",\"similarTaskCount\":0,\"referenceIds\":[]}")
            appendLine()
            appendLine("Task title: $taskTitle")
            appendLine("Task description: ${taskDescription.ifBlank { "none" }}")
            appendLine("Category: ${categoryName ?: "unknown"}")

            if (recentCompletedTasks.isNotEmpty()) {
                appendLine()
                appendLine("Recent completed tasks:")
                recentCompletedTasks.forEach { task ->
                    appendLine("- id=${task.id} | ${task.title} | category=${task.category.name} | duration=${historyMinutes(task)}min")
                }
            }
        }
    }
}

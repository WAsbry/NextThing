package com.nextthing.app.work

import android.content.Context
import androidx.hilt.work.HiltWorker
import androidx.work.CoroutineWorker
import androidx.work.WorkerParameters
import androidx.work.workDataOf
import com.nextthing.app.data.local.BriefingReport
import com.nextthing.app.data.local.BriefingReportStore
import com.nextthing.app.data.preferences.BriefingPreferences
import com.nextthing.app.domain.model.TaskStatus
import com.nextthing.app.domain.repository.TaskRepository
import com.nextthing.app.domain.service.AIBriefingGenerator
import com.nextthing.app.domain.service.AIBriefingGenerator.BriefingType
import com.nextthing.app.util.NotificationHelper
import dagger.assisted.Assisted
import dagger.assisted.AssistedInject
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import kotlinx.coroutines.flow.first
import timber.log.Timber
import java.time.LocalDate
import java.time.LocalDateTime
import java.time.LocalTime
import java.time.format.DateTimeFormatter

@HiltWorker
class DailyBriefingWorker @AssistedInject constructor(
    @Assisted context: Context,
    @Assisted params: WorkerParameters,
    private val taskRepository: TaskRepository,
    private val briefingPreferences: BriefingPreferences,
    private val briefingGenerator: AIBriefingGenerator,
    private val notificationHelper: NotificationHelper
) : CoroutineWorker(context, params) {

    companion object {
        const val KEY_BRIEFING_TYPE = "briefing_type"
        const val KEY_REPORT_ID = "briefing_report_id"
        private const val TAG = "AI-Briefing"
    }

    override suspend fun doWork(): Result {
        return try {
            if (!briefingPreferences.isEnabledOnce()) {
                Timber.tag(TAG).d("早晚报未启用，跳过")
                return Result.success()
            }

            val now = LocalDateTime.now()
            val morningHour = briefingPreferences.getMorningHourOnce()
            val morningMinute = briefingPreferences.getMorningMinuteOnce()
            val eveningHour = briefingPreferences.getEveningHourOnce()
            val eveningMinute = briefingPreferences.getEveningMinuteOnce()

            val type = BriefingTypeResolver.resolve(
                scheduledType = inputData.getString(KEY_BRIEFING_TYPE),
                now = now.toLocalTime(),
                morningTime = LocalTime.of(morningHour, morningMinute),
                eveningTime = LocalTime.of(eveningHour, eveningMinute)
            )

            Timber.tag(TAG).d("开始生成${if (type == BriefingType.MORNING) "早报" else "晚报"}")

            val taskData = buildTaskData(type)

            val content = briefingGenerator.generateBriefing(type, taskData)
                .getOrElse { error ->
                    if (error is CancellationException) throw error
                    Timber.tag(TAG).w(error, "AI 简报失败，使用本地 fallback")
                    buildFallbackBriefing(type, taskData)
                }

            val report = BriefingReport(type, System.currentTimeMillis(), content.ifBlank { buildFallbackBriefing(type, taskData) })
            val reportId = withContext(Dispatchers.IO) {
                BriefingReportStore(applicationContext.filesDir).save(report)
            }
            notificationHelper.showBriefingNotification(type, reportId)
            Result.success(workDataOf(KEY_REPORT_ID to reportId))
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            Timber.tag(TAG).e(e, "DailyBriefingWorker 异常")
            WorkerFailurePolicy.result(TAG, runAttemptCount)
        }
    }

    private suspend fun buildTaskData(type: BriefingType): String {
        val sb = StringBuilder()
        val today = LocalDate.now()
        val formatter = DateTimeFormatter.ofPattern("HH:mm")

        if (type == BriefingType.MORNING) {
            val todayTasks = taskRepository.getTodayTasks().first()
            val overdueTasks = taskRepository.getOverdueTasks().first()

            sb.appendLine("=== 今日待办 (${todayTasks.size}件) ===")
            todayTasks.forEach { task ->
                val time = task.dueDate?.format(formatter) ?: "无时间"
                val status = if (task.status == TaskStatus.COMPLETED) "✅" else "⏳"
                val priority = task.importanceUrgency?.displayName?.let { "[$it]" } ?: ""
                sb.appendLine("$status $time ${task.title} ${task.category.name} $priority")
            }

            if (overdueTasks.isNotEmpty()) {
                sb.appendLine()
                sb.appendLine("=== 逾期未完成 (${overdueTasks.size}件) ===")
                overdueTasks.forEach { task ->
                    val due = task.dueDate?.format(DateTimeFormatter.ofPattern("MM/dd HH:mm")) ?: ""
                    sb.appendLine("⚠️ ${task.title} (截止: $due)")
                }
            }
        } else {
            val todayTasks = taskRepository.getTodayTasks().first()
            val completed = todayTasks.filter { it.status == TaskStatus.COMPLETED }
            val pending = todayTasks.filter { it.status != TaskStatus.COMPLETED }

            sb.appendLine("=== 今日完成 (${completed.size}件) ===")
            completed.forEach { task ->
                val time = task.completedAt?.format(formatter) ?: ""
                sb.appendLine("✅ $time ${task.title}")
            }

            if (pending.isNotEmpty()) {
                sb.appendLine()
                sb.appendLine("=== 今日未完成 (${pending.size}件) ===")
                pending.forEach { task ->
                    val time = task.dueDate?.format(formatter) ?: ""
                    sb.appendLine("⏳ $time ${task.title}")
                }
            }

            val tomorrow = today.plusDays(1)
            val tomorrowTasks = taskRepository.getTasksByDueDate(tomorrow.atStartOfDay()).first()
            if (tomorrowTasks.isNotEmpty()) {
                sb.appendLine()
                sb.appendLine("=== 明日待办 (${tomorrowTasks.size}件) ===")
                tomorrowTasks.forEach { task ->
                    val time = task.dueDate?.format(formatter) ?: ""
                    sb.appendLine("📋 $time ${task.title}")
                }
            }
        }

        return sb.toString()
    }

    private fun buildFallbackBriefing(type: BriefingType, taskData: String): String {
        return if (type == BriefingType.MORNING) {
            val todayCount = taskData.lines().count { it.startsWith("⏳") || it.startsWith("⏰") }
            val overdueCount = taskData.lines().count { it.startsWith("⚠️") }
            buildString {
                append("早安！今天有 $todayCount 件待办任务。")
                if (overdueCount > 0) append(" 另有 $overdueCount 件逾期任务需要关注。")
                append(" 加油！")
            }
        } else {
            val completedCount = taskData.lines().count { it.startsWith("✅") }
            val pendingCount = taskData.lines().count { it.startsWith("⏳") }
            buildString {
                append("辛苦了！今天完成了 $completedCount 件任务。")
                if (pendingCount > 0) append(" 还有 $pendingCount 件未完成，记得安排好时间。")
                append(" 晚安！")
            }
        }
    }
}

package com.nextthing.app.presentation.screens.taskdetail

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.*
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.selection.toggleable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.CalendarMonth
import androidx.compose.material.icons.outlined.Checklist
import androidx.compose.material.icons.outlined.History
import androidx.compose.material.icons.outlined.Schedule
import androidx.compose.material.icons.outlined.Timer
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.vector.ImageVector
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import com.nextthing.app.domain.service.ScheduleAdvice
import com.nextthing.app.domain.service.TimeEstimate
import com.nextthing.app.presentation.theme.*
import java.time.format.DateTimeFormatter

@OptIn(ExperimentalMaterial3Api::class)
@Composable
private fun TaskAiSheet(
    title: String, subtitle: String, icon: ImageVector, onDismiss: () -> Unit,
    action: String = "知道了", onAction: () -> Unit = onDismiss,
    enabled: Boolean = true, showCancel: Boolean = false,
    content: @Composable ColumnScope.() -> Unit
) {
    ModalBottomSheet(
        onDismissRequest = onDismiss,
        sheetState = rememberModalBottomSheetState(skipPartiallyExpanded = true),
        containerColor = BgCard,
        contentColor = TextPrimary,
        tonalElevation = 0.dp,
        shape = RoundedCornerShape(topStart = 24.dp, topEnd = 24.dp),
        dragHandle = {
            Box(Modifier.padding(top = 9.dp, bottom = 16.dp).size(34.dp, 4.dp)
                .background(Border, CircleShape))
        }
    ) {
        Row(Modifier.fillMaxWidth().padding(start = 20.dp, end = 20.dp, bottom = 16.dp),
            verticalAlignment = Alignment.CenterVertically, horizontalArrangement = Arrangement.spacedBy(12.dp)) {
            Box(Modifier.size(42.dp).background(Primary.copy(alpha = 0.09f), RoundedCornerShape(12.dp)),
                contentAlignment = Alignment.Center) { Icon(icon, null, tint = Primary, modifier = Modifier.size(23.dp)) }
            Column {
                Text(title, fontSize = 21.sp, fontWeight = FontWeight.SemiBold)
                if (subtitle.isNotBlank()) Text(subtitle, fontSize = 13.sp, lineHeight = 18.sp, color = TextSecondary)
            }
        }
        HorizontalDivider(color = Border)
        Column(Modifier.weight(1f, fill = false).fillMaxWidth().verticalScroll(rememberScrollState())
            .padding(horizontal = 20.dp), content = content)
        HorizontalDivider(color = Border)
        Row(Modifier.fillMaxWidth().padding(horizontal = 20.dp, vertical = 12.dp),
            horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            if (showCancel) Button(onDismiss, modifier = Modifier.weight(1f).heightIn(min = 48.dp),
                shape = RoundedCornerShape(11.dp), colors = ButtonDefaults.buttonColors(
                    containerColor = BgSecondary, contentColor = TextSecondary)) { Text("取消") }
            Button(onAction, enabled = enabled, modifier = Modifier.weight(if (showCancel) 1.8f else 1f).heightIn(min = 48.dp),
                shape = RoundedCornerShape(11.dp), colors = ButtonDefaults.buttonColors(
                    containerColor = Primary, contentColor = Color.White,
                    disabledContainerColor = BgSecondary, disabledContentColor = TextMuted)) {
                Text(action, fontWeight = FontWeight.SemiBold)
            }
        }
    }
}

@Composable
internal fun SubtaskSuggestionDialog(suggestions: List<String>, onAccept: (Set<Int>) -> Unit, onDismiss: () -> Unit) {
    var selected by remember(suggestions) { mutableStateOf(suggestions.indices.toSet()) }
    TaskAiSheet("AI 子任务建议", "勾选要添加到当前任务的步骤", Icons.Outlined.Checklist, onDismiss,
        action = if (selected.isEmpty()) "请选择子任务" else "添加 ${selected.size} 个子任务",
        onAction = { onAccept(selected) }, enabled = selected.isNotEmpty(), showCancel = true) {
        suggestions.forEachIndexed { index, title ->
            if (index > 0) HorizontalDivider(color = Border)
            Row(Modifier.fillMaxWidth().heightIn(min = 48.dp).toggleable(
                value = index in selected, role = Role.Checkbox,
                onValueChange = { checked -> selected = if (checked) selected + index else selected - index }
            ).padding(vertical = 12.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                Checkbox(index in selected, onCheckedChange = null,
                    modifier = Modifier.padding(top = 2.dp), colors = CheckboxDefaults.colors(checkedColor = Primary))
                Text(title, fontSize = 15.sp, lineHeight = 23.sp)
            }
        }
    }
}

@Composable
private fun SectionTitle(title: String) {
    Text(title, Modifier.padding(top = 16.dp, bottom = 8.dp), fontSize = 15.sp, fontWeight = FontWeight.SemiBold)
}

@Composable
internal fun TimeEstimateDialog(estimate: TimeEstimate, taskTitle: String, onDismiss: () -> Unit) {
    TaskAiSheet("AI 时间预估", taskTitle, Icons.Outlined.Timer, onDismiss) {
        Spacer(Modifier.height(16.dp))
        Column(Modifier.fillMaxWidth().background(Primary.copy(alpha = .08f), RoundedCornerShape(12.dp)).padding(16.dp)) {
            Text("预估耗时", fontSize = 13.sp, color = TextSecondary)
            Row(verticalAlignment = Alignment.Bottom, horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                Text(estimate.estimatedMinutes.toString(), fontSize = 44.sp, fontWeight = FontWeight.Bold, color = Primary)
                Text("分钟", Modifier.padding(bottom = 6.dp), fontSize = 15.sp, color = Primary)
            }
        }
        if (estimate.reasoning.isNotBlank()) {
            SectionTitle("预估依据")
            Text(estimate.reasoning, color = TextSecondary, fontSize = 14.sp, lineHeight = 22.sp)
        }
        if (estimate.similarTaskCount > 0) {
            Spacer(Modifier.height(16.dp))
            HorizontalDivider(color = Border)
            Row(Modifier.padding(top = 12.dp), horizontalArrangement = Arrangement.spacedBy(8.dp),
                verticalAlignment = Alignment.CenterVertically) {
                Icon(Icons.Outlined.History, null, Modifier.size(16.dp), tint = TextSecondary)
                Text("参考了 ${estimate.similarTaskCount} 个同类历史任务", color = TextSecondary, fontSize = 13.sp)
            }
            estimate.references.forEach { ref ->
                Row(Modifier.fillMaxWidth().padding(top = 8.dp), horizontalArrangement = Arrangement.spacedBy(12.dp)) {
                    Text(ref.title, Modifier.weight(1f), fontSize = 14.sp)
                    Text("约 ${ref.minutes} 分钟", fontSize = 14.sp, color = TextSecondary)
                }
            }
        }
        Spacer(Modifier.height(18.dp))
    }
}

private val agendaClock = DateTimeFormatter.ofPattern("HH:mm")

@Composable
internal fun ScheduleAdviceDialog(advice: ScheduleAdvice, onDismiss: () -> Unit) {
    val agenda = advice.todayPending
    val times = agenda.mapNotNull { it.dueDate?.format(agendaClock) }
    val subtitle = when {
        times.isEmpty() -> "今天"
        times.first() == times.last() -> "今天 · ${times.first()}"
        else -> "今天 · ${times.first()} 至 ${times.last()}"
    }
    TaskAiSheet("AI 日程建议", subtitle, Icons.Outlined.CalendarMonth, onDismiss) {
        Spacer(Modifier.height(16.dp))
        Row(Modifier.fillMaxWidth().background(Primary.copy(alpha = .08f), RoundedCornerShape(12.dp))
            .padding(horizontal = 14.dp, vertical = 11.dp), horizontalArrangement = Arrangement.spacedBy(18.dp),
            verticalAlignment = Alignment.CenterVertically) {
            Text("今日待办 ${agenda.size} 项", fontSize = 14.sp, color = TextPrimary)
            Box(Modifier.size(1.dp, 16.dp).background(Primary.copy(alpha = .2f)))
            Text("逾期 ${advice.overdueCount} 项", fontSize = 14.sp, color = TextPrimary)
        }
        if (agenda.isNotEmpty()) {
            SectionTitle("今日安排")
            agenda.forEachIndexed { index, task ->
                Row(Modifier.fillMaxWidth().height(IntrinsicSize.Min), horizontalArrangement = Arrangement.spacedBy(9.dp)) {
                    Text(task.dueDate?.format(agendaClock) ?: "待定", Modifier.width(47.dp), fontSize = 13.sp, color = TextSecondary)
                    Box(Modifier.width(8.dp).fillMaxHeight(), contentAlignment = Alignment.TopCenter) {
                        if (index < agenda.lastIndex) Box(Modifier.padding(top = 8.dp).width(1.dp).fillMaxHeight().background(Border))
                        Box(Modifier.padding(top = 6.dp).size(7.dp).background(Primary, CircleShape))
                    }
                    Text(task.title, Modifier.weight(1f).padding(bottom = 10.dp), fontSize = 14.sp, lineHeight = 21.sp)
                }
            }
        }
        if (advice.summary.isNotBlank()) {
            Spacer(Modifier.height(8.dp))
            Row(Modifier.fillMaxWidth().background(BgPrimary, RoundedCornerShape(8.dp)).padding(10.dp),
                horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                Icon(Icons.Outlined.Schedule, null, Modifier.padding(top = 2.dp).size(16.dp), tint = Primary)
                Text(advice.summary, color = TextSecondary, fontSize = 13.sp, lineHeight = 20.sp)
            }
        }
        if (advice.suggestions.isNotEmpty()) {
            SectionTitle("调整建议")
            advice.suggestions.forEachIndexed { index, text ->
                Row(Modifier.fillMaxWidth().padding(bottom = 6.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
                    Text((index + 1).toString(), color = Primary, fontWeight = FontWeight.SemiBold, fontSize = 14.sp)
                    Text(text, fontSize = 14.sp, lineHeight = 22.sp)
                }
            }
        }
        Spacer(Modifier.height(16.dp))
    }
}

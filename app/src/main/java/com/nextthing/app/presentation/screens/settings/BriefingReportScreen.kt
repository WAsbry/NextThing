package com.nextthing.app.presentation.screens.settings

import androidx.compose.foundation.BorderStroke
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.HorizontalDivider
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import com.nextthing.app.data.local.BriefingReport
import com.nextthing.app.data.local.BriefingReportStore
import com.nextthing.app.data.local.reportTitle
import com.nextthing.app.presentation.screens.aichat.ChatMarkdown
import com.nextthing.app.presentation.theme.BgCard
import com.nextthing.app.presentation.theme.BgSecondary
import com.nextthing.app.presentation.theme.Border
import com.nextthing.app.presentation.theme.TextPrimary
import com.nextthing.app.presentation.theme.TextSecondary
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import timber.log.Timber
import java.time.Instant
import java.time.ZoneId
import java.time.format.DateTimeFormatter

@Composable
internal fun BriefingReportScreen(reportId: String, onBackPressed: () -> Unit) {
    val filesDir = LocalContext.current.filesDir
    val loaded by produceState<Result<BriefingReport?>?>(null, reportId) {
        value = withContext(Dispatchers.IO) {
            runCatching { BriefingReportStore(filesDir).read(reportId) }
                .onFailure { Timber.w(it, "读取本地简报失败") }
        }
    }
    val report = loaded?.getOrNull()
    MineSubPageScaffold(report?.type?.reportTitle ?: "简报详情", onBackPressed) {
        item {
            Surface(
                modifier = Modifier.fillMaxWidth(),
                shape = RoundedCornerShape(8.dp),
                border = BorderStroke(1.dp, Border),
                color = BgCard
            ) {
                Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(12.dp)) {
                    if (report == null) {
                        Text(if (loaded == null) "正在读取简报…" else "这份简报无法读取，可返回重新生成。", color = TextSecondary)
                    } else {
                        val generatedAt = Instant.ofEpochMilli(report.createdAt).atZone(ZoneId.systemDefault())
                        Text(
                            generatedAt.format(DateTimeFormatter.ofPattern("yyyy年M月d日 HH:mm 生成")),
                            style = MaterialTheme.typography.bodySmall,
                            color = TextSecondary
                        )
                        HorizontalDivider(color = Border)
                        ChatMarkdown(report.markdown, textColor = TextPrimary, secondaryColor = TextSecondary, codeBackground = BgSecondary)
                    }
                }
            }
        }
    }
}

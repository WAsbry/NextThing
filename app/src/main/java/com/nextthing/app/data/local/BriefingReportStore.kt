package com.nextthing.app.data.local

import com.google.gson.Gson
import com.google.gson.annotations.SerializedName
import com.nextthing.app.domain.service.AIBriefingGenerator.BriefingType
import java.io.File
import java.io.IOException
import java.util.UUID

data class BriefingReport(
    @SerializedName("type") val type: BriefingType,
    @SerializedName("createdAt") val createdAt: Long,
    @SerializedName("markdown") val markdown: String
)

val BriefingType.reportTitle: String
    get() = if (this == BriefingType.MORNING) "智能早报" else "智能晚报"

class BriefingReportStore(filesDir: File) {
    private val directory = File(filesDir, "briefing_reports")
    private val gson = Gson()

    fun save(report: BriefingReport): String {
        if (!directory.isDirectory && !directory.mkdirs() && !directory.isDirectory) {
            throw IOException("无法创建简报目录")
        }
        val id = UUID.randomUUID().toString()
        val draft = File.createTempFile("report-", ".tmp", directory)
        try {
            draft.bufferedWriter().use { gson.toJson(report, it) }
            if (!draft.renameTo(File(directory, "$id.json"))) throw IOException("简报保存失败")
        } finally {
            draft.delete()
        }
        return id
    }

    fun read(id: String): BriefingReport? {
        if (!isReportId(id)) return null
        val file = File(directory, "$id.json")
        if (!file.isFile) return null
        return file.bufferedReader().use { gson.fromJson(it, BriefingReport::class.java) }
    }

    companion object {
        fun isReportId(id: String): Boolean =
            id.length == 36 && runCatching { UUID.fromString(id).toString() == id }.getOrDefault(false)
    }
}

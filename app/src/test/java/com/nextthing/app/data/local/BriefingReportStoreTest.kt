package com.nextthing.app.data.local

import com.nextthing.app.domain.service.AIBriefingGenerator.BriefingType
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNotEquals
import org.junit.Assert.assertNull
import org.junit.Rule
import org.junit.Test
import org.junit.rules.TemporaryFolder
import java.util.UUID

class BriefingReportStoreTest {
    @get:Rule val folder = TemporaryFolder()

    @Test fun eachNotificationCanReopenItsOriginalReportAfterRestart() {
        val store = BriefingReportStore(folder.root)
        val morning = BriefingReport(BriefingType.MORNING, 1000, "## 今日安排\n- **提交测试**\n".repeat(1000))
        val evening = BriefingReport(BriefingType.EVENING, 2000, "今天完成三件任务。")
        val morningId = store.save(morning)
        val eveningId = store.save(evening)
        val nextMorning = store.save(morning.copy(createdAt = 3000, markdown = "新早报"))

        val reopened = BriefingReportStore(folder.root)
        assertNotEquals(morningId, nextMorning)
        assertEquals(morning, reopened.read(morningId))
        assertEquals(evening, reopened.read(eveningId))
        assertEquals("新早报", reopened.read(nextMorning)?.markdown)
    }

    @Test fun missingAndMalformedReportIdsAreHandled() {
        val store = BriefingReportStore(folder.root)
        assertNull(store.read(UUID.randomUUID().toString()))
        assertNull(store.read("../other"))
    }
}

package com.deadshot.ai

import androidx.work.Data
import com.deadshot.ai.core.workflow.BackgroundScheduleTiming
import com.deadshot.ai.core.workflow.CreatorWorkflowWorker
import java.time.DayOfWeek
import java.time.LocalDateTime
import java.time.ZoneId
import java.util.TimeZone
import java.util.concurrent.TimeUnit
import org.junit.After
import org.junit.Assert.assertEquals
import org.junit.Assert.assertThrows
import org.junit.Before
import org.junit.Test

class BackgroundScheduleTimingTest {
    private lateinit var originalTimeZone: TimeZone

    @Before
    fun useUtcForDeterministicScheduleTests() {
        originalTimeZone = TimeZone.getDefault()
        TimeZone.setDefault(TimeZone.getTimeZone("UTC"))
    }

    @After
    fun restoreTimeZone() {
        TimeZone.setDefault(originalTimeZone)
    }

    @Test
    fun dailyScheduleUsesNextFutureLocalTime() {
        val now = epoch("2026-12-24T08:00:00")
        assertEquals(
            TimeUnit.HOURS.toMillis(1),
            BackgroundScheduleTiming.dailyDelayMillis(now, 9, 0)
        )
    }

    @Test
    fun dailyScheduleMovesToTomorrowWhenTodayTimeHasPassed() {
        val now = epoch("2026-12-24T10:00:00")
        assertEquals(
            TimeUnit.HOURS.toMillis(23),
            BackgroundScheduleTiming.dailyDelayMillis(now, 9, 0)
        )
    }

    @Test
    fun weeklyScheduleCanTargetLaterToday() {
        val now = epoch("2026-12-21T08:00:00") // Monday
        assertEquals(
            TimeUnit.HOURS.toMillis(1),
            BackgroundScheduleTiming.weeklyDelayMillis(now, DayOfWeek.MONDAY, 9, 0)
        )
    }

    @Test
    fun weeklyScheduleMovesToNextWeekWhenTargetDayTimeHasPassed() {
        val now = epoch("2026-12-21T10:00:00") // Monday
        assertEquals(
            TimeUnit.DAYS.toMillis(6) + TimeUnit.HOURS.toMillis(23),
            BackgroundScheduleTiming.weeklyDelayMillis(now, DayOfWeek.MONDAY, 9, 0)
        )
    }

    @Test
    fun dailyAndWeeklyTimesRejectInvalidValues() {
        val now = epoch("2026-12-24T08:00:00")
        assertThrows(IllegalArgumentException::class.java) {
            BackgroundScheduleTiming.dailyDelayMillis(now, 24, 0)
        }
        assertThrows(IllegalArgumentException::class.java) {
            BackgroundScheduleTiming.weeklyDelayMillis(now, DayOfWeek.FRIDAY, 9, 60)
        }
    }

    @Test
    fun workInputContainsOnlyProjectIdAndRecurringFlag() {
        val data: Data = CreatorWorkflowWorker.input("project-demo", recurring = true)
        assertEquals(setOf("project_id", "recurring"), data.keyValueMap.keys)
        assertEquals("project-demo", data.getString("project_id"))
        assertEquals(true, data.getBoolean("recurring", false))
    }

    private fun epoch(value: String): Long =
        LocalDateTime.parse(value).atZone(ZoneId.systemDefault()).toInstant().toEpochMilli()
}

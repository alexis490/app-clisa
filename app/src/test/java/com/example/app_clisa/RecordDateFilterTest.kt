package com.example.app_clisa

import com.example.app_clisa.ui.records.RecordDateFilter
import com.example.app_clisa.ui.records.RecordPeriod
import org.junit.Assert.assertEquals
import org.junit.Assert.assertNull
import org.junit.Test
import java.time.LocalDate

class RecordDateFilterTest {
    private val today = LocalDate.of(2026, 11, 30)

    @Test fun presetsProduceInclusiveLimaCalendarDates() {
        assertNull(RecordDateFilter(RecordPeriod.ALL).bounds(today))
        assertEquals(today to today, RecordDateFilter(RecordPeriod.TODAY).bounds(today))
        assertEquals(today.minusDays(6) to today, RecordDateFilter(RecordPeriod.LAST_7).bounds(today))
        assertEquals(today.minusDays(29) to today, RecordDateFilter(RecordPeriod.LAST_30).bounds(today))
        assertEquals(LocalDate.of(2026, 11, 1) to today, RecordDateFilter(RecordPeriod.THIS_MONTH).bounds(today))
        assertEquals(LocalDate.of(2026, 10, 1) to LocalDate.of(2026, 10, 31),
            RecordDateFilter(RecordPeriod.PREVIOUS_MONTH).bounds(today))
    }

    @Test fun customPeriodRequiresOrderedEndpoints() {
        val start = LocalDate.of(2026, 10, 2)
        val end = start.plusDays(365)
        assertEquals(start to end, RecordDateFilter(RecordPeriod.CUSTOM, start, end).bounds(today))
        assertNull(RecordDateFilter(RecordPeriod.CUSTOM, start, null).bounds(today))
        assertNull(RecordDateFilter(RecordPeriod.CUSTOM, end, start).bounds(today))
    }
}

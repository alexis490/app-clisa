package com.example.app_clisa

import androidx.compose.foundation.layout.*
import androidx.compose.material3.*
import androidx.compose.runtime.*
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import androidx.test.ext.junit.runners.AndroidJUnit4
import com.example.app_clisa.ui.records.*
import org.junit.Assert.assertEquals
import org.junit.Rule
import org.junit.Test
import org.junit.runner.RunWith
import java.time.LocalDate

@RunWith(AndroidJUnit4::class)
class RecordFilterDialogsUiTest {
    @get:Rule val ui = createComposeRule()

    @Composable private fun Frame(content: @Composable () -> Unit) {
        MaterialTheme(colorScheme = darkColorScheme(primary = Color(0xFF0061FF), onSurface = Color(0xFFF1F5FF))) {
            Surface(Modifier.fillMaxSize(), color = Color(0xFF020E21), content = content)
        }
    }

    @Test fun dateCancelDiscardsPendingChoiceAndApplyCommitsIt() {
        var applied by mutableStateOf(RecordDateFilter(RecordPeriod.TODAY))
        var open by mutableStateOf(true)
        ui.setContent { Frame { if (open) RecordDateFilterDialog(applied, { open = false }) { applied = it; open = false } } }
        ui.onNodeWithText("Últimos 7 días").performScrollTo().performClick()
        ui.onNodeWithText("Cancelar").performScrollTo().performClick()
        ui.runOnIdle { assertEquals(RecordPeriod.TODAY, applied.period) }

        ui.runOnIdle { open = true }
        ui.onNodeWithText("Últimos 30 días").performScrollTo().performClick()
        ui.onNodeWithText("Aplicar").performScrollTo().performClick()
        ui.runOnIdle { assertEquals(RecordPeriod.LAST_30, applied.period) }
    }

    @Test fun customCalendarAppliesRangeAndReceptorListScrolls() {
        var appliedDate by mutableStateOf(RecordDateFilter(RecordPeriod.CUSTOM,
            LocalDate.of(2026, 11, 1), LocalDate.of(2026, 11, 10)))
        var dateOpen by mutableStateOf(true)
        var receiverOpen by mutableStateOf(false)
        var appliedReceiver by mutableStateOf("")
        ui.setContent { Frame {
            if (dateOpen) RecordDateFilterDialog(appliedDate, { dateOpen = false }) { appliedDate = it; dateOpen = false }
            if (receiverOpen) RecordReceiverFilterDialog(appliedReceiver, (1..80).map { "Receptor $it" },
                { receiverOpen = false }) { appliedReceiver = it; receiverOpen = false }
        } }
        ui.onNodeWithText("Personalizado").performScrollTo().performClick()
        ui.onNodeWithContentDescription("5 de noviembre de 2026").performClick()
        ui.onNodeWithText("05/11/2026").assertExists()
        ui.onNodeWithContentDescription("10 de noviembre de 2026").performClick()
        ui.onNodeWithText("10/11/2026").assertExists()
        ui.onNodeWithText("Aplicar").performScrollTo().performClick()
        ui.runOnIdle {
            assertEquals(LocalDate.of(2026, 11, 5), appliedDate.start)
            assertEquals(LocalDate.of(2026, 11, 10), appliedDate.end)
            receiverOpen = true
        }
        ui.waitForIdle()
        ui.onNodeWithTag("receiver-options").performScrollToIndex(80)
        ui.onNodeWithText("Receptor 80").performClick()
        ui.onNodeWithText("Aplicar").performClick()
        ui.runOnIdle { assertEquals("Receptor 80", appliedReceiver) }
    }
}

package dev.ohmydevops.signalmonitor

import androidx.compose.foundation.layout.Column
import androidx.compose.material3.Text
import androidx.compose.ui.test.*
import androidx.compose.ui.test.junit4.createComposeRule
import org.junit.Rule
import org.junit.Test
import org.junit.Assert.assertEquals

class NumberTest {
    @get:Rule val ui=createComposeRule()
    @Test fun toggleDoesNotMoveOtherRows() {
        ui.setContent { Column {
            NumberRow(1) { "+15550100" }
            Text("Next row")
        } }
        fun position()=ui.onNodeWithText("Next row").fetchSemanticsNode().boundsInRoot.top
        val y=position()
        ui.onNodeWithText("Show").performClick()
        ui.waitUntil(3000) { ui.onAllNodesWithText("+15550100").fetchSemanticsNodes().isNotEmpty() }
        assertEquals(y,position(),0f)
        ui.onNodeWithText("Hide").performClick()
        ui.onNodeWithText("+15550100").assertDoesNotExist()
        assertEquals(y,position(),0f)
    }
}

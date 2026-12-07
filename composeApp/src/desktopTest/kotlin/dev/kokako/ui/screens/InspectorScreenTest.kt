package dev.kokako.ui.screens

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.onAllNodesWithText
import androidx.compose.ui.test.onFirst
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.runComposeUiTest
import dev.kokako.filter.QuickFlowFilter
import dev.kokako.model.FlowRecord
import dev.kokako.model.FlowRequest
import dev.kokako.model.FlowResponse
import dev.kokako.model.FlowSource
import dev.kokako.ui.state.InspectorDetailTab
import dev.kokako.ui.state.KokakoUiState
import dev.kokako.ui.theme.KokakoTheme
import kotlin.test.Test
import kotlin.test.assertEquals
import kotlin.test.assertTrue

@OptIn(ExperimentalTestApi::class)
class InspectorScreenTest {
    @Test
    fun emptyInspectorRendersEmptyStates() =
        runComposeUiTest {
            val state = KokakoUiState()
            val actions = FakeKokakoActions()

            setContent {
                KokakoTheme {
                    InspectorScreen(state = state, actions = actions)
                }
            }

            onNodeWithText("Waiting for HTTP / HTTPS Traffic").assertIsDisplayed()
            onNodeWithText("Select a Flow to Inspect").assertIsDisplayed()
        }

    @Test
    fun inspectorRendersFlowsAndHandlesSelectionFilteringTabsAndActions() =
        runComposeUiTest {
            val mockFlow =
                FlowRecord(
                    id = "f-mock",
                    size = 24,
                    durationSeconds = 0.015,
                    source = FlowSource.MOCK,
                    mockGroupName = "Orders",
                    request =
                        FlowRequest(
                            url = "https://api.example.com/v1/orders",
                            scheme = "https",
                            host = "api.example.com",
                            path = "/v1/orders",
                            method = "GET",
                            headers = mapOf("Accept" to "application/json"),
                        ),
                    response =
                        FlowResponse(
                            code = 200,
                            reason = "OK",
                            headers = mapOf("Content-Type" to "application/json"),
                            data = """{"orderId":101}""",
                        ),
                )
            val proxyFlow =
                FlowRecord(
                    id = "f-proxy",
                    size = 18,
                    durationSeconds = 0.042,
                    source = FlowSource.PROXY,
                    request =
                        FlowRequest(
                            url = "https://api.example.com/v1/users",
                            scheme = "https",
                            host = "api.example.com",
                            path = "/v1/users",
                            method = "POST",
                        ),
                    response =
                        FlowResponse(
                            code = 201,
                            reason = "Created",
                            headers = mapOf("Content-Type" to "application/json"),
                            data = """{"created":true}""",
                        ),
                )

            var uiState by mutableStateOf(KokakoUiState(flows = listOf(mockFlow, proxyFlow)))
            val selectedIds = mutableListOf<String?>()
            val appliedFilters = mutableListOf<QuickFlowFilter>()
            val selectedTabs = mutableListOf<InspectorDetailTab>()
            val replayedIds = mutableListOf<String>()
            var clearedCount = 0

            val actions =
                object : FakeKokakoActions() {
                    override fun selectFlow(id: String?) {
                        selectedIds += id
                        uiState = uiState.copy(selectedFlowId = id)
                    }

                    override fun setQuickFlowFilter(filter: QuickFlowFilter) {
                        appliedFilters += filter
                        uiState = uiState.copy(quickFlowFilter = filter)
                    }

                    override fun setInspectorDetailTab(tab: InspectorDetailTab) {
                        selectedTabs += tab
                        uiState = uiState.copy(inspectorDetailTab = tab)
                    }

                    override fun replayFlow(id: String) {
                        replayedIds += id
                    }

                    override fun clearFlows() {
                        clearedCount++
                        uiState = uiState.copy(flows = emptyList(), selectedFlowId = null)
                    }
                }

            setContent {
                KokakoTheme {
                    InspectorScreen(state = uiState, actions = actions)
                }
            }

            onNodeWithText("/v1/orders", substring = true).assertIsDisplayed()
            onNodeWithText("/v1/users", substring = true).assertIsDisplayed()
            onNodeWithText("Select a Flow to Inspect").assertIsDisplayed()

            onNodeWithText("/v1/orders", substring = true).performClick()
            waitForIdle()
            assertEquals(listOf<String?>("f-mock"), selectedIds)
            onNodeWithText("Replay").assertIsDisplayed()
            onNodeWithText("Mock: Orders").assertIsDisplayed()

            onNodeWithText("Mocked").performClick()
            waitForIdle()
            assertEquals(listOf(QuickFlowFilter.MOCK), appliedFilters)
            onAllNodesWithText("/v1/orders", substring = true).onFirst().assertIsDisplayed()
            assertTrue(onAllNodesWithText("/v1/users", substring = true).fetchSemanticsNodes().isEmpty())

            onNodeWithText("Request").performClick()
            waitForIdle()
            assertEquals(listOf(InspectorDetailTab.REQ_HEADERS), selectedTabs)

            onNodeWithText("Replay").performClick()
            waitForIdle()
            assertEquals(listOf("f-mock"), replayedIds)

            onNodeWithText("Clear").performClick()
            waitForIdle()
            assertEquals(1, clearedCount)
            onNodeWithText("Waiting for HTTP / HTTPS Traffic").assertIsDisplayed()
        }
}

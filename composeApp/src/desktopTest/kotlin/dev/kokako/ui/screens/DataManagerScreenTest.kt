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
import dev.kokako.model.MockDataItem
import dev.kokako.model.MockLabel
import dev.kokako.model.MockNode
import dev.kokako.model.MockRequestSpec
import dev.kokako.model.MockResponseSpec
import dev.kokako.model.StatusSnapshot
import dev.kokako.ui.state.DataDetailTab
import dev.kokako.ui.state.KokakoUiState
import dev.kokako.ui.theme.KokakoTheme
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import kotlin.test.Test
import kotlin.test.assertEquals

@OptIn(ExperimentalTestApi::class)
class DataManagerScreenTest {
    private fun sampleTree(): Pair<MockNode, MockDataItem> {
        val cartItem =
            MockDataItem(
                id = "data-cart",
                name = "GET /api/v1/cart",
                rule = buildJsonObject { put("request.url", JsonPrimitive("/api/v1/cart")) },
                request = MockRequestSpec(url = "https://api.example.com/api/v1/cart", method = "GET"),
                response = MockResponseSpec(code = 200, data = """{"items":[]}"""),
            )
        val cartNode =
            MockNode(
                id = cartItem.id,
                name = cartItem.name,
                type = "data",
                parentId = "grp-checkout",
            )
        val checkoutGroup =
            MockNode(
                id = "grp-checkout",
                name = "Checkout Mocks",
                type = "group",
                parentId = "root",
                labels = listOf(MockLabel("Smoke", "#F59E0B")),
                children = listOf(cartNode),
            )
        val root =
            MockNode(
                id = "root",
                name = "$",
                type = "group",
                children = listOf(checkoutGroup),
            )
        return root to cartItem
    }

    @Test
    fun treeRendersAndSupportsGroupActivationConflictCheckAndCreation() =
        runComposeUiTest {
            val (root, _) = sampleTree()
            var uiState by mutableStateOf(
                KokakoUiState(
                    mockRoot = root,
                    selectedNodeId = "grp-checkout",
                    expandedGroupIds = setOf("root", "grp-checkout"),
                    labels = listOf(MockLabel("Smoke", "#F59E0B")),
                ),
            )
            val activatedIds = mutableListOf<String>()
            val conflictChecks = mutableListOf<String>()
            val createdGroups = mutableListOf<Pair<String, String>>()

            val actions =
                object : FakeKokakoActions() {
                    override fun activateGroup(id: String) {
                        activatedIds += id
                        uiState = uiState.copy(status = uiState.status.copy(activatedGroupId = id))
                    }

                    override fun setDataDetailTab(tab: DataDetailTab) {
                        uiState = uiState.copy(dataDetailTab = tab)
                    }

                    override fun runConflictCheck(groupId: String) {
                        conflictChecks += groupId
                    }

                    override fun createGroup(
                        parentId: String,
                        name: String,
                    ) {
                        createdGroups += parentId to name
                    }
                }

            setContent {
                KokakoTheme {
                    DataManagerScreen(state = uiState, actions = actions)
                }
            }

            onNodeWithText("Mock Root ($)").assertIsDisplayed()
            onAllNodesWithText("Checkout Mocks", useUnmergedTree = true).onFirst().assertIsDisplayed()
            onNodeWithText("GET /api/v1/cart").assertIsDisplayed()

            onNodeWithText("Activate").performClick()
            waitForIdle()
            assertEquals(listOf("grp-checkout"), activatedIds)
            onNodeWithText("Deactivate").assertIsDisplayed()

            onNodeWithText("Conflict Check").performClick()
            waitForIdle()
            onNodeWithText("Run Conflict Check").performClick()
            waitForIdle()
            assertEquals(listOf("grp-checkout"), conflictChecks)

            onNodeWithText("Group").performClick()
            waitForIdle()
            onNodeWithText("Create").assertIsDisplayed()
            onNodeWithText("Cancel").assertIsDisplayed()
            onNodeWithText("Create").performClick()
            waitForIdle()
            assertEquals(listOf("grp-checkout" to "New Mock Group"), createdGroups)
        }

    @Test
    fun mockItemEditorRendersTabsAndSavesChanges() =
        runComposeUiTest {
            val (root, cartItem) = sampleTree()
            var uiState by mutableStateOf(
                KokakoUiState(
                    mockRoot = root,
                    selectedNodeId = cartItem.id,
                    selectedMockData = cartItem,
                    expandedGroupIds = setOf("root", "grp-checkout"),
                    status = StatusSnapshot(),
                ),
            )
            val savedItems = mutableListOf<MockDataItem>()

            val actions =
                object : FakeKokakoActions() {
                    override fun setDataDetailTab(tab: DataDetailTab) {
                        uiState = uiState.copy(dataDetailTab = tab)
                    }

                    override fun saveMockDataItem(item: MockDataItem) {
                        savedItems += item
                    }
                }

            setContent {
                KokakoTheme {
                    DataManagerScreen(state = uiState, actions = actions)
                }
            }

            onNodeWithText("Match Rule").assertIsDisplayed()
            onNodeWithText("Request").assertIsDisplayed()
            onNodeWithText("Response").assertIsDisplayed()

            onNodeWithText("Save Changes").performClick()
            waitForIdle()
            assertEquals(1, savedItems.size)
            assertEquals("data-cart", savedItems.first().id)

            onNodeWithText("Match Rule").performClick()
            waitForIdle()
            onNodeWithText("Mock Item Name").assertIsDisplayed()
        }
}

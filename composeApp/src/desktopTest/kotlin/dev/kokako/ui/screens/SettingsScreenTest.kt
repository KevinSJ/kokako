package dev.kokako.ui.screens

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.test.ExperimentalTestApi
import androidx.compose.ui.test.assertIsDisplayed
import androidx.compose.ui.test.onNodeWithText
import androidx.compose.ui.test.performClick
import androidx.compose.ui.test.runComposeUiTest
import dev.kokako.filter.HostExclusionMatcher
import dev.kokako.model.HostExclusionRule
import dev.kokako.model.KokakoConfig
import dev.kokako.ui.state.KokakoUiState
import dev.kokako.ui.state.SettingsCategory
import dev.kokako.ui.theme.KokakoTheme
import kotlin.test.Test
import kotlin.test.assertEquals

@OptIn(ExperimentalTestApi::class)
class SettingsScreenTest {
    @Test
    fun settingsNavigatesCategoriesAndHandlesProxyAndExclusionActions() =
        runComposeUiTest {
            var uiState by mutableStateOf(
                KokakoUiState(
                    activeSettingsCategory = SettingsCategory.PROXY,
                    config =
                        KokakoConfig(
                            proxyPort = 4272,
                            mockPort = 9090,
                            excludeHosts = listOf(HostExclusionRule("ex-1", "*.apple.com", true, "Apple services")),
                        ),
                ),
            )
            val restartedPorts = mutableListOf<Pair<Int, Int>>()
            val selectedCategories = mutableListOf<SettingsCategory>()
            val presetCalls = mutableListOf<List<HostExclusionRule>>()

            val actions =
                object : FakeKokakoActions() {
                    override fun restartServers(
                        proxyPort: Int,
                        mockPort: Int,
                    ) {
                        restartedPorts += proxyPort to mockPort
                    }

                    override fun selectSettingsCategory(category: SettingsCategory) {
                        selectedCategories += category
                        uiState = uiState.copy(activeSettingsCategory = category)
                    }

                    override fun addExcludePresets(rules: List<HostExclusionRule>) {
                        presetCalls += rules
                    }
                }

            setContent {
                KokakoTheme {
                    SettingsScreen(state = uiState, actions = actions)
                }
            }

            onNodeWithText("Proxy & Network Configuration").assertIsDisplayed()
            onNodeWithText("Apply Ports & Restart Servers").performClick()
            waitForIdle()
            assertEquals(listOf(4272 to 9090), restartedPorts)

            onNodeWithText("Host Exclusion").performClick()
            waitForIdle()
            assertEquals(listOf(SettingsCategory.EXCLUSIONS), selectedCategories)
            onNodeWithText("Host Exclusion Rules (Raw TCP Passthrough)").assertIsDisplayed()
            onNodeWithText("*.apple.com").assertIsDisplayed()

            onNodeWithText("+ Apple Services").performClick()
            waitForIdle()
            assertEquals(listOf(HostExclusionMatcher.PRESET_APPLE), presetCalls)
        }

    @Test
    fun appearanceSettingsUpdatesFontSize() =
        runComposeUiTest {
            var uiState by mutableStateOf(
                KokakoUiState(
                    activeSettingsCategory = SettingsCategory.APPEARANCE,
                    config = KokakoConfig(fontSizeSp = 12),
                ),
            )
            val fontSizes = mutableListOf<Int>()

            val actions =
                object : FakeKokakoActions() {
                    override fun setFontSizeSp(sizeSp: Int) {
                        fontSizes += sizeSp
                        uiState = uiState.copy(config = uiState.config.copy(fontSizeSp = sizeSp))
                    }
                }

            setContent {
                KokakoTheme {
                    SettingsScreen(state = uiState, actions = actions)
                }
            }

            onNodeWithText("Appearance & Desktop Integration").assertIsDisplayed()
            onNodeWithText("Font Size").assertIsDisplayed()
            onNodeWithText("14sp").performClick()
            waitForIdle()
            assertEquals(listOf(14), fontSizes)
            onNodeWithText("14 sp").assertIsDisplayed()
        }
}

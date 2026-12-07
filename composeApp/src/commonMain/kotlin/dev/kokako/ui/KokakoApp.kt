package dev.kokako.ui

import androidx.compose.foundation.background
import androidx.compose.foundation.border
import androidx.compose.foundation.isSystemInDarkTheme
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.platform.LocalDensity
import androidx.compose.ui.text.font.FontWeight
import androidx.compose.ui.unit.Density
import androidx.compose.ui.unit.dp
import androidx.compose.ui.unit.sp
import dev.kokako.model.ShortcutAction
import dev.kokako.model.ThemeMode
import dev.kokako.ui.components.BottomStatusBar
import dev.kokako.ui.components.ExcludeHostQuickDialog
import dev.kokako.ui.components.KokakoNavigationRail
import dev.kokako.ui.components.NoticeCenterDrawer
import dev.kokako.ui.components.QrConnectDialog
import dev.kokako.ui.components.ShortcutsOverlayDialog
import dev.kokako.ui.components.TempMockDrawer
import dev.kokako.ui.components.TopCommandBar
import dev.kokako.ui.screens.DataManagerScreen
import dev.kokako.ui.screens.EventInspectorScreen
import dev.kokako.ui.screens.ExtensionsScreen
import dev.kokako.ui.screens.InspectorScreen
import dev.kokako.ui.screens.PluginsScreen
import dev.kokako.ui.screens.SettingsScreen
import dev.kokako.ui.screens.WelcomeScreen
import dev.kokako.ui.state.KokakoActions
import dev.kokako.ui.state.KokakoUiState
import dev.kokako.ui.state.NavSection
import dev.kokako.ui.theme.KokakoTheme
import kotlinx.coroutines.delay

@Composable
fun KokakoApp(
    state: KokakoUiState,
    actions: KokakoActions,
    appIcon: ImageBitmap? = null,
) {
    val systemDark = isSystemInDarkTheme()
    val useDark =
        when (state.config.themeMode) {
            ThemeMode.DARK -> true
            ThemeMode.LIGHT -> false
            ThemeMode.SYSTEM -> systemDark
        }

    LaunchedEffect(state.statusToast) {
        if (state.statusToast != null) {
            delay(2800)
            actions.dismissToast()
        }
    }

    val baseDensity = LocalDensity.current
    val zoomScale = state.config.uiZoomPercent.coerceIn(70, 180) / 100f
    val fontScale = state.config.fontSizeSp.coerceIn(10, 20) / 12f
    val scaledDensity =
        Density(
            density = baseDensity.density * zoomScale,
            fontScale = baseDensity.fontScale * fontScale,
        )

    CompositionLocalProvider(LocalDensity provides scaledDensity) {
        KokakoTheme(darkTheme = useDark) {
            val c = KokakoTheme.colors
            Box(modifier = Modifier.fillMaxSize().background(c.background)) {
                Column(modifier = Modifier.fillMaxSize()) {
                    TopCommandBar(state = state, actions = actions, appIcon = appIcon)
                    Box(Modifier.fillMaxWidth().height(1.dp).background(c.border))

                    Box(modifier = Modifier.fillMaxWidth().weight(1f)) {
                        Row(modifier = Modifier.fillMaxSize()) {
                            KokakoNavigationRail(
                                activeSection = state.activeSection,
                                iconOnly = state.config.compactNavigationRail,
                                onSelect = { actions.selectSection(it) },
                                onToggleIconOnly = { actions.toggleNavigationRailMode() },
                                shortcutHintFor = { section ->
                                    if (!state.config.keyboardShortcutsEnabled) {
                                        null
                                    } else {
                                        val shortcutAction =
                                            when (section) {
                                                NavSection.WELCOME -> ShortcutAction.OPEN_WELCOME
                                                NavSection.INSPECTOR -> ShortcutAction.OPEN_INSPECTOR
                                                NavSection.DATA_MANAGER -> ShortcutAction.OPEN_DATA_MANAGER
                                                NavSection.EXTENSIONS -> ShortcutAction.OPEN_EXTENSIONS
                                                NavSection.EVENTS -> ShortcutAction.OPEN_EVENTS
                                                NavSection.PLUGINS -> ShortcutAction.OPEN_PLUGINS
                                                NavSection.SETTINGS -> ShortcutAction.OPEN_SETTINGS
                                            }
                                        state.shortcutFor(shortcutAction).takeIf { it.isBound }?.formatDisplay(state.isMacOs)
                                    }
                                },
                            )
                            Box(Modifier.width(1.dp).fillMaxHeight().background(c.border))

                            Box(modifier = Modifier.weight(1f).fillMaxHeight()) {
                                when (state.activeSection) {
                                    NavSection.WELCOME -> WelcomeScreen(state, actions, appIcon)
                                    NavSection.INSPECTOR -> InspectorScreen(state, actions)
                                    NavSection.DATA_MANAGER -> DataManagerScreen(state, actions)
                                    NavSection.EXTENSIONS -> ExtensionsScreen(state, actions)
                                    NavSection.EVENTS -> EventInspectorScreen(state, actions)
                                    NavSection.PLUGINS -> PluginsScreen(state, actions)
                                    NavSection.SETTINGS -> SettingsScreen(state, actions)
                                }
                            }
                        }

                        // Right Slide-over Drawers
                        if (state.showTempMockDrawer) {
                            Box(modifier = Modifier.align(Alignment.CenterEnd)) {
                                TempMockDrawer(state, actions)
                            }
                        }
                        if (state.showNoticeDrawer) {
                            Box(modifier = Modifier.align(Alignment.CenterEnd)) {
                                NoticeCenterDrawer(state, actions)
                            }
                        }
                    }

                    Box(Modifier.fillMaxWidth().height(1.dp).background(c.border))
                    BottomStatusBar(state = state, actions = actions)
                }

                // Toast notification banner
                val toast = state.statusToast
                if (toast != null) {
                    Box(
                        modifier =
                            Modifier
                                .align(Alignment.BottomCenter)
                                .padding(bottom = 42.dp)
                                .clip(RoundedCornerShape(9.dp))
                                .background(c.surfaceElevated)
                                .border(1.dp, c.primary.copy(alpha = 0.65f), RoundedCornerShape(9.dp))
                                .padding(horizontal = 16.dp, vertical = 9.dp),
                    ) {
                        Text(toast, color = c.textPrimary, fontSize = 12.sp, fontWeight = FontWeight.Medium)
                    }
                }

                if (state.showQrModal) {
                    QrConnectDialog(state = state, actions = actions)
                }
                if (state.showShortcutsModal) {
                    ShortcutsOverlayDialog(state = state, actions = actions)
                }
                val excludeDraft = state.excludeQuickHostDraft
                if (excludeDraft != null) {
                    ExcludeHostQuickDialog(initialHost = excludeDraft, actions = actions)
                }
            }
        }
    }
}

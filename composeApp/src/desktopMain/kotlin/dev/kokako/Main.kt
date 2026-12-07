package dev.kokako

import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.collectAsState
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.graphics.ImageBitmap
import androidx.compose.ui.graphics.painter.BitmapPainter
import androidx.compose.ui.graphics.toComposeImageBitmap
import androidx.compose.ui.input.key.Key
import androidx.compose.ui.input.key.KeyShortcut
import androidx.compose.ui.unit.DpSize
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.MenuBar
import androidx.compose.ui.window.Notification
import androidx.compose.ui.window.Window
import androidx.compose.ui.window.application
import androidx.compose.ui.window.rememberTrayState
import androidx.compose.ui.window.rememberWindowState
import dev.kokako.engine.KokakoRuntime
import dev.kokako.model.KokakoBuildInfo
import dev.kokako.model.ShortcutAction
import dev.kokako.model.WorkMode
import dev.kokako.platform.PlatformInfo
import dev.kokako.rpc.NativeMessagingHost
import dev.kokako.rpc.NativeMessagingInstaller
import dev.kokako.ui.KokakoApp
import dev.kokako.ui.state.NavSection
import dev.kokako.ui.state.SettingsCategory
import org.jetbrains.skia.Image
import java.nio.file.Path
import java.nio.file.Paths
import javax.swing.UIManager
import kotlin.system.exitProcess

private data class CliOptions(
    val proxyPort: Int? = null,
    val mockPort: Int? = null,
    val dataDir: Path? = null,
    val configPath: Path? = null,
    val headless: Boolean = false,
    val verifyStartup: Boolean = false,
    val captureScreenshotsDir: Path? = null,
    val nativeMessagingHost: Boolean = false,
    val installNativeHostExtensionId: String? = null,
)

private fun parseArgs(args: Array<String>): CliOptions {
    var proxyPort: Int? = null
    var mockPort: Int? = null
    var dataDir: Path? = null
    var configPath: Path? = null
    var headless = false
    var verifyStartup = false
    var captureDir: Path? = null
    var nativeMessagingHost = false
    var installNativeHostExtensionId: String? = null

    var i = 0
    while (i < args.size) {
        when (args[i]) {
            "--proxy", "-p" -> proxyPort = args.getOrNull(++i)?.toIntOrNull()
            "--mock", "-m" -> mockPort = args.getOrNull(++i)?.toIntOrNull()
            "--data", "-d" -> dataDir = args.getOrNull(++i)?.let { Paths.get(it) }
            "--config", "-c" -> configPath = args.getOrNull(++i)?.let { Paths.get(it) }
            "--headless" -> headless = true
            "--verify-startup" -> verifyStartup = true
            "--capture-screenshots" -> captureDir = args.getOrNull(++i)?.let { Paths.get(it) }
            "--native-messaging-host" -> nativeMessagingHost = true
            "--install-native-host" -> installNativeHostExtensionId = args.getOrNull(++i)
        }
        i++
    }
    return CliOptions(
        proxyPort = proxyPort,
        mockPort = mockPort,
        dataDir = dataDir,
        configPath = configPath,
        headless = headless,
        verifyStartup = verifyStartup,
        captureScreenshotsDir = captureDir,
        nativeMessagingHost = nativeMessagingHost,
        installNativeHostExtensionId = installNativeHostExtensionId,
    )
}

private fun loadAppIconBitmap(): ImageBitmap? =
    runCatching {
        val stream =
            Thread.currentThread().contextClassLoader.getResourceAsStream("icons/kokako-icon.png")
                ?: return null
        val bytes = stream.use { it.readBytes() }
        Image.makeFromEncoded(bytes).toComposeImageBitmap()
    }.getOrNull()

fun main(args: Array<String>) {
    // Handle Chrome Native Messaging FIRST before loading AWT/Skia so stdout stays strictly binary-clean.
    if (args.contains("--native-messaging-host")) {
        NativeMessagingHost.runStdio()
        exitProcess(0)
    }

    val opts = parseArgs(args)
    if (opts.installNativeHostExtensionId != null) {
        val res = NativeMessagingInstaller.install(opts.installNativeHostExtensionId)
        println("Installed Kokako Chrome Native Messaging host '${res.hostName}' for extension ${res.extensionId}")
        println("Launcher: ${res.launcherPath}")
        res.manifestPaths.forEach { println("Manifest: $it") }
        exitProcess(0)
    }

    val appIcon = loadAppIconBitmap()

    if (opts.captureScreenshotsDir != null) {
        ScreenshotCapture.captureAll(opts.captureScreenshotsDir, appIcon)
        println("Captured Kokako screenshots to ${opts.captureScreenshotsDir}")
        exitProcess(0)
    }

    if (opts.verifyStartup) {
        val tmpHome =
            java.nio.file.Files
                .createTempDirectory("kokako-verify-")
        val runtime =
            KokakoRuntime(
                homeDir = tmpHome,
                customConfigPath = opts.configPath,
                customMockDataDir = opts.dataDir,
            )
        val (proxyP, mockP) = runtime.start(proxyPortOverride = 0, mockPortOverride = 0)
        require(proxyP > 0 && mockP > 0) { "Expected bound proxy and mock ports > 0" }
        println("VERIFIED_STARTUP proxy=:$proxyP api=:$mockP ca=${runtime.ca.sha256Fingerprint()}")
        runtime.shutdown()
        tmpHome.toFile().deleteRecursively()
        exitProcess(0)
    }

    val runtime =
        KokakoRuntime(
            customConfigPath = opts.configPath,
            customMockDataDir = opts.dataDir,
        )
    runtime.start(opts.proxyPort, opts.mockPort)

    if (opts.headless) {
        println(
            "Kokako v${KokakoBuildInfo.VERSION} headless mode running: " +
                "proxy=:${runtime.proxyServer.boundPort.value} api=:${runtime.apiServer.boundPort.value}",
        )
        Runtime.getRuntime().addShutdownHook(Thread { runtime.shutdown() })
        Thread.currentThread().join()
        return
    }

    System.setProperty("apple.awt.application.name", "Kokako")
    System.setProperty("apple.laf.useScreenMenuBar", "true")
    runCatching { UIManager.setLookAndFeel(UIManager.getSystemLookAndFeelClassName()) }

    val controller = KokakoController(runtime)

    application {
        val state by controller.uiState.collectAsState()
        val windowState = rememberWindowState(size = DpSize(1360.dp, 860.dp))
        val isMac = PlatformInfo.isMacOs
        val shortcutDispatcher = remember(controller) { ShortcutDispatcher(controller, isMac) }
        val trayAvailable = remember { isSystemTrayAvailable() }
        val trayState = rememberTrayState()
        var windowVisible by remember { mutableStateOf(true) }
        var bringToFrontToken by remember { mutableIntStateOf(0) }

        fun showMainWindow() {
            windowVisible = true
            windowState.isMinimized = false
            bringToFrontToken++
        }

        fun quitApp() {
            controller.shutdown()
            runtime.shutdown()
            exitApplication()
        }

        // Prevent leaving the app inaccessible if tray is turned off while window is hidden
        LaunchedEffect(state.config.showSystemTray) {
            if (!state.config.showSystemTray && !windowVisible) {
                showMainWindow()
            }
        }

        if (trayAvailable && state.config.showSystemTray) {
            KokakoSystemTray(
                state = state,
                actions = controller,
                trayState = trayState,
                appIcon = appIcon,
                windowVisible = windowVisible,
                onShowWindow = { showMainWindow() },
                onHideWindow = { windowVisible = false },
                onOpenSection = { section ->
                    controller.selectSection(section)
                    showMainWindow()
                },
                onOpenQrModal = {
                    controller.setShowQrModal(true)
                    showMainWindow()
                },
                onQuit = { quitApp() },
            )
        }

        fun menuShortcut(action: ShortcutAction): KeyShortcut? =
            if (!state.config.keyboardShortcutsEnabled || state.recordingShortcutAction != null) {
                null
            } else {
                state.shortcutFor(action).toKeyShortcutOrNull()
            }

        val quitShortcut =
            if (state.recordingShortcutAction != null) {
                null
            } else {
                KeyShortcut(key = Key.Q, meta = isMac, ctrl = !isMac)
            }

        Window(
            onCloseRequest = {
                if (trayAvailable && state.config.showSystemTray && state.config.closeToTray) {
                    windowVisible = false
                    trayState.sendNotification(
                        Notification(
                            title = "Kokako is running in the tray",
                            message = "Click the tray icon to reopen Kokako or toggle the proxy.",
                        ),
                    )
                } else {
                    quitApp()
                }
            },
            visible = windowVisible,
            title = "Kokako — HTTP/HTTPS Mock & Proxy Workbench",
            state = windowState,
            icon = appIcon?.let { BitmapPainter(it) },
            onPreviewKeyEvent = { shortcutDispatcher.onPreviewKeyEvent(it) },
        ) {
            LaunchedEffect(bringToFrontToken) {
                if (bringToFrontToken > 0) {
                    window.toFront()
                    window.requestFocus()
                }
            }
            MenuBar {
                Menu("File") {
                    Item("Export All Flows to HAR...", shortcut = menuShortcut(ShortcutAction.EXPORT_HAR)) {
                        shortcutDispatcher.triggerFromMenu(ShortcutAction.EXPORT_HAR)
                    }
                    Item("Export Root CA (.crt)...", onClick = { controller.exportCaCert(der = false) })
                    Separator()
                    Item("Quit Kokako", shortcut = quitShortcut) {
                        quitApp()
                    }
                }
                Menu("Proxy") {
                    Item(
                        text = if (state.status.proxyRunning) "Pause Proxy Server" else "Start Proxy Server",
                        shortcut = menuShortcut(ShortcutAction.TOGGLE_PROXY_SERVER),
                    ) {
                        shortcutDispatcher.triggerFromMenu(ShortcutAction.TOGGLE_PROXY_SERVER)
                    }
                    Item(
                        text = if (state.status.workMode == WorkMode.RECORD) "Switch to Normal Mode" else "Switch to Record Mode",
                        shortcut = menuShortcut(ShortcutAction.TOGGLE_RECORD_MODE),
                    ) {
                        shortcutDispatcher.triggerFromMenu(ShortcutAction.TOGGLE_RECORD_MODE)
                    }
                    Item(
                        text = if (state.status.diffMode) "Disable Diff Mode" else "Enable Diff Mode",
                        shortcut = menuShortcut(ShortcutAction.TOGGLE_DIFF_MODE),
                    ) {
                        shortcutDispatcher.triggerFromMenu(ShortcutAction.TOGGLE_DIFF_MODE)
                    }
                    Item("Replay Selected Flow", shortcut = menuShortcut(ShortcutAction.REPLAY_SELECTED_FLOW)) {
                        shortcutDispatcher.triggerFromMenu(ShortcutAction.REPLAY_SELECTED_FLOW)
                    }
                    Item("Temp Mocks Drawer", shortcut = menuShortcut(ShortcutAction.TOGGLE_TEMP_MOCK_DRAWER)) {
                        shortcutDispatcher.triggerFromMenu(ShortcutAction.TOGGLE_TEMP_MOCK_DRAWER)
                    }
                    Item("Manage Excluded Hosts...", shortcut = menuShortcut(ShortcutAction.OPEN_EXCLUDED_HOSTS)) {
                        shortcutDispatcher.triggerFromMenu(ShortcutAction.OPEN_EXCLUDED_HOSTS)
                    }
                    Separator()
                    Item("Clear Captured Flows", shortcut = menuShortcut(ShortcutAction.CLEAR_FLOWS)) {
                        shortcutDispatcher.triggerFromMenu(ShortcutAction.CLEAR_FLOWS)
                    }
                }
                Menu("View") {
                    Item("Welcome / Introduction", shortcut = menuShortcut(ShortcutAction.OPEN_WELCOME)) {
                        shortcutDispatcher.triggerFromMenu(ShortcutAction.OPEN_WELCOME)
                    }
                    Item("Inspector", shortcut = menuShortcut(ShortcutAction.OPEN_INSPECTOR)) {
                        shortcutDispatcher.triggerFromMenu(ShortcutAction.OPEN_INSPECTOR)
                    }
                    Item("Data Manager", shortcut = menuShortcut(ShortcutAction.OPEN_DATA_MANAGER)) {
                        shortcutDispatcher.triggerFromMenu(ShortcutAction.OPEN_DATA_MANAGER)
                    }
                    Item("Extensions", shortcut = menuShortcut(ShortcutAction.OPEN_EXTENSIONS)) {
                        shortcutDispatcher.triggerFromMenu(ShortcutAction.OPEN_EXTENSIONS)
                    }
                    Item("Events", shortcut = menuShortcut(ShortcutAction.OPEN_EVENTS)) {
                        shortcutDispatcher.triggerFromMenu(ShortcutAction.OPEN_EVENTS)
                    }
                    Item("Plugins", shortcut = menuShortcut(ShortcutAction.OPEN_PLUGINS)) {
                        shortcutDispatcher.triggerFromMenu(ShortcutAction.OPEN_PLUGINS)
                    }
                    Item("Settings", shortcut = menuShortcut(ShortcutAction.OPEN_SETTINGS)) {
                        shortcutDispatcher.triggerFromMenu(ShortcutAction.OPEN_SETTINGS)
                    }
                    Separator()
                    Item("Focus Search", shortcut = menuShortcut(ShortcutAction.FOCUS_SEARCH)) {
                        shortcutDispatcher.triggerFromMenu(ShortcutAction.FOCUS_SEARCH)
                    }
                    Item("Toggle Dark / Light Theme", shortcut = menuShortcut(ShortcutAction.TOGGLE_THEME)) {
                        shortcutDispatcher.triggerFromMenu(ShortcutAction.TOGGLE_THEME)
                    }
                    Item(
                        text = if (state.config.compactNavigationRail) "Show Navigation Labels" else "Icon-Only Navigation Rail",
                        shortcut = menuShortcut(ShortcutAction.TOGGLE_SIDEBAR),
                    ) {
                        shortcutDispatcher.triggerFromMenu(ShortcutAction.TOGGLE_SIDEBAR)
                    }
                    Item("Notice Center", shortcut = menuShortcut(ShortcutAction.TOGGLE_NOTICE_CENTER)) {
                        shortcutDispatcher.triggerFromMenu(ShortcutAction.TOGGLE_NOTICE_CENTER)
                    }
                    Separator()
                    Item("Zoom In", shortcut = menuShortcut(ShortcutAction.ZOOM_IN)) {
                        shortcutDispatcher.triggerFromMenu(ShortcutAction.ZOOM_IN)
                    }
                    Item("Zoom Out", shortcut = menuShortcut(ShortcutAction.ZOOM_OUT)) {
                        shortcutDispatcher.triggerFromMenu(ShortcutAction.ZOOM_OUT)
                    }
                    Item("Reset Zoom (100%)", shortcut = menuShortcut(ShortcutAction.ZOOM_RESET)) {
                        shortcutDispatcher.triggerFromMenu(ShortcutAction.ZOOM_RESET)
                    }
                }
                Menu("Help") {
                    Item("Introduction & Quick Start") {
                        controller.selectSection(NavSection.WELCOME)
                    }
                    Item("Keyboard Shortcuts Cheatsheet", shortcut = menuShortcut(ShortcutAction.SHOW_SHORTCUTS_OVERLAY)) {
                        shortcutDispatcher.triggerFromMenu(ShortcutAction.SHOW_SHORTCUTS_OVERLAY)
                    }
                    Item("Configure Keyboard Shortcuts...") {
                        controller.selectSection(NavSection.SETTINGS)
                        controller.selectSettingsCategory(SettingsCategory.SHORTCUTS)
                    }
                    Item("Mobile Connect & CA QR Code", shortcut = menuShortcut(ShortcutAction.OPEN_QR_MODAL)) {
                        shortcutDispatcher.triggerFromMenu(ShortcutAction.OPEN_QR_MODAL)
                    }
                }
            }

            KokakoApp(
                state = state,
                actions = controller,
                appIcon = appIcon,
            )
        }
    }
}

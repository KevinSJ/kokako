package dev.kokako.model

import kotlinx.serialization.Serializable

@Serializable
enum class ShortcutCategory(
    val title: String,
) {
    NAVIGATION("Navigation"),
    PROXY("Proxy & Traffic"),
    INSPECTOR("Inspector & Search"),
    INTERFACE("Interface & Tools"),
}

@Serializable
enum class ShortcutAction(
    val id: String,
    val title: String,
    val description: String,
    val category: ShortcutCategory,
) {
    // Navigation
    OPEN_WELCOME(
        id = "open_welcome",
        title = "Welcome / Introduction",
        description = "Open the Welcome & Quick Start screen",
        category = ShortcutCategory.NAVIGATION,
    ),
    OPEN_INSPECTOR(
        id = "open_inspector",
        title = "Open Inspector",
        description = "Switch to live HTTP/HTTPS Traffic Inspector",
        category = ShortcutCategory.NAVIGATION,
    ),
    OPEN_DATA_MANAGER(
        id = "open_data_manager",
        title = "Open Data Manager",
        description = "Switch to Mock Data Manager",
        category = ShortcutCategory.NAVIGATION,
    ),
    OPEN_EXTENSIONS(
        id = "open_extensions",
        title = "Open Extensions",
        description = "Switch to JavaScript Extensions & Checkers",
        category = ShortcutCategory.NAVIGATION,
    ),
    OPEN_EVENTS(
        id = "open_events",
        title = "Open Events",
        description = "Switch to EventBus Log Inspector",
        category = ShortcutCategory.NAVIGATION,
    ),
    OPEN_PLUGINS(
        id = "open_plugins",
        title = "Open Plugins",
        description = "Switch to Plugins & API Coverage",
        category = ShortcutCategory.NAVIGATION,
    ),
    OPEN_SETTINGS(
        id = "open_settings",
        title = "Open Settings",
        description = "Switch to Kokako Settings",
        category = ShortcutCategory.NAVIGATION,
    ),
    OPEN_EXCLUDED_HOSTS(
        id = "open_excluded_hosts",
        title = "Manage Excluded Hosts",
        description = "Jump directly to Host Exclusion rules",
        category = ShortcutCategory.NAVIGATION,
    ),

    // Proxy & Traffic
    TOGGLE_PROXY_SERVER(
        id = "toggle_proxy_server",
        title = "Start / Pause Proxy Server",
        description = "Toggle the embedded MITM proxy listener",
        category = ShortcutCategory.PROXY,
    ),
    TOGGLE_RECORD_MODE(
        id = "toggle_record_mode",
        title = "Toggle Record Mode",
        description = "Switch between Normal and Record capture mode",
        category = ShortcutCategory.PROXY,
    ),
    TOGGLE_DIFF_MODE(
        id = "toggle_diff_mode",
        title = "Toggle Diff Mode",
        description = "Compare mocked responses against real upstream",
        category = ShortcutCategory.PROXY,
    ),
    CLEAR_FLOWS(
        id = "clear_flows",
        title = "Clear Captured Flows",
        description = "Clear all captured traffic from the Inspector",
        category = ShortcutCategory.PROXY,
    ),
    EXPORT_HAR(
        id = "export_har",
        title = "Export All Flows to HAR",
        description = "Save captured traffic as a HAR 1.2 archive",
        category = ShortcutCategory.PROXY,
    ),
    REPLAY_SELECTED_FLOW(
        id = "replay_selected_flow",
        title = "Replay Selected Flow",
        description = "Re-send the currently selected HTTP request",
        category = ShortcutCategory.PROXY,
    ),
    TOGGLE_TEMP_MOCK_DRAWER(
        id = "toggle_temp_mock_drawer",
        title = "Toggle Temp Mocks Drawer",
        description = "Open or close temporary response overrides",
        category = ShortcutCategory.PROXY,
    ),

    // Inspector & Search
    FOCUS_SEARCH(
        id = "focus_search",
        title = "Focus Search Bar",
        description = "Focus search in the active workspace view",
        category = ShortcutCategory.INSPECTOR,
    ),
    SELECT_NEXT_FLOW(
        id = "select_next_flow",
        title = "Select Next Flow",
        description = "Move selection down in the Inspector flow list",
        category = ShortcutCategory.INSPECTOR,
    ),
    SELECT_PREV_FLOW(
        id = "select_prev_flow",
        title = "Select Previous Flow",
        description = "Move selection up in the Inspector flow list",
        category = ShortcutCategory.INSPECTOR,
    ),
    SAVE_CHECKED_MOCKS(
        id = "save_checked_mocks",
        title = "Save Checked Flows as Mocks",
        description = "Save checked flows into the active mock group",
        category = ShortcutCategory.INSPECTOR,
    ),

    // Interface & Tools
    TOGGLE_THEME(
        id = "toggle_theme",
        title = "Toggle Dark / Light Theme",
        description = "Switch between Obsidian Dark and Porcelain Light",
        category = ShortcutCategory.INTERFACE,
    ),
    TOGGLE_SIDEBAR(
        id = "toggle_sidebar",
        title = "Toggle Icon-Only Sidebar",
        description = "Collapse or expand left navigation rail labels",
        category = ShortcutCategory.INTERFACE,
    ),
    TOGGLE_NOTICE_CENTER(
        id = "toggle_notice_center",
        title = "Toggle Notice Center",
        description = "Open or close checker alerts and notifications",
        category = ShortcutCategory.INTERFACE,
    ),
    OPEN_QR_MODAL(
        id = "open_qr_modal",
        title = "Mobile Connect & CA QR",
        description = "Show or hide mobile proxy QR and Root CA dialog",
        category = ShortcutCategory.INTERFACE,
    ),
    SHOW_SHORTCUTS_OVERLAY(
        id = "show_shortcuts_overlay",
        title = "Keyboard Shortcuts Cheatsheet",
        description = "Show or hide the interactive shortcuts overview",
        category = ShortcutCategory.INTERFACE,
    ),
    ZOOM_IN(
        id = "zoom_in",
        title = "Zoom In",
        description = "Increase interface zoom level",
        category = ShortcutCategory.INTERFACE,
    ),
    ZOOM_OUT(
        id = "zoom_out",
        title = "Zoom Out",
        description = "Decrease interface zoom level",
        category = ShortcutCategory.INTERFACE,
    ),
    ZOOM_RESET(
        id = "zoom_reset",
        title = "Reset Zoom (100%)",
        description = "Reset interface zoom level to 100%",
        category = ShortcutCategory.INTERFACE,
    ),
    ;

    companion object {
        fun fromId(id: String): ShortcutAction? = entries.firstOrNull { it.id == id }
    }
}

@Serializable
data class ShortcutBinding(
    val key: String = "",
    val ctrl: Boolean = false,
    val meta: Boolean = false,
    val alt: Boolean = false,
    val shift: Boolean = false,
) {
    val isBound: Boolean get() = key.trim().isNotEmpty()

    fun normalized(): ShortcutBinding {
        val clean = key.trim().uppercase()
        return if (clean.isEmpty()) {
            UNBOUND
        } else {
            copy(key = clean)
        }
    }

    fun formatDisplay(isMacOs: Boolean): String {
        val norm = normalized()
        if (!norm.isBound) return "Unbound"
        val keyLabel = displayKeyName(norm.key)
        return if (isMacOs) {
            buildString {
                if (norm.ctrl) append("⌃")
                if (norm.alt) append("⌥")
                if (norm.shift) append("⇧")
                if (norm.meta) append("⌘")
                append(keyLabel)
            }
        } else {
            val parts = mutableListOf<String>()
            if (norm.ctrl) parts += "Ctrl"
            if (norm.alt) parts += "Alt"
            if (norm.shift) parts += "Shift"
            if (norm.meta) parts += "Super"
            parts += keyLabel
            parts.joinToString("+")
        }
    }

    companion object {
        val UNBOUND = ShortcutBinding()

        fun displayKeyName(canonicalKey: String): String =
            when (canonicalKey.trim().uppercase()) {
                "SLASH" -> "/"
                "BACKSLASH" -> "\\"
                "COMMA" -> ","
                "PERIOD" -> "."
                "SEMICOLON" -> ";"
                "APOSTROPHE" -> "'"
                "MINUS" -> "-"
                "EQUALS" -> "="
                "PLUS" -> "+"
                "LEFT_BRACKET" -> "["
                "RIGHT_BRACKET" -> "]"
                "GRAVE" -> "`"
                "SPACE" -> "Space"
                "ENTER" -> "Enter"
                "TAB" -> "Tab"
                "BACKSPACE" -> "Backspace"
                "DELETE" -> "Del"
                "UP" -> "↑"
                "DOWN" -> "↓"
                "LEFT" -> "←"
                "RIGHT" -> "→"
                "HOME" -> "Home"
                "END" -> "End"
                "PAGE_UP" -> "PgUp"
                "PAGE_DOWN" -> "PgDn"
                else -> canonicalKey.trim().uppercase()
            }
    }
}

object ShortcutCatalog {
    val FUNCTION_KEYS: Set<String> = (1..12).map { "F$it" }.toSet()

    private fun primary(
        key: String,
        isMacOs: Boolean,
        shift: Boolean = false,
    ): ShortcutBinding =
        ShortcutBinding(
            key = key,
            meta = isMacOs,
            ctrl = !isMacOs,
            shift = shift,
        )

    fun defaultBinding(
        action: ShortcutAction,
        isMacOs: Boolean,
    ): ShortcutBinding =
        when (action) {
            ShortcutAction.OPEN_WELCOME -> primary("H", isMacOs, shift = true)
            ShortcutAction.OPEN_INSPECTOR -> primary("1", isMacOs)
            ShortcutAction.OPEN_DATA_MANAGER -> primary("2", isMacOs)
            ShortcutAction.OPEN_EXTENSIONS -> primary("3", isMacOs)
            ShortcutAction.OPEN_EVENTS -> primary("4", isMacOs)
            ShortcutAction.OPEN_PLUGINS -> primary("5", isMacOs)
            ShortcutAction.OPEN_SETTINGS -> primary("6", isMacOs)
            ShortcutAction.OPEN_EXCLUDED_HOSTS -> primary("X", isMacOs, shift = true)
            ShortcutAction.TOGGLE_PROXY_SERVER -> primary("P", isMacOs, shift = true)
            ShortcutAction.TOGGLE_RECORD_MODE -> primary("R", isMacOs)
            ShortcutAction.TOGGLE_DIFF_MODE -> primary("D", isMacOs)
            ShortcutAction.CLEAR_FLOWS -> primary("K", isMacOs)
            ShortcutAction.EXPORT_HAR -> primary("E", isMacOs)
            ShortcutAction.REPLAY_SELECTED_FLOW -> primary("R", isMacOs, shift = true)
            ShortcutAction.TOGGLE_TEMP_MOCK_DRAWER -> primary("M", isMacOs, shift = true)
            ShortcutAction.FOCUS_SEARCH -> primary("F", isMacOs)
            ShortcutAction.SELECT_NEXT_FLOW -> ShortcutBinding(key = "DOWN", alt = true)
            ShortcutAction.SELECT_PREV_FLOW -> ShortcutBinding(key = "UP", alt = true)
            ShortcutAction.SAVE_CHECKED_MOCKS -> primary("S", isMacOs, shift = true)
            ShortcutAction.TOGGLE_THEME -> primary("T", isMacOs)
            ShortcutAction.TOGGLE_SIDEBAR -> primary("B", isMacOs)
            ShortcutAction.TOGGLE_NOTICE_CENTER -> primary("N", isMacOs)
            ShortcutAction.OPEN_QR_MODAL -> primary("Q", isMacOs, shift = true)
            ShortcutAction.SHOW_SHORTCUTS_OVERLAY -> primary("SLASH", isMacOs)
            ShortcutAction.ZOOM_IN -> primary("EQUALS", isMacOs)
            ShortcutAction.ZOOM_OUT -> primary("MINUS", isMacOs)
            ShortcutAction.ZOOM_RESET -> primary("0", isMacOs)
        }

    fun defaultBindings(isMacOs: Boolean): Map<ShortcutAction, ShortcutBinding> =
        ShortcutAction.entries.associateWith { defaultBinding(it, isMacOs) }

    fun resolve(
        action: ShortcutAction,
        overrides: Map<String, ShortcutBinding>,
        isMacOs: Boolean,
    ): ShortcutBinding = (overrides[action.id] ?: defaultBinding(action, isMacOs)).normalized()

    fun resolveAll(
        overrides: Map<String, ShortcutBinding>,
        isMacOs: Boolean,
    ): Map<ShortcutAction, ShortcutBinding> = ShortcutAction.entries.associateWith { resolve(it, overrides, isMacOs) }

    fun isCustomized(
        action: ShortcutAction,
        overrides: Map<String, ShortcutBinding>,
        isMacOs: Boolean,
    ): Boolean {
        val override = overrides[action.id] ?: return false
        return override.normalized() != defaultBinding(action, isMacOs)
    }

    fun validate(
        binding: ShortcutBinding,
        isMacOs: Boolean = false,
    ): String? {
        val norm = binding.normalized()
        if (!norm.isBound) return null
        if (norm.key in FUNCTION_KEYS) return null
        if (norm.ctrl || norm.meta || norm.alt) return null
        return if (isMacOs) {
            "Include ⌘, Ctrl, or ⌥ — or use a function key (F1–F12)"
        } else {
            "Include Ctrl, Alt, or Super — or use a function key (F1–F12)"
        }
    }

    fun findConflicts(resolved: Map<ShortcutAction, ShortcutBinding>): Map<ShortcutBinding, List<ShortcutAction>> =
        resolved.entries
            .map { (action, binding) -> action to binding.normalized() }
            .filter { (_, binding) -> binding.isBound }
            .groupBy({ (_, binding) -> binding }, { (action, _) -> action })
            .filterValues { it.size > 1 }

    fun matchAction(
        binding: ShortcutBinding,
        resolved: Map<ShortcutAction, ShortcutBinding>,
    ): ShortcutAction? {
        val norm = binding.normalized()
        if (!norm.isBound) return null
        return resolved.entries.firstOrNull { (_, candidate) -> candidate.normalized() == norm }?.key
    }

    fun applyOverride(
        currentOverrides: Map<String, ShortcutBinding>,
        action: ShortcutAction,
        newBinding: ShortcutBinding,
        isMacOs: Boolean,
    ): Pair<Map<String, ShortcutBinding>, List<ShortcutAction>> {
        val normalizedNew = newBinding.normalized()
        val next = currentOverrides.toMutableMap()
        val displaced = mutableListOf<ShortcutAction>()

        if (normalizedNew.isBound) {
            val currentlyResolved = resolveAll(currentOverrides, isMacOs)
            for (other in ShortcutAction.entries) {
                if (other == action) continue
                if (currentlyResolved[other]?.normalized() == normalizedNew) {
                    val otherDefault = defaultBinding(other, isMacOs)
                    if (otherDefault.isBound) {
                        next[other.id] = ShortcutBinding.UNBOUND
                    } else {
                        next.remove(other.id)
                    }
                    displaced += other
                }
            }
        }

        val actionDefault = defaultBinding(action, isMacOs)
        if (normalizedNew == actionDefault) {
            next.remove(action.id)
        } else {
            next[action.id] = normalizedNew
        }

        return next.toMap() to displaced.toList()
    }
}

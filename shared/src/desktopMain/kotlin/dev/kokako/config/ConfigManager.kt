package dev.kokako.config

import dev.kokako.model.HeaderRule
import dev.kokako.model.HostExclusionRule
import dev.kokako.model.KokakoConfig
import dev.kokako.model.ShortcutAction
import dev.kokako.model.ShortcutBinding
import dev.kokako.model.ShortcutCatalog
import dev.kokako.platform.PlatformInfo
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.nio.file.Files
import java.nio.file.Path

class ConfigManager(
    val homeDir: Path = PlatformInfo.defaultHomeDir(),
    customConfigPath: Path? = null,
    customMockDataDir: Path? = null,
) {
    val configPath: Path = customConfigPath ?: homeDir.resolve("conf.json")
    private val defaultMockDir: Path = customMockDataDir ?: homeDir.resolve("mock_data")

    private val json =
        Json {
            prettyPrint = true
            ignoreUnknownKeys = true
            encodeDefaults = true
            isLenient = true
        }

    private val _config = MutableStateFlow(loadOrCreate(customMockDataDir))
    val config: StateFlow<KokakoConfig> = _config.asStateFlow()

    private fun loadOrCreate(customMockDataDir: Path?): KokakoConfig {
        Files.createDirectories(homeDir)
        Files.createDirectories(defaultMockDir)
        configPath.parent?.let { Files.createDirectories(it) }

        val loaded =
            if (Files.exists(configPath)) {
                runCatching {
                    val raw = Files.readString(configPath)
                    json.decodeFromString<KokakoConfig>(raw)
                }.getOrElse { defaultConfig() }
            } else {
                defaultConfig()
            }

        val effectiveMockDir =
            when {
                customMockDataDir != null -> customMockDataDir.toAbsolutePath().toString()
                loaded.mockDataDir.isBlank() -> defaultMockDir.toAbsolutePath().toString()
                else -> loaded.mockDataDir
            }
        val effectiveIp = loaded.selectedIp.ifBlank { PlatformInfo.primaryLocalIp() }
        val normalized = loaded.copy(mockDataDir = effectiveMockDir, selectedIp = effectiveIp)
        saveInternal(normalized)
        return normalized
    }

    fun defaultConfig(): KokakoConfig =
        KokakoConfig(
            mockDataDir = defaultMockDir.toAbsolutePath().toString(),
            selectedIp = PlatformInfo.primaryLocalIp(),
        )

    @Synchronized
    fun update(transform: (KokakoConfig) -> KokakoConfig): KokakoConfig {
        val next = transform(_config.value)
        saveInternal(next)
        _config.value = next
        return next
    }

    @Synchronized
    fun replaceFromJson(rawJson: String): Result<KokakoConfig> =
        runCatching {
            val parsed = json.decodeFromString<KokakoConfig>(rawJson)
            val normalized =
                parsed.copy(
                    mockDataDir = parsed.mockDataDir.ifBlank { defaultMockDir.toAbsolutePath().toString() },
                    selectedIp = parsed.selectedIp.ifBlank { PlatformInfo.primaryLocalIp() },
                )
            saveInternal(normalized)
            _config.value = normalized
            normalized
        }

    fun exportJson(): String = json.encodeToString(_config.value)

    fun addExcludeHost(
        pattern: String,
        note: String = "",
    ): KokakoConfig {
        val clean = pattern.trim()
        if (clean.isEmpty()) return _config.value
        return update { cfg ->
            if (cfg.excludeHosts.any { it.pattern.equals(clean, ignoreCase = true) }) {
                cfg.copy(
                    excludeHosts =
                        cfg.excludeHosts.map {
                            if (it.pattern.equals(clean, ignoreCase = true)) it.copy(enabled = true) else it
                        },
                )
            } else {
                val id = "excl-${System.currentTimeMillis()}-${cfg.excludeHosts.size}"
                cfg.copy(excludeHosts = cfg.excludeHosts + HostExclusionRule(id, clean, true, note))
            }
        }
    }

    fun toggleExcludeHost(id: String): KokakoConfig =
        update { cfg ->
            cfg.copy(
                excludeHosts =
                    cfg.excludeHosts.map {
                        if (it.id == id) it.copy(enabled = !it.enabled) else it
                    },
            )
        }

    fun removeExcludeHost(id: String): KokakoConfig =
        update { cfg ->
            cfg.copy(excludeHosts = cfg.excludeHosts.filterNot { it.id == id })
        }

    fun upsertHeaderRule(rule: HeaderRule): KokakoConfig =
        update { cfg ->
            val cleanName = rule.headerName.trim()
            if (cleanName.isEmpty()) return@update cfg
            val cleanId = rule.id.ifBlank { "hdr-${System.currentTimeMillis()}-${cfg.headerRules.size}" }
            val normalized = rule.copy(id = cleanId, headerName = cleanName)
            val exists = cfg.headerRules.any { it.id == cleanId }
            val next =
                if (exists) {
                    cfg.headerRules.map { if (it.id == cleanId) normalized else it }
                } else {
                    cfg.headerRules + normalized
                }
            cfg.copy(headerRules = next)
        }

    fun toggleHeaderRule(id: String): KokakoConfig =
        update { cfg ->
            cfg.copy(
                headerRules =
                    cfg.headerRules.map {
                        if (it.id == id) it.copy(enabled = !it.enabled) else it
                    },
            )
        }

    fun removeHeaderRule(id: String): KokakoConfig =
        update { cfg ->
            cfg.copy(headerRules = cfg.headerRules.filterNot { it.id == id })
        }

    fun setKeyboardShortcutsEnabled(enabled: Boolean): KokakoConfig =
        update { cfg ->
            cfg.copy(keyboardShortcutsEnabled = enabled)
        }

    @Synchronized
    fun setShortcutBinding(
        action: ShortcutAction,
        binding: ShortcutBinding,
        isMacOs: Boolean = PlatformInfo.isMacOs,
    ): Pair<KokakoConfig, List<ShortcutAction>> {
        var displaced = emptyList<ShortcutAction>()
        val updatedCfg =
            update { cfg ->
                val (nextOverrides, conflicts) =
                    ShortcutCatalog.applyOverride(
                        currentOverrides = cfg.keyboardShortcuts,
                        action = action,
                        newBinding = binding,
                        isMacOs = isMacOs,
                    )
                displaced = conflicts
                cfg.copy(keyboardShortcuts = nextOverrides)
            }
        return updatedCfg to displaced
    }

    fun resetShortcutBinding(
        action: ShortcutAction,
        isMacOs: Boolean = PlatformInfo.isMacOs,
    ): KokakoConfig = setShortcutBinding(action, ShortcutCatalog.defaultBinding(action, isMacOs), isMacOs).first

    fun resetAllShortcuts(): KokakoConfig =
        update { cfg ->
            cfg.copy(keyboardShortcuts = emptyMap())
        }

    private fun saveInternal(cfg: KokakoConfig) {
        runCatching {
            configPath.parent?.let { Files.createDirectories(it) }
            Files.writeString(configPath, json.encodeToString(cfg))
        }
    }
}

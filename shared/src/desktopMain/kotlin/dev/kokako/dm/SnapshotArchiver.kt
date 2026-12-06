package dev.kokako.dm

import dev.kokako.model.MockDataItem
import dev.kokako.model.MockNode
import kotlinx.serialization.Serializable
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import java.nio.file.Files
import java.nio.file.Path
import java.util.UUID
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

@Serializable
data class SnapshotManifest(
    val formatVersion: Int = 1,
    val rootGroup: MockNode,
)

/**
 * Exports and imports `.lb` snapshot archives containing mock groups and their referenced mock data payloads.
 */
object SnapshotArchiver {
    private val json =
        Json {
            prettyPrint = true
            ignoreUnknownKeys = true
            encodeDefaults = true
        }

    fun exportGroup(
        dataManager: DataManager,
        groupId: String,
        destinationFile: Path,
    ): Result<Path> =
        runCatching {
            val group =
                dataManager.getNode(groupId)
                    ?: throw IllegalArgumentException("Group not found: $groupId")

            destinationFile.parent?.let { Files.createDirectories(it) }
            val manifest = SnapshotManifest(rootGroup = group)
            val dataItems = collectDataItems(dataManager, group)

            ZipOutputStream(Files.newOutputStream(destinationFile)).use { zos ->
                zos.putNextEntry(ZipEntry(DataManager.PROP_FILE_NAME))
                zos.write(json.encodeToString(manifest).toByteArray(Charsets.UTF_8))
                zos.closeEntry()

                for (item in dataItems) {
                    zos.putNextEntry(ZipEntry("data/${item.id}"))
                    zos.write(json.encodeToString(item).toByteArray(Charsets.UTF_8))
                    zos.closeEntry()
                }
            }
            destinationFile
        }

    fun importSnapshot(
        dataManager: DataManager,
        sourceFile: Path,
        parentGroupId: String,
        overrideName: String? = null,
    ): Result<MockNode> =
        runCatching {
            var manifestJson: String? = null
            val payloads = mutableMapOf<String, MockDataItem>()

            ZipInputStream(Files.newInputStream(sourceFile)).use { zis ->
                var entry = zis.nextEntry
                while (entry != null) {
                    val bytes = zis.readBytes()
                    when {
                        entry.name == DataManager.PROP_FILE_NAME -> {
                            manifestJson = bytes.toString(Charsets.UTF_8)
                        }

                        entry.name.startsWith("data/") -> {
                            val id = entry.name.removePrefix("data/")
                            if (id.isNotEmpty()) {
                                payloads[id] = json.decodeFromString<MockDataItem>(bytes.toString(Charsets.UTF_8))
                            }
                        }
                    }
                    entry = zis.nextEntry
                }
            }

            val manifest =
                json.decodeFromString<SnapshotManifest>(
                    manifestJson ?: throw IllegalStateException("Snapshot missing .lyrebird_prop"),
                )
            val rootGroup = manifest.rootGroup
            importNodeRecursive(
                dataManager = dataManager,
                node = if (!overrideName.isNullOrBlank()) rootGroup.copy(name = overrideName) else rootGroup,
                parentId = parentGroupId,
                payloads = payloads,
            )
        }

    private fun importNodeRecursive(
        dataManager: DataManager,
        node: MockNode,
        parentId: String,
        payloads: Map<String, MockDataItem>,
    ): MockNode {
        if (node.isGroup) {
            val created =
                dataManager.addGroup(
                    parentId = parentId,
                    name = node.name,
                    labels = node.labels,
                )
            node.children.forEach { child ->
                importNodeRecursive(dataManager, child, created.id, payloads)
            }
            return dataManager.getNode(created.id) ?: created
        } else {
            val orig = payloads[node.id] ?: MockDataItem(id = node.id, name = node.name)
            val newId = UUID.randomUUID().toString()
            return dataManager.addData(
                parentId = parentId,
                item = orig.copy(id = newId, name = node.name),
                nodeType = node.type,
            )
        }
    }

    private fun collectDataItems(
        dataManager: DataManager,
        node: MockNode,
    ): List<MockDataItem> {
        val list = mutableListOf<MockDataItem>()
        if (!node.isGroup) {
            dataManager.getDataItem(node.id)?.let { list += it }
        }
        node.children.forEach { list += collectDataItems(dataManager, it) }
        return list
    }
}

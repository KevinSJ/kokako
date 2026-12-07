package dev.kokako.dm

import dev.kokako.matching.ConflictDetector
import dev.kokako.matching.MatchRules
import dev.kokako.model.ClipboardState
import dev.kokako.model.ConflictEntry
import dev.kokako.model.FlowRecord
import dev.kokako.model.MockDataItem
import dev.kokako.model.MockLabel
import dev.kokako.model.MockNode
import dev.kokako.model.MockRequestSpec
import dev.kokako.model.MockResponseSpec
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.serialization.encodeToString
import kotlinx.serialization.json.Json
import kotlinx.serialization.json.JsonObject
import kotlinx.serialization.json.JsonPrimitive
import kotlinx.serialization.json.buildJsonObject
import java.nio.file.Files
import java.nio.file.Path
import java.util.UUID

data class MockMatchResult(
    val groupId: String,
    val groupName: String,
    val data: MockDataItem,
    val isTempMock: Boolean,
)

/**
 * Lyrebird `.lyrebird_prop`-compatible mock data manager supporting nested groups,
 * mock data items, JSON/config nodes, super_id inheritance (up to 3 levels),
 * labels, clipboard operations, conflict detection, and flow recording.
 */
class DataManager(
    initialRoot: Path,
) {
    companion object {
        const val PROP_FILE_NAME = ".lyrebird_prop"
        const val MAX_SUPER_DEPTH = 3
    }

    private val json =
        Json {
            prettyPrint = true
            ignoreUnknownKeys = true
            encodeDefaults = true
            isLenient = true
        }

    val tempMockStore = TempMockStore()

    @Volatile
    var rootDir: Path = initialRoot
        private set

    private val idMap = linkedMapOf<String, MockNode>()
    private val dataCache = linkedMapOf<String, MockDataItem>()

    private val _rootNode = MutableStateFlow(defaultRoot())
    val rootNode: StateFlow<MockNode> = _rootNode.asStateFlow()

    private val _activatedGroupId = MutableStateFlow<String?>(null)
    val activatedGroupId: StateFlow<String?> = _activatedGroupId.asStateFlow()

    private val _activatedGroupName = MutableStateFlow<String?>(null)
    val activatedGroupName: StateFlow<String?> = _activatedGroupName.asStateFlow()

    private val _activatedDataItems = MutableStateFlow<List<MockDataItem>>(emptyList())
    val activatedDataItems: StateFlow<List<MockDataItem>> = _activatedDataItems.asStateFlow()

    private val _labels = MutableStateFlow<List<MockLabel>>(defaultLabels())
    val labels: StateFlow<List<MockLabel>> = _labels.asStateFlow()

    private val _clipboard = MutableStateFlow<ClipboardState?>(null)
    val clipboard: StateFlow<ClipboardState?> = _clipboard.asStateFlow()

    val isFirstRunWithoutProp: Boolean

    init {
        isFirstRunWithoutProp = !Files.exists(initialRoot.resolve(PROP_FILE_NAME))
        setRoot(initialRoot)
    }

    @Synchronized
    fun setRoot(newRoot: Path) {
        Files.createDirectories(newRoot)
        rootDir = newRoot
        deactivate()
        reload()
    }

    @Synchronized
    fun reload() {
        val propPath = rootDir.resolve(PROP_FILE_NAME)
        val loaded =
            if (Files.exists(propPath)) {
                runCatching {
                    json.decodeFromString<MockNode>(Files.readString(propPath))
                }.getOrElse { defaultRoot() }
            } else {
                val root = defaultRoot()
                persistTree(root)
                root
            }

        val normalized = normalizeTree(loaded, parentId = null)
        idMap.clear()
        dataCache.clear()
        indexTree(normalized)
        _rootNode.value = normalized
        refreshLabelsFromTree()

        val activeId = _activatedGroupId.value
        if (activeId != null) {
            if (idMap.containsKey(activeId)) {
                activate(activeId)
            } else {
                deactivate()
            }
        }
    }

    fun getNode(id: String): MockNode? = idMap[id]

    fun getAllNodes(): List<MockNode> = idMap.values.toList()

    @Synchronized
    fun getDataItem(id: String): MockDataItem? {
        dataCache[id]?.let { return it }
        val node = idMap[id] ?: return null
        if (node.isGroup) return null
        val targetId = node.link ?: node.id
        val file = rootDir.resolve(targetId)
        val item =
            if (Files.exists(file)) {
                runCatching { json.decodeFromString<MockDataItem>(Files.readString(file)) }.getOrNull()
            } else {
                null
            }
        val resolved = item ?: MockDataItem(id = node.id, name = node.name, superId = node.superId)
        dataCache[id] = resolved
        return resolved
    }

    @Synchronized
    fun addGroup(
        parentId: String = _rootNode.value.id,
        name: String,
        labels: List<MockLabel> = emptyList(),
        superId: String? = null,
    ): MockNode {
        val parent = idMap[parentId]?.takeIf { it.isGroup } ?: _rootNode.value
        val newGroup =
            MockNode(
                id = UUID.randomUUID().toString(),
                name = name.ifBlank { "New Group" },
                type = "group",
                parentId = parent.id,
                superId = superId,
                superBy = superId?.let { idMap[it]?.name },
                labels = labels,
                children = emptyList(),
            )
        mutateTree { root -> insertChild(root, parent.id, newGroup) }
        return idMap[newGroup.id] ?: newGroup
    }

    @Synchronized
    fun addData(
        parentId: String = _rootNode.value.id,
        item: MockDataItem,
        nodeType: String = "data",
    ): MockNode {
        val parent = idMap[parentId]?.takeIf { it.isGroup } ?: _rootNode.value
        val id = item.id.ifBlank { UUID.randomUUID().toString() }
        val normalizedItem = item.copy(id = id)
        Files.writeString(rootDir.resolve(id), json.encodeToString(normalizedItem))
        dataCache[id] = normalizedItem

        val node =
            MockNode(
                id = id,
                name = normalizedItem.name.ifBlank { "New Mock" },
                type = nodeType,
                parentId = parent.id,
                superId = normalizedItem.superId,
                superBy = normalizedItem.superId?.let { idMap[it]?.name },
            )
        mutateTree { root -> insertChild(root, parent.id, node) }
        refreshActivatedIfImpacted()
        return idMap[id] ?: node
    }

    @Synchronized
    fun saveFlowToGroup(
        flow: FlowRecord,
        groupId: String? = _activatedGroupId.value,
    ): MockNode {
        val targetGroupId = groupId?.takeIf { idMap[it]?.isGroup == true } ?: _rootNode.value.id
        val pathTitle = "${flow.request.method} ${flow.request.path.ifBlank { "/" }}"
        val authority = if (flow.request.port.isNotBlank()) "${flow.request.host}:${flow.request.port}" else flow.request.host
        val urlRegex = Regex.escape("$authority${flow.request.path}")
        val rule =
            buildJsonObject {
                put("request.url", JsonPrimitive(urlRegex))
                put("request.method", JsonPrimitive("^${Regex.escape(flow.request.method)}$"))
            }
        val headers = flow.response.headers.toMutableMap()
        val rawRespHeaders = flow.response.allHeaders().toMutableList()
        if (!headers.keys.any { it.equals("Content-Type", ignoreCase = true) }) {
            headers["Content-Type"] = "application/json"
            rawRespHeaders += dev.kokako.model.HeaderEntry("Content-Type", "application/json")
        }
        val item =
            MockDataItem(
                id = UUID.randomUUID().toString(),
                name = pathTitle,
                rule = rule,
                request =
                    MockRequestSpec(
                        url = flow.request.url,
                        method = flow.request.method,
                        headers = flow.request.headers,
                        data = flow.request.data,
                        rawHeaders = flow.request.allHeaders(),
                    ),
                response =
                    MockResponseSpec(
                        code = if (flow.response.code in 100..599) flow.response.code else 200,
                        headers = headers,
                        data = flow.response.data,
                        rawHeaders = rawRespHeaders,
                    ),
            )
        return addData(targetGroupId, item)
    }

    @Synchronized
    fun updateGroup(
        id: String,
        name: String? = null,
        superId: String? = idMap[id]?.superId,
        labels: List<MockLabel>? = null,
        customProps: Map<String, String>? = null,
    ): MockNode? {
        if (id !in idMap) return null
        mutateTree { root ->
            updateNodeInTree(root, id) { existing ->
                val resolvedSuperId = if (superId == existing.id) null else superId
                existing.copy(
                    name = name?.takeIf { it.isNotBlank() } ?: existing.name,
                    superId = resolvedSuperId,
                    superBy = resolvedSuperId?.let { idMap[it]?.name },
                    labels = labels ?: existing.labels,
                    customProps = customProps ?: existing.customProps,
                )
            }
        }
        refreshActivatedIfImpacted()
        return idMap[id]
    }

    @Synchronized
    fun updateDataItem(item: MockDataItem): MockDataItem? {
        val node = idMap[item.id] ?: return null
        Files.writeString(rootDir.resolve(item.id), json.encodeToString(item))
        dataCache[item.id] = item
        if (node.name != item.name || node.superId != item.superId) {
            mutateTree { root ->
                updateNodeInTree(root, item.id) { existing ->
                    existing.copy(
                        name = item.name.ifBlank { existing.name },
                        superId = item.superId,
                        superBy = item.superId?.let { idMap[it]?.name },
                    )
                }
            }
        }
        refreshActivatedIfImpacted()
        return item
    }

    @Synchronized
    fun deleteNode(id: String): Boolean {
        if (id == _rootNode.value.id || id !in idMap) return false
        val removedIds = collectSubtreeIds(idMap.getValue(id))
        mutateTree { root -> removeNodeFromTree(root, id) }
        for (rid in removedIds) {
            dataCache.remove(rid)
            runCatching { Files.deleteIfExists(rootDir.resolve(rid)) }
        }
        if (_activatedGroupId.value in removedIds) {
            deactivate()
        } else {
            refreshActivatedIfImpacted()
        }
        return true
    }

    @Synchronized
    fun copyToClipboard(id: String) {
        val node = idMap[id] ?: return
        _clipboard.value = ClipboardState("copy", node.id, node.name)
    }

    @Synchronized
    fun cutToClipboard(id: String) {
        val node = idMap[id] ?: return
        if (node.id == _rootNode.value.id) return
        _clipboard.value = ClipboardState("cut", node.id, node.name)
    }

    @Synchronized
    fun pasteInto(targetGroupId: String): MockNode? {
        val clip = _clipboard.value ?: return null
        val source = idMap[clip.nodeId] ?: return null
        val targetParent = idMap[targetGroupId]?.takeIf { it.isGroup } ?: return null
        if (clip.mode == "cut") {
            if (targetParent.id == source.id || isDescendant(source, targetParent.id)) return null
            mutateTree { root ->
                val without = removeNodeFromTree(root, source.id)
                insertChild(without, targetParent.id, source.copy(parentId = targetParent.id))
            }
            _clipboard.value = null
            refreshActivatedIfImpacted()
            return idMap[source.id]
        } else {
            val cloned = deepCloneNode(source, targetParent.id, "${source.name} - copy")
            mutateTree { root -> insertChild(root, targetParent.id, cloned) }
            refreshActivatedIfImpacted()
            return idMap[cloned.id]
        }
    }

    @Synchronized
    fun duplicateNode(id: String): MockNode? {
        val source = idMap[id] ?: return null
        if (source.id == _rootNode.value.id) return null
        val parentId = source.parentId ?: _rootNode.value.id
        val cloned = deepCloneNode(source, parentId, "${source.name} - copy")
        mutateTree { root -> insertChild(root, parentId, cloned) }
        refreshActivatedIfImpacted()
        return idMap[cloned.id]
    }

    @Synchronized
    fun activate(groupId: String): Boolean {
        val group = idMap[groupId] ?: return false
        val collected = collectActivatedItemsWithInheritance(group.id)
        _activatedGroupId.value = group.id
        _activatedGroupName.value = group.name
        _activatedDataItems.value = collected
        return true
    }

    @Synchronized
    fun activateByName(groupName: String): Boolean {
        val match =
            idMap.values.firstOrNull { it.isGroup && it.name.equals(groupName, ignoreCase = true) }
                ?: return false
        return activate(match.id)
    }

    @Synchronized
    fun deactivate() {
        _activatedGroupId.value = null
        _activatedGroupName.value = null
        _activatedDataItems.value = emptyList()
    }

    fun matchFlow(
        flow: FlowRecord,
        strictAndMatching: Boolean,
    ): MockMatchResult? {
        tempMockStore.match(flow, strictAndMatching)?.let { tempData ->
            return MockMatchResult(
                groupId = "tmp_group",
                groupName = "Temporary Mock",
                data = tempData,
                isTempMock = true,
            )
        }
        val activeGroupId = _activatedGroupId.value ?: return null
        val activeGroupName = _activatedGroupName.value ?: activeGroupId
        val items = _activatedDataItems.value
        if (items.isEmpty()) return null

        val flowJson = MatchRules.flowToJsonObject(flow)
        val matched =
            items.firstOrNull { item ->
                MatchRules.match(flowJson, item.rule, strictAndMatching)
            } ?: return null

        return MockMatchResult(
            groupId = activeGroupId,
            groupName = activeGroupName,
            data = matched,
            isTempMock = false,
        )
    }

    fun searchGroupsAndData(
        query: String,
        labelFilter: String? = null,
    ): List<MockNode> {
        val q = query.trim().lowercase()
        val l = labelFilter?.trim()?.lowercase()?.takeIf { it.isNotEmpty() }
        return idMap.values.filter { node ->
            if (node.id == _rootNode.value.id) return@filter false
            val labelMatch = l == null || node.labels.any { it.name.lowercase() == l }
            val textMatch =
                q.isEmpty() ||
                    node.name.lowercase().contains(q) ||
                    node.id.lowercase().contains(q) ||
                    (
                        !node.isGroup && getDataItem(node.id)
                            ?.rule
                            ?.toString()
                            ?.lowercase()
                            ?.contains(q) == true
                    )
            labelMatch && textMatch
        }
    }

    fun checkConflicts(groupId: String): List<ConflictEntry> {
        val items = collectActivatedItemsWithInheritance(groupId)
        return ConflictDetector.detectConflicts(items)
    }

    fun checkActivatedConflicts(): List<ConflictEntry> {
        val items = _activatedDataItems.value
        return ConflictDetector.detectConflicts(items)
    }

    @Synchronized
    fun upsertLabel(label: MockLabel) {
        val list = _labels.value.filterNot { it.name.equals(label.name, ignoreCase = true) }
        _labels.value = list + label
    }

    @Synchronized
    fun deleteLabel(name: String) {
        _labels.value = _labels.value.filterNot { it.name.equals(name, ignoreCase = true) }
        mutateTree { root -> stripLabelFromTree(root, name) }
    }

    private fun collectActivatedItemsWithInheritance(groupId: String): List<MockDataItem> {
        val visitedGroups = linkedSetOf<String>()
        val result = mutableListOf<MockDataItem>()
        var currentGroupId: String? = groupId
        var depth = 0
        while (currentGroupId != null && depth <= MAX_SUPER_DEPTH && currentGroupId !in visitedGroups) {
            visitedGroups += currentGroupId
            val node = idMap[currentGroupId] ?: break
            collectGroupDirectItems(node, result)
            currentGroupId = node.superId
            depth++
        }
        return result
    }

    private fun collectGroupDirectItems(
        node: MockNode,
        out: MutableList<MockDataItem>,
    ) {
        for (child in node.children) {
            when {
                child.isData || child.isJson -> getDataItem(child.id)?.let { out += it }
                child.isGroup -> collectGroupDirectItems(child, out)
            }
        }
    }

    private fun deepCloneNode(
        source: MockNode,
        newParentId: String,
        newName: String,
    ): MockNode {
        val newId = UUID.randomUUID().toString()
        if (!source.isGroup) {
            val orig = getDataItem(source.id) ?: MockDataItem(id = source.id, name = source.name)
            val copied = orig.copy(id = newId, name = newName)
            Files.writeString(rootDir.resolve(newId), json.encodeToString(copied))
            dataCache[newId] = copied
            return source.copy(id = newId, name = newName, parentId = newParentId, children = emptyList())
        }
        val clonedChildren =
            source.children.map { child ->
                deepCloneNode(child, newId, child.name)
            }
        return source.copy(
            id = newId,
            name = newName,
            parentId = newParentId,
            children = clonedChildren,
        )
    }

    private fun refreshActivatedIfImpacted() {
        val active = _activatedGroupId.value ?: return
        if (active in idMap) {
            activate(active)
        }
    }

    private fun mutateTree(transform: (MockNode) -> MockNode) {
        val updated = normalizeTree(transform(_rootNode.value), parentId = null)
        idMap.clear()
        indexTree(updated)
        val resolvedSuperNames = resolveSuperByNames(updated)
        idMap.clear()
        indexTree(resolvedSuperNames)
        _rootNode.value = resolvedSuperNames
        persistTree(resolvedSuperNames)
        refreshLabelsFromTree()
    }

    private fun persistTree(root: MockNode) {
        Files.createDirectories(rootDir)
        Files.writeString(rootDir.resolve(PROP_FILE_NAME), json.encodeToString(root))
    }

    private fun resolveSuperByNames(node: MockNode): MockNode {
        val superName = node.superId?.let { idMap[it]?.name }
        return node.copy(
            superBy = superName,
            children = node.children.map { resolveSuperByNames(it) },
        )
    }

    private fun normalizeTree(
        node: MockNode,
        parentId: String?,
    ): MockNode {
        val sortedChildren =
            node.children
                .map { normalizeTree(it, node.id) }
                .sortedWith(compareBy<MockNode> { !it.isGroup }.thenBy { it.name.lowercase() })
        return node.copy(parentId = parentId, children = sortedChildren)
    }

    private fun indexTree(node: MockNode) {
        idMap[node.id] = node
        node.children.forEach { indexTree(it) }
    }

    private fun insertChild(
        node: MockNode,
        parentId: String,
        child: MockNode,
    ): MockNode {
        if (node.id == parentId) {
            return node.copy(children = node.children + child)
        }
        return node.copy(children = node.children.map { insertChild(it, parentId, child) })
    }

    private fun updateNodeInTree(
        node: MockNode,
        targetId: String,
        updater: (MockNode) -> MockNode,
    ): MockNode {
        if (node.id == targetId) return updater(node)
        return node.copy(children = node.children.map { updateNodeInTree(it, targetId, updater) })
    }

    private fun removeNodeFromTree(
        node: MockNode,
        targetId: String,
    ): MockNode = node.copy(children = node.children.filterNot { it.id == targetId }.map { removeNodeFromTree(it, targetId) })

    private fun stripLabelFromTree(
        node: MockNode,
        labelName: String,
    ): MockNode =
        node.copy(
            labels = node.labels.filterNot { it.name.equals(labelName, ignoreCase = true) },
            children = node.children.map { stripLabelFromTree(it, labelName) },
        )

    private fun collectSubtreeIds(node: MockNode): Set<String> {
        val set = linkedSetOf(node.id)
        node.children.forEach { set += collectSubtreeIds(it) }
        return set
    }

    private fun isDescendant(
        ancestor: MockNode,
        candidateId: String,
    ): Boolean = ancestor.children.any { it.id == candidateId || isDescendant(it, candidateId) }

    private fun refreshLabelsFromTree() {
        val known = linkedMapOf<String, MockLabel>()
        _labels.value.forEach { known[it.name] = it }
        idMap.values.flatMap { it.labels }.forEach { known.putIfAbsent(it.name, it) }
        _labels.value = known.values.toList()
    }

    private fun defaultRoot(): MockNode =
        MockNode(
            id = UUID.randomUUID().toString(),
            name = "$",
            type = "group",
            parentId = null,
            children = emptyList(),
        )

    private fun defaultLabels(): List<MockLabel> =
        listOf(
            MockLabel("Checkout", "#10B981", "Payment and cart flows"),
            MockLabel("Auth", "#6366F1", "Session and token mocks"),
            MockLabel("Error Cases", "#F43F5E", "4xx/5xx negative scenarios"),
            MockLabel("Smoke", "#F59E0B", "Core release smoke checks"),
        )

    fun seedStarterGroupIfEmpty() {
        if (_rootNode.value.children.isNotEmpty()) return
        val group =
            addGroup(
                name = "Mobile Starter Mocks",
                labels = listOf(MockLabel("Smoke", "#F59E0B", "Core release smoke checks")),
            )
        addData(
            parentId = group.id,
            item =
                MockDataItem(
                    id = UUID.randomUUID().toString(),
                    name = "GET /api/v1/feed/home",
                    rule =
                        buildJsonObject {
                            put("request.url", JsonPrimitive("/api/v1/feed/home"))
                            put("request.method", JsonPrimitive("^GET$"))
                        },
                    request =
                        MockRequestSpec(
                            url = "https://api.example.com/api/v1/feed/home",
                            method = "GET",
                        ),
                    response =
                        MockResponseSpec(
                            code = 200,
                            headers =
                                mapOf(
                                    "Content-Type" to "application/json",
                                    "Cache-Control" to "no-cache",
                                ),
                            data =
                                """
                                {
                                  "code": 0,
                                  "requestId": "{{uuid}}",
                                  "serverTime": "{{now}}",
                                  "items": [
                                    { "id": 101, "title": "Featured Deal", "price": 24.90, "badge": "HOT" },
                                    { "id": 102, "title": "Express Delivery", "price": 9.50, "badge": "NEW" }
                                  ]
                                }
                                """.trimIndent(),
                        ),
                ),
        )
        addData(
            parentId = group.id,
            item =
                MockDataItem(
                    id = UUID.randomUUID().toString(),
                    name = "POST /api/v1/auth/session",
                    rule =
                        buildJsonObject {
                            put(
                                "must",
                                buildJsonObject {
                                    put(
                                        "match",
                                        buildJsonObject {
                                            put("request.url", JsonPrimitive("/api/v1/auth/session"))
                                            put("request.method", JsonPrimitive("^POST$"))
                                        },
                                    )
                                },
                            )
                            put(
                                "must_not",
                                buildJsonObject {
                                    put(
                                        "match",
                                        buildJsonObject {
                                            put("request.url", JsonPrimitive("logout"))
                                        },
                                    )
                                },
                            )
                        },
                    request =
                        MockRequestSpec(
                            url = "https://api.example.com/api/v1/auth/session",
                            method = "POST",
                            data = """{"device":"iOS-18"}""",
                        ),
                    response =
                        MockResponseSpec(
                            code = 200,
                            headers = mapOf("Content-Type" to "application/json"),
                            data =
                                """
                                {
                                  "authenticated": true,
                                  "token": "kokako-demo-token-{{timestamp}}",
                                  "expiresIn": 3600
                                }
                                """.trimIndent(),
                        ),
                ),
        )
    }
}

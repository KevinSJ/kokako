package dev.kokako.store

import dev.kokako.model.EventDbInfo
import dev.kokako.model.EventRecord
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.UUID
import java.util.concurrent.CopyOnWriteArrayList

typealias EventSubscriber = (EventRecord) -> Unit

class EventBus(
    private val database: EventDatabase,
) {
    private val _stream = MutableSharedFlow<EventRecord>(extraBufferCapacity = 256)
    val stream: SharedFlow<EventRecord> = _stream.asSharedFlow()

    private val _recentEvents = MutableStateFlow<List<EventRecord>>(database.query(page = 0, pageSize = 200).events)
    val recentEvents: StateFlow<List<EventRecord>> = _recentEvents.asStateFlow()

    private val _channels = MutableStateFlow(database.listChannels())
    val channels: StateFlow<List<String>> = _channels.asStateFlow()

    private val _dbInfo = MutableStateFlow(database.info())
    val dbInfo: StateFlow<EventDbInfo> = _dbInfo.asStateFlow()

    private val subscribers = CopyOnWriteArrayList<Pair<String?, EventSubscriber>>()

    fun subscribe(
        channel: String? = null,
        handler: EventSubscriber,
    ): () -> Unit {
        val entry = channel to handler
        subscribers += entry
        return { subscribers.remove(entry) }
    }

    fun emit(
        channel: String,
        content: String,
        summary: String = "",
        timestamp: Double = System.currentTimeMillis() / 1000.0,
    ): EventRecord {
        val record =
            EventRecord(
                eventId = UUID.randomUUID().toString(),
                channel = channel,
                content = content,
                summary = summary.ifBlank { content.take(160) },
                timestamp = timestamp,
            )
        val persisted = database.insert(record)
        _stream.tryEmit(persisted)

        val current = _recentEvents.value
        _recentEvents.value = (listOf(persisted) + current).take(300)

        if (channel !in _channels.value) {
            _channels.value = database.listChannels()
        }
        _dbInfo.value = database.info()

        for ((targetChannel, handler) in subscribers) {
            if (targetChannel == null || targetChannel == "*" || targetChannel == channel) {
                runCatching { handler(persisted) }
            }
        }
        return persisted
    }

    fun query(
        channels: List<String> = emptyList(),
        search: String = "",
        page: Int = 0,
        pageSize: Int = 50,
    ): EventPage = database.query(channels, search, page, pageSize)

    fun findByEventId(eventId: String): EventRecord? = database.getByEventId(eventId)

    fun clearAll() {
        database.clearAll()
        _recentEvents.value = emptyList()
        _channels.value = database.listChannels()
        _dbInfo.value = database.info()
    }
}

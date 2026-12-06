package dev.kokako.store

import dev.kokako.model.NoticeItem
import dev.kokako.model.NoticeLevel
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharedFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import java.util.UUID

/**
 * Manages grouped notifications and muted ("NotRemind") alerts, matching Lyrebird's NoticeCenter.
 */
class NoticeCenter {
    private val _notices = MutableStateFlow<List<NoticeItem>>(emptyList())
    val notices: StateFlow<List<NoticeItem>> = _notices.asStateFlow()

    private val _alerts = MutableSharedFlow<NoticeItem>(extraBufferCapacity = 32)
    val alerts: SharedFlow<NoticeItem> = _alerts.asSharedFlow()

    @Synchronized
    fun addNotice(
        title: String,
        message: String,
        sender: String = "Checker",
        level: NoticeLevel = NoticeLevel.WARNING,
        flowId: String? = null,
    ): NoticeItem {
        val now = System.currentTimeMillis() / 1000.0
        val existing = _notices.value.firstOrNull { it.title == title }
        val updated =
            if (existing != null) {
                val next =
                    existing.copy(
                        message = message,
                        count = existing.count + 1,
                        timestamp = now,
                        level = level,
                        flowId = flowId ?: existing.flowId,
                    )
                _notices.value = listOf(next) + _notices.value.filterNot { it.id == existing.id }
                next
            } else {
                val created =
                    NoticeItem(
                        id = UUID.randomUUID().toString(),
                        title = title,
                        message = message,
                        sender = sender,
                        level = level,
                        count = 1,
                        alert = true,
                        timestamp = now,
                        flowId = flowId,
                    )
                _notices.value = listOf(created) + _notices.value
                created
            }
        if (updated.alert) {
            _alerts.tryEmit(updated)
        }
        return updated
    }

    @Synchronized
    fun setAlertStatus(
        id: String,
        alert: Boolean,
    ) {
        _notices.value =
            _notices.value.map {
                if (it.id == id) it.copy(alert = alert) else it
            }
    }

    @Synchronized
    fun removeNotice(id: String) {
        _notices.value = _notices.value.filterNot { it.id == id }
    }

    @Synchronized
    fun clearAll() {
        _notices.value = emptyList()
    }
}

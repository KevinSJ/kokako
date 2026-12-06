package dev.kokako.proxy

import dev.kokako.model.BandwidthPreset
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asStateFlow

class BandwidthThrottler {
    private val _preset = MutableStateFlow(BandwidthPreset.UNLIMITED)
    val preset: StateFlow<BandwidthPreset> = _preset.asStateFlow()

    fun setPreset(preset: BandwidthPreset) {
        _preset.value = preset
    }

    fun setByName(name: String): Boolean {
        val found = BandwidthPreset.byName(name) ?: return false
        _preset.value = found
        return true
    }

    fun computeDelayMs(byteCount: Int): Long {
        val kbps = _preset.value.bandwidthKbps
        if (kbps <= 0 || byteCount <= 0) return 0L
        val bytesPerSec = kbps * 1024.0
        return ((byteCount / bytesPerSec) * 1000.0).toLong().coerceIn(0L, 15_000L)
    }

    fun applyThrottleBlocking(byteCount: Int) {
        val delayMs = computeDelayMs(byteCount)
        if (delayMs > 0L) {
            runCatching { Thread.sleep(delayMs) }
        }
    }
}

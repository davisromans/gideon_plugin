package com.davintech.gideon_p2p_plugin

import io.flutter.plugin.common.EventChannel
import kotlinx.coroutines.*
import kotlinx.coroutines.flow.StateFlow

class StreamHandler<T>(
    private val flow: StateFlow<T>,
    private val scope: CoroutineScope,
    private val transform: (T) -> Any? = { it }
) : EventChannel.StreamHandler {

    private var job: Job? = null

    override fun onListen(arguments: Any?, events: EventChannel.EventSink?) {
        if (events == null) return
        job = scope.launch {
            flow.collect { value ->
                withContext(Dispatchers.Main) {
                    try {
                        events.success(transform(value))
                    } catch (e: Exception) {
                        events.error("STREAM_ERROR", "Error sending data to Flutter: ${e.message}", null)
                    }
                }
            }
        }
    }

    override fun onCancel(arguments: Any?) {
        job?.cancel()
        job = null
    }
}
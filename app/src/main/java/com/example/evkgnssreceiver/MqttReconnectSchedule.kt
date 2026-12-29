package com.example.evkgnssreceiver

internal class MqttReconnectSchedule(
    private val postDelayed: (Runnable, Long) -> Unit,
    private val removeCallbacks: (Runnable) -> Unit,
    retry: () -> Unit
) {
    private val retryTask = Runnable { retry() }

    fun schedule() {
        reset()
        postDelayed(retryTask, RETRY_DELAY_MS)
    }

    fun reset() {
        removeCallbacks(retryTask)
    }

    companion object {
        const val RETRY_DELAY_MS = 2_000L
    }
}

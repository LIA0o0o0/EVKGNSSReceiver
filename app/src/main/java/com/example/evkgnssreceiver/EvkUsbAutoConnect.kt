package com.example.evkgnssreceiver

internal class EvkUsbAutoConnect(initiallyEnabled: Boolean) {
    enum class Action { CONNECT, REQUEST_PERMISSION }

    var enabled = initiallyEnabled
        private set

    var deviceName: String? = null
        private set

    private var permissionRequested = false
    private var permissionToken: Long? = null
    private var permissionRequestAtMs = 0L
    private var nextConnectAtMs = 0L

    fun setEnabled(enabled: Boolean, nowMs: Long) {
        if (this.enabled == enabled) return
        this.enabled = enabled
        resetAttempt(nowMs)
    }

    fun observeDevice(name: String?, nowMs: Long): Boolean {
        if (deviceName == name) return false
        deviceName = name
        resetAttempt(nowMs)
        return true
    }

    fun nextAction(hasPermission: Boolean, nowMs: Long): Action? {
        if (!enabled || deviceName == null) return null
        if (hasPermission) {
            if (nowMs < nextConnectAtMs) return null
            permissionToken = null
            nextConnectAtMs = nowMs + 2_000
            return Action.CONNECT
        }
        if (permissionRequested || nowMs < permissionRequestAtMs) return null
        permissionRequested = true
        return Action.REQUEST_PERMISSION
    }

    fun beginPermissionRequest(token: Long) {
        permissionToken = token
    }

    fun finishPermissionRequest(token: Long): Boolean {
        if (permissionToken != token) return false
        permissionToken = null
        return true
    }

    private fun resetAttempt(nowMs: Long) {
        permissionRequested = false
        permissionToken = null
        // 讓 Android 優先處理裝置插入與預設 App，再補做顯式授權。
        permissionRequestAtMs = nowMs + 1_000
        nextConnectAtMs = nowMs
    }
}

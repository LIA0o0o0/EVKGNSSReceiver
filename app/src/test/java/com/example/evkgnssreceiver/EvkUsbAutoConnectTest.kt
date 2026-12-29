package com.example.evkgnssreceiver

import org.junit.Assert.assertEquals
import org.junit.Assert.assertFalse
import org.junit.Assert.assertNull
import org.junit.Assert.assertTrue
import org.junit.Test

class EvkUsbAutoConnectTest {
    @Test
    fun connectsWithDefaultPermissionAndRetriesAfterReplug() {
        val usb = EvkUsbAutoConnect(initiallyEnabled = true)
        assertNull(usb.nextAction(hasPermission = true, nowMs = 0))
        usb.observeDevice("evk-1", nowMs = 10)
        assertEquals(EvkUsbAutoConnect.Action.CONNECT, usb.nextAction(hasPermission = true, nowMs = 10))
        assertNull(usb.nextAction(hasPermission = true, nowMs = 500))

        usb.observeDevice(null, nowMs = 600)
        usb.observeDevice("evk-2", nowMs = 700)
        assertEquals(EvkUsbAutoConnect.Action.CONNECT, usb.nextAction(hasPermission = true, nowMs = 700))
    }

    @Test
    fun asksOnlyOncePerAttachmentAndIgnoresLatePermissionResponses() {
        val usb = EvkUsbAutoConnect(initiallyEnabled = true)
        usb.observeDevice("evk-1", nowMs = 0)
        assertNull(usb.nextAction(hasPermission = false, nowMs = 500))
        assertEquals(EvkUsbAutoConnect.Action.REQUEST_PERMISSION, usb.nextAction(hasPermission = false, nowMs = 1_000))
        usb.beginPermissionRequest(1)
        assertTrue(usb.finishPermissionRequest(1))
        assertNull(usb.nextAction(hasPermission = false, nowMs = 3_000))

        usb.observeDevice("evk-2", nowMs = 4_000)
        assertEquals(EvkUsbAutoConnect.Action.REQUEST_PERMISSION, usb.nextAction(hasPermission = false, nowMs = 5_000))
        usb.beginPermissionRequest(2)
        assertFalse(usb.finishPermissionRequest(1))
        assertTrue(usb.finishPermissionRequest(2))
        assertEquals(EvkUsbAutoConnect.Action.CONNECT, usb.nextAction(hasPermission = true, nowMs = 5_001))
    }

    @Test
    fun manualDisconnectSuppressesAutoConnectUntilResumed() {
        val usb = EvkUsbAutoConnect(initiallyEnabled = true)
        usb.observeDevice("evk-1", nowMs = 0)
        assertEquals(EvkUsbAutoConnect.Action.REQUEST_PERMISSION, usb.nextAction(hasPermission = false, nowMs = 1_000))
        usb.beginPermissionRequest(3)
        usb.setEnabled(false, nowMs = 1_100)
        assertFalse(usb.finishPermissionRequest(3))
        usb.observeDevice("evk-2", nowMs = 1_200)
        assertNull(usb.nextAction(hasPermission = true, nowMs = 2_000))

        usb.setEnabled(true, nowMs = 2_100)
        assertEquals(EvkUsbAutoConnect.Action.CONNECT, usb.nextAction(hasPermission = true, nowMs = 2_100))
    }
}

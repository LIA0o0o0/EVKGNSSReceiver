package com.example.evkgnssreceiver

import android.content.Context
import android.os.Build
import android.os.ParcelFileDescriptor
import android.os.PowerManager
import android.view.View
import androidx.test.core.app.ActivityScenario
import androidx.test.platform.app.InstrumentationRegistry
import org.json.JSONObject
import org.junit.Assert.*
import org.junit.Assume.assumeTrue
import org.junit.Test
import java.io.DataInputStream
import java.net.InetAddress
import java.net.ServerSocket
import java.net.Socket
import java.util.concurrent.LinkedBlockingQueue
import java.util.concurrent.TimeUnit
import kotlin.concurrent.thread

/** Opt-in on a disposable emulator only. Uses no outside broker or real GNSS credentials. */
class BackgroundMeasurementTest {
    private val instrumentation = InstrumentationRegistry.getInstrumentation()
    private val context = instrumentation.targetContext

    @Test fun screenOffAndBackgroundKeepRecordingAndReconnectMqtt() {
        assumeTrue(Build.HARDWARE.startsWith("ranchu") &&
            InstrumentationRegistry.getArguments().getString("disposableEmulator") == "true")
        val prefs = context.getSharedPreferences("MainActivity", Context.MODE_PRIVATE)
        val original = MqttSettingsStore.load(context)
        val remember = MqttSettingsStore.isPasswordRemembered(context)
        val settings = prefs.all
        val messages = LinkedBlockingQueue<Pair<Int, JSONObject>>()
        val broker = ServerSocket(0, 2, InetAddress.getByName("127.0.0.1"))
        try {
            MqttSettingsStore.save(context, MqttSettings("127.0.0.1", broker.localPort, "test", "test"), false)
            prefs.edit().putBoolean("use_phone_gps", true)
                .putBoolean("local_include_gps", false)
                .putString("measurement_mode", "LIVE_AND_LOCAL")
                .putBoolean("mqtt_auto_reconnect", false).commit()
            // Drop the first socket after its PUBACK, then accept a new connection.
            thread(isDaemon = true) {
                for (connection in 1..2) {
                    broker.accept().use { socket ->
                        runCatching { receive(socket, connection, messages) }
                    }
                }
            }
            ActivityScenario.launch(MainActivity::class.java).use { scenario ->
                scenario.onActivity { it.findViewById<View>(R.id.backgroundMeasurement).performClick() }
                waitUntil { MeasurementSession.current?.backgroundActive == true }
                scenario.onActivity {
                    it.findViewById<View>(R.id.mqttToggleButton).performClick()
                    it.findViewById<View>(R.id.localRecordButton).performClick()
                }
                val first = messages.poll(25, TimeUnit.SECONDS) ?: error("No live publish")
                assertEquals(1, first.first)
                shell("input keyevent KEYCODE_HOME")
                shell("input keyevent KEYCODE_SLEEP")
                val power = context.getSystemService(PowerManager::class.java)!!
                waitUntil { !power.isInteractive }
                messages.clear()
                val second = messages.poll(25, TimeUnit.SECONDS) ?: error("No publish after disconnect")
                val third = messages.poll(10, TimeUnit.SECONDS) ?: error("Sampling stopped")
                assertEquals(2, second.first)
                assertEquals("ANDROID_CELLULAR", third.second.getString("source"))
                assertNotEquals(second.second.getString("record_id"), third.second.getString("record_id"))
                assertFalse(power.isInteractive)
                LocalMeasurementStore(context).use { store ->
                    waitUntil {
                        store.readableDatabase.rawQuery(
                            "SELECT count(*) FROM measurements WHERE sent=1 AND payload LIKE ?",
                            arrayOf("%" + third.second.getString("record_id") + "%")
                        ).use { it.moveToFirst() && it.getInt(0) == 1 }
                    }
                }
                shell("input keyevent KEYCODE_WAKEUP")
                shell("wm dismiss-keyguard")
                shell("am start -n " + context.packageName + "/.MainActivity")
                scenario.recreate()
                scenario.onActivity {
                    assertTrue(it.findViewById<android.widget.CompoundButton>(R.id.backgroundMeasurement).isChecked)
                    assertEquals("停止記錄", it.findViewById<android.widget.TextView>(R.id.localRecordButton).text.toString())
                    it.findViewById<View>(R.id.localRecordButton).performClick()
                    it.disableBackground()
                }
                waitUntil { MeasurementSession.current?.backgroundActive == false }
            }
        } finally {
            shell("input keyevent KEYCODE_WAKEUP")
            shell("wm dismiss-keyguard")
            context.stopService(android.content.Intent(context, MeasurementService::class.java))
            broker.close()
            MqttSettingsStore.save(context, original, remember)
            val edit = prefs.edit()
            for (key in listOf("measurement_mode", "local_include_gps", "use_phone_gps", "mqtt_auto_reconnect")) {
                when (val old = settings[key]) {
                    is Boolean -> edit.putBoolean(key, old)
                    is String -> edit.putString(key, old)
                    else -> edit.remove(key)
                }
            }
            edit.commit()
        }
    }

    private fun waitUntil(condition: () -> Boolean) {
        repeat(100) {
            var ready = false
            instrumentation.runOnMainSync { ready = condition() }
            if (ready) return
            Thread.sleep(100)
        }
        error("Timed out")
    }

    private fun shell(command: String) {
        ParcelFileDescriptor.AutoCloseInputStream(instrumentation.uiAutomation.executeShellCommand(command))
            .use { it.readBytes() }
    }

    private fun receive(socket: Socket, connection: Int, messages: LinkedBlockingQueue<Pair<Int, JSONObject>>) {
        val input = DataInputStream(socket.getInputStream())
        val output = socket.getOutputStream()
        while (true) {
            val type = input.readUnsignedByte() shr 4
            var length = 0
            var shift = 0
            do {
                val n = input.readUnsignedByte()
                length += (n and 127) shl shift
                shift += 7
            } while (n >= 128)
            val data = ByteArray(length)
            input.readFully(data)
            when (type) {
                1 -> output.write(byteArrayOf(32, 2, 0, 0))
                3 -> {
                    val id = 2 + (data[0].toInt() and 255) * 256 + (data[1].toInt() and 255)
                    output.write(byteArrayOf(64, 2, data[id], data[id + 1]))
                    messages.add(connection to JSONObject(String(data, id + 2, length - id - 2, Charsets.UTF_8)))
                    if (connection == 1) return
                }
                12 -> output.write(byteArrayOf(0xd0.toByte(), 0))
                14 -> return
            }
        }
    }
}

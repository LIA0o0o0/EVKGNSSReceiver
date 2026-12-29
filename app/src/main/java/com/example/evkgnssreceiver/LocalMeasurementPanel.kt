package com.example.evkgnssreceiver

import android.content.Context
import android.database.sqlite.SQLiteException
import android.os.Handler
import android.os.Looper
import android.os.SystemClock
import android.util.Log
import android.widget.RadioGroup
import android.widget.TextView
import androidx.appcompat.app.AppCompatActivity
import com.google.android.material.button.MaterialButton
import com.google.android.material.dialog.MaterialAlertDialogBuilder
import com.google.android.material.materialswitch.MaterialSwitch
import org.json.JSONObject
import java.time.Instant
import java.util.UUID
import java.util.concurrent.ExecutionException
import java.util.concurrent.ScheduledThreadPoolExecutor
import java.util.concurrent.TimeUnit
import java.util.concurrent.TimeoutException
import java.util.concurrent.atomic.AtomicInteger

internal class LocalMeasurementPanel(
    context: Context,
    private val preferences: android.content.SharedPreferences,
    private val mqtt: MqttPublisher,
    private val cellular: CellularSignalMonitor,
    initiallyUsingPhoneGps: Boolean,
    private val onCaptureChanged: () -> Unit,
    private val onSample: (String) -> Unit
) {
    private enum class Mode(val buttonId: Int) {
        LIVE(R.id.measurementLive),
        LOCAL_ONLY(R.id.measurementLocalOnly),
        LIVE_AND_LOCAL(R.id.measurementLiveAndLocal)
    }

    private val store = LocalMeasurementStore(context)
    private val io = ScheduledThreadPoolExecutor(1).apply {
        removeOnCancelPolicy = true
        setExecuteExistingDelayedTasksAfterShutdownPolicy(false)
    }
    private val handler = Handler(Looper.getMainLooper())
    private var controls: Controls? = null
    val summary: String get() = when {
        storageFailed -> "本機寫入失敗"
        !isRecording -> "本機未記錄"
        else -> "待補傳 ${counts?.pending ?: 0} 筆"
    }

    fun attach(activity: AppCompatActivity) {
        controls = Controls(activity)
        refresh()
    }

    fun detach() {
        controls = null
    }

    private inner class Controls(private val activity: AppCompatActivity) {
        val modePicker = activity.findViewById<RadioGroup>(R.id.measurementMode)
        private val includeGps = activity.findViewById<MaterialSwitch>(R.id.includeGpsSwitch)
        private val gpsHint = activity.findViewById<TextView>(R.id.localGpsHint)
        private val recordButton = activity.findViewById<MaterialButton>(R.id.localRecordButton)
        private val uploadButton = activity.findViewById<MaterialButton>(R.id.localUploadButton)
        private val clearSentButton = activity.findViewById<MaterialButton>(R.id.localClearSentButton)
        private val clearAllButton = activity.findViewById<MaterialButton>(R.id.localClearAllButton)
        private val status = activity.findViewById<TextView>(R.id.localMeasurementStatus)

        init {
            modePicker.check(mode.buttonId)
            bindPhoneGpsSwitch()
            modePicker.setOnCheckedChangeListener { _, checkedId ->
                Mode.entries.firstOrNull { it.buttonId == checkedId }?.let(::setMode)
            }
            recordButton.setOnClickListener {
                if (isRecording || (mode != Mode.LIVE && !isBusy)) setRecording(!isRecording)
            }
            uploadButton.setOnClickListener { startReplay() }
            clearSentButton.setOnClickListener { confirmClear(MeasurementClearScope.ACKNOWLEDGED) }
            clearAllButton.setOnClickListener { confirmClear(MeasurementClearScope.ALL) }
        }

        fun bindPhoneGpsSwitch() {
            val key = if (usingPhoneGps) "local_include_gps" else "local_include_phone_gps_with_evk"
            includeGps.setOnCheckedChangeListener(null)
            includePhoneGps = preferences.getBoolean(key, usingPhoneGps)
            includeGps.isChecked = includePhoneGps
            includeGps.setOnCheckedChangeListener { _, enabled ->
                includePhoneGps = enabled
                preferences.edit().putBoolean(key, enabled).apply()
                restartSignalSampling()
                refresh()
            }
            gpsHint.text = if (usingPhoneGps) {
                "關閉時只記錄行動訊號與量測時間。讀取行動訊號仍需精確位置權限。"
            } else {
                "EVK 定位會照常收錄。開啟時，同一筆資料會附上手機 GPS。"
            }
        }

        private fun confirmClear(scope: MeasurementClearScope) {
            if (!canClear(scope)) return
            val clearingAll = scope == MeasurementClearScope.ALL
            MaterialAlertDialogBuilder(activity)
                .setTitle(if (clearingAll) "清除全部本機資料？" else "清除已補傳資料？")
                .setMessage(
                    if (clearingAll) {
                        "手機上的所有本機記錄都會刪除，包含尚未補傳的資料。清除後，未補傳的記錄將無法再送出。"
                    } else {
                        "會刪除手機上已收到 MQTT 確認的記錄，待補傳的資料會保留。"
                    }
                )
                .setNegativeButton("取消", null)
                .setPositiveButton(if (clearingAll) "清除全部" else "清除已補傳") { _, _ ->
                    clearLocalMeasurements(scope)
                }
                .show()
        }

        fun refresh() {
            for (index in 0 until modePicker.childCount) {
                modePicker.getChildAt(index).isEnabled = !isRecording && !isBusy
            }
            includeGps.isEnabled = mode != Mode.LIVE && !clearing
            recordButton.isEnabled = mode != Mode.LIVE && !isBusy
            recordButton.text = if (isRecording) "停止記錄" else "開始記錄"
            uploadButton.isEnabled = canManageRecords && (counts?.pending ?: 0) > 0
            uploadButton.text = if (uploading) "補傳中…" else "補傳 MQTT"
            clearSentButton.isEnabled = canClear(MeasurementClearScope.ACKNOWLEDGED)
            clearAllButton.isEnabled = canClear(MeasurementClearScope.ALL)
            val message = when {
                clearing -> "正在清除本機資料…"
                storageFailed -> "本機資料庫寫入失敗，請檢查儲存空間。"
                uploading -> "正在補傳，等待 MQTT 確認。"
                !isRecording && awaitingLiveConfirmations.get() > 0 -> "等待最後幾筆即時傳送的 MQTT 確認。"
                isRecording && isLiveAndLocal -> when {
                    !mqtt.isConnected() -> "記錄中，MQTT 未連線，資料會保留待補傳。"
                    samplesWithoutPosition -> "每 2 秒收錄一次訊號，存檔後傳送 MQTT。"
                    else -> "記錄中，存檔後即時傳送 MQTT。"
                }
                samplesWithoutPosition -> "記錄中，每 2 秒收錄一次訊號。"
                isRecording -> "記錄中，收錄所選來源的定位與訊號。"
                operationStatus.isNotEmpty() -> operationStatus
                mode == Mode.LIVE -> "即時回傳模式"
                isLiveAndLocal -> "按「開始記錄」後，資料會先存手機再傳送。"
                else -> "只存手機，等待開始記錄。"
            }
            val snapshot = counts
            status.text = if (snapshot == null) message
            else "$message\n待補傳 ${snapshot.pending} 筆｜MQTT 已確認 ${snapshot.sent} 筆"
        }
    }

    fun refresh() { controls?.refresh() }

    @Volatile
    private var mode = preferences.getString("measurement_mode", null).let { savedMode ->
        Mode.entries.firstOrNull { it.name == savedMode }
            ?: if (preferences.getBoolean("local_only", false)) Mode.LOCAL_ONLY else Mode.LIVE
    }

    @Volatile
    var isRecording = false
        private set

    private val awaitingLiveConfirmations = AtomicInteger(0)

    private var usingPhoneGps = initiallyUsingPhoneGps

    @Volatile
    private var includePhoneGps = false

    @Volatile
    private var captureActive = false

    @Volatile
    private var closed = false

    @Volatile
    private var uploading = false

    @Volatile
    private var clearing = false

    @Volatile
    private var counts: LocalMeasurementStore.Counts? = null

    @Volatile
    private var storageFailed = false

    @Volatile
    private var operationStatus = ""

    private val isBusy: Boolean
        get() = uploading || clearing

    val isLocalOnly: Boolean
        get() = mode == Mode.LOCAL_ONLY

    val isLiveAndLocal: Boolean
        get() = mode == Mode.LIVE_AND_LOCAL

    val canResumeLive: Boolean
        get() = !closed && isLocalOnly && !isRecording && !isBusy

    private val canManageRecords: Boolean
        get() = !closed && !isRecording && !isBusy && awaitingLiveConfirmations.get() == 0

    val samplesWithoutPosition: Boolean
        get() = captureActive && isRecording && usingPhoneGps && !includePhoneGps && !storageFailed

    val samplesSupplementalPhoneGps: Boolean
        get() = captureActive && isRecording && !usingPhoneGps && includePhoneGps && !storageFailed

    private val cellularTick = object : Runnable {
        override fun run() {
            if (!samplesWithoutPosition) return
            val sampleTime = Instant.now().toString()
            val elapsedMs = SystemClock.elapsedRealtime()
            save(
                JSONObject()
                    .put("schema_version", "1.0")
                    .put("source", "ANDROID_CELLULAR")
                    .put("received_at_utc", sampleTime)
                    .put("cellular", cellular.jsonAt(elapsedMs))
            )
            handler.postDelayed(this, 2_000L)
        }
    }

    init {
        io.execute {
            try {
                counts = store.counts()
            } catch (error: SQLiteException) {
                reportStorageError(error)
            }
        }
    }

    fun resumeLive() {
        if (canResumeLive) controls?.modePicker?.check(Mode.LIVE.buttonId)
    }

    @Synchronized
    fun setPositionSource(phone: Boolean) {
        usingPhoneGps = phone
        controls?.bindPhoneGpsSwitch()
        restartSignalSampling()
        refresh()
    }

    @Synchronized
    private fun setMode(next: Mode) {
        mode = next
        preferences.edit().putString("measurement_mode", next.name).apply()
        operationStatus = ""
        restartSignalSampling()
        refresh()
    }

    @Synchronized
    fun setRecording(recording: Boolean) {
        isRecording = recording
        if (recording) {
            storageFailed = false
            operationStatus = ""
        }
        restartSignalSampling()
        refresh()
    }

    @Synchronized
    fun setCaptureActive(visible: Boolean) {
        captureActive = visible
        restartSignalSampling()
    }

    private fun restartSignalSampling() {
        handler.removeCallbacks(cellularTick)
        onCaptureChanged()
        if (samplesWithoutPosition) handler.post(cellularTick)
    }

    /** Returns true when this mode handles the sample through the local database. */
    @Synchronized
    fun recordPosition(
        json: JSONObject,
        isPhoneFix: Boolean,
        sampleElapsedMs: Long,
        phoneSample: PhoneGpsSample?
    ): Boolean {
        if (mode == Mode.LIVE) return false
        val includePhone = includePhoneGps
        if (isRecording && captureActive && (!isPhoneFix || includePhone)) {
            if (!isPhoneFix && includePhone) {
                val phoneFields = phoneSample?.fieldsAt(sampleElapsedMs)
                json.put("phone_gps", if (phoneFields == null) JSONObject.NULL else JSONObject(phoneFields))
            }
            save(json)
        }
        return true
    }

    @Synchronized
    private fun save(json: JSONObject) {
        if (closed || storageFailed) return
        json.put("record_id", UUID.randomUUID().toString())
        val payload = json.toString()
        onSample(json.toString(2))
        val sendLive = isLiveAndLocal && mqtt.isConnected() && awaitingLiveConfirmations.get() < 32
        if (sendLive) awaitingLiveConfirmations.incrementAndGet()
        io.execute {
            var waitingForAck = false
            try {
                if (storageFailed) return@execute
                val previous = counts ?: store.counts()
                val row = store.append(payload)
                counts = previous.copy(pending = previous.pending + 1)
                // Only the payload already committed to SQLite may be sent.
                if (sendLive) waitingForAck = publishSaved(row)
            } catch (error: SQLiteException) {
                reportStorageError(error)
            } finally {
                if (sendLive && !waitingForAck) awaitingLiveConfirmations.decrementAndGet()
            }
        }
    }

    @Synchronized
    private fun publishSaved(row: PendingMeasurement): Boolean {
        if (closed || !mqtt.isConnected()) return false
        val confirmation = mqtt.publishJson(row.payload)
        val timeout = io.schedule({ awaitingLiveConfirmations.decrementAndGet() }, 15, TimeUnit.SECONDS)
        confirmation.whenComplete { acknowledged, _ ->
            synchronized(this) {
                if (!closed) io.execute {
                    if (!timeout.cancel(false)) return@execute
                    try {
                        if (acknowledged == true) markAcknowledged(row)
                    } catch (error: SQLiteException) {
                        reportStorageError(error)
                    } finally {
                        awaitingLiveConfirmations.decrementAndGet()
                    }
                }
            }
        }
        return true
    }

    private fun markAcknowledged(row: PendingMeasurement) {
        if (store.acknowledge(row)) {
            counts?.let { counts = it.copy(pending = it.pending - 1, sent = it.sent + 1) }
        }
    }

    private fun startReplay() {
        if (!canManageRecords || (counts?.pending ?: 0) == 0L) return
        if (!mqtt.isConnected()) {
            operationStatus = "請先連線 MQTT，再按補傳。"
            refresh()
            return
        }
        uploading = true
        operationStatus = ""
        refresh()
        io.execute {
            try {
                val complete = replayMeasurements(
                    next = { if (closed) null else store.nextPending() },
                    publish = ::publishAndWait,
                    acknowledge = ::markAcknowledged
                )
                operationStatus = if (complete) "本機待補傳資料已送出。"
                else "補傳中斷，待補傳資料已保留。"
            } catch (error: SQLiteException) {
                reportStorageError(error)
            } finally {
                uploading = false
            }
        }
    }

    private fun canClear(scope: MeasurementClearScope): Boolean {
        val snapshot = counts ?: return false
        if (!canManageRecords) return false
        return when (scope) {
            MeasurementClearScope.ACKNOWLEDGED -> snapshot.sent > 0
            MeasurementClearScope.ALL -> snapshot.sent + snapshot.pending > 0
        }
    }


    private fun clearLocalMeasurements(scope: MeasurementClearScope) {
        if (!canClear(scope)) return
        clearing = true
        operationStatus = ""
        refresh()
        io.execute {
            try {
                val removed = store.clear(scope)
                counts = store.counts()
                storageFailed = false
                operationStatus = "已清除 $removed 筆本機資料。"
                if (removed > 0) {
                    try {
                        store.compact()
                    } catch (error: SQLiteException) {
                        Log.w("EVK_LOCAL", "Could not compact the local measurement database", error)
                        operationStatus = "已清除 $removed 筆，釋出的資料庫空間會留供後續記錄使用。"
                    }
                }
            } catch (error: SQLiteException) {
                Log.e("EVK_LOCAL", "Could not clear local measurements", error)
                operationStatus = "清除本機資料失敗，請稍後重試。"
            } finally {
                clearing = false
            }
        }
    }

    private fun publishAndWait(payload: String): Boolean = try {
        mqtt.publishJson(payload).get(15, TimeUnit.SECONDS)
    } catch (_: TimeoutException) {
        false
    } catch (_: ExecutionException) {
        false
    } catch (_: InterruptedException) {
        Thread.currentThread().interrupt()
        false
    }

    private fun reportStorageError(error: SQLiteException) {
        Log.e("EVK_LOCAL", "Local measurement database error", error)
        storageFailed = true
    }

    @Synchronized
    fun close() {
        closed = true
        captureActive = false
        handler.removeCallbacks(cellularTick)
        io.execute { store.close() }
        io.shutdown()
    }
}

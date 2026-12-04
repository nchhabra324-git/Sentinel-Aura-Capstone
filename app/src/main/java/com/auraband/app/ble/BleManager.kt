package com.auraband.app.ble

import android.annotation.SuppressLint
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothGatt
import android.bluetooth.BluetoothGattCallback
import android.bluetooth.BluetoothGattCharacteristic
import android.bluetooth.BluetoothGattDescriptor
import android.bluetooth.BluetoothManager
import android.bluetooth.BluetoothProfile
import android.bluetooth.BluetoothStatusCodes
import android.bluetooth.le.ScanCallback
import android.bluetooth.le.ScanFilter
import android.bluetooth.le.ScanResult
import android.bluetooth.le.ScanSettings
import android.content.BroadcastReceiver
import android.content.Context
import android.content.Intent
import android.content.IntentFilter
import android.os.Build
import android.os.Handler
import android.os.Looper
import android.os.ParcelUuid
import android.util.Log
import androidx.core.content.ContextCompat
import com.auraband.app.data.SettingsRepository
import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.SupervisorJob
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.first
import kotlinx.coroutines.launch
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

enum class ConnectionState { DISCONNECTED, SCANNING, CONNECTING, CONNECTED }

/** An Aura Band seen during first-time pairing. */
data class FoundBand(val address: String, val rssi: Int)

/**
 * Owns the whole Bluetooth Low Energy side:
 *   scan -> connect -> discover services -> turn on notifications -> read STATUS once -> keep listening.
 *
 * New in Stage 4:
 *  - AUTO-RECONNECT: if the band drops, we scan again (waiting a little longer after each failure).
 *  - REMEMBER MY BAND: the first time, we pick one band and save its Bluetooth address. From then on
 *    we only ever connect to that address, so a neighbour's band can never trigger YOUR contacts.
 *
 * The screens only observe the StateFlows below; they never touch Bluetooth directly.
 */
@SuppressLint("MissingPermission") // we check BlePermissions.hasAll() before every Bluetooth call
class BleManager(context: Context, private val settings: SettingsRepository) {

    private val appContext = context.applicationContext
    private val mainHandler = Handler(Looper.getMainLooper())
    private val scope = CoroutineScope(SupervisorJob() + Dispatchers.Main.immediate)

    // ---------- State the UI observes ----------
    private val _connection = MutableStateFlow(ConnectionState.DISCONNECTED)
    val connection: StateFlow<ConnectionState> = _connection

    private val _status = MutableStateFlow<BandStatus>(BandStatus.Unknown)
    val status: StateFlow<BandStatus> = _status

    /** A problem the user should know about (Bluetooth off, band not found...). null = no problem. */
    private val _message = MutableStateFlow<String?>(null)
    val message: StateFlow<String?> = _message

    /** Newest-first list of raw things that happened, handy for testing with the Serial Monitor. */
    private val _log = MutableStateFlow<List<String>>(emptyList())
    val log: StateFlow<List<String>> = _log

    /** true = we are supposed to be connected (and will keep reconnecting). false = user pressed Disconnect. */
    private val _wantConnected = MutableStateFlow(false)
    val wantConnected: StateFlow<Boolean> = _wantConnected

    /** Bands seen while pairing for the first time (the user picks one if there are several). */
    private val _foundBands = MutableStateFlow<List<FoundBand>>(emptyList())
    val foundBands: StateFlow<List<FoundBand>> = _foundBands

    /** The saved band address, or null if no band was chosen yet. */
    val savedBand: StateFlow<String?> get() = _savedBand
    private val _savedBand = MutableStateFlow<String?>(null)

    // ---------- Internal Bluetooth objects ----------
    private var gatt: BluetoothGatt? = null
    private var statusChar: BluetoothGattCharacteristic? = null
    private var commandChar: BluetoothGattCharacteristic? = null

    private var retries = 0
    private var scanAddress: String? = null           // address we are scanning for (null = pairing mode)
    private val seenDevices = HashMap<String, BluetoothDevice>()
    private var pairingTimerStarted = false

    private val adapter get() = appContext.getSystemService(BluetoothManager::class.java)?.adapter

    init {
        scope.launch { settings.bandAddress.collect { _savedBand.value = it } }

        // If the user switches Bluetooth back on, carry on looking for the band.
        ContextCompat.registerReceiver(
            appContext,
            object : BroadcastReceiver() {
                override fun onReceive(c: Context, intent: Intent) {
                    val state = intent.getIntExtra(BluetoothAdapter.EXTRA_STATE, BluetoothAdapter.ERROR)
                    if (state == BluetoothAdapter.STATE_ON && _wantConnected.value &&
                        _connection.value == ConnectionState.DISCONNECTED
                    ) {
                        addLog("Bluetooth turned on - reconnecting")
                        startScan()
                    }
                }
            },
            IntentFilter(BluetoothAdapter.ACTION_STATE_CHANGED),
            ContextCompat.RECEIVER_NOT_EXPORTED,
        )
    }

    // =====================================================================
    //  Public API
    // =====================================================================

    /** Start (or resume) keeping the band connected. Safe to call many times. */
    fun connect() {
        if (!BlePermissions.hasAll(appContext)) {
            _message.value = "Bluetooth permission is missing."
            return
        }
        if (BlePermissions.locationSwitchNeededButOff(appContext)) {
            _message.value = "Turn on the phone's Location switch (needed for Bluetooth scanning on this Android version)."
            return
        }
        _wantConnected.value = true
        if (_connection.value != ConnectionState.DISCONNECTED) return
        _message.value = null
        retries = 0
        startScan()
    }

    /** The user chose to disconnect: stop everything and do NOT reconnect. */
    fun disconnect() {
        _wantConnected.value = false
        mainHandler.removeCallbacksAndMessages(null)
        stopScan()
        _foundBands.value = emptyList()
        val g = gatt
        if (g != null) {
            g.disconnect() // onConnectionStateChange will close() it
        } else {
            _connection.value = ConnectionState.DISCONNECTED
        }
    }

    /** First-time pairing: the user tapped one band in the list. */
    fun pickBand(address: String) {
        val device = seenDevices[address] ?: return
        scope.launch { settings.setBandAddress(address) }
        _savedBand.value = address
        addLog("Band chosen: $address")
        stopScan()
        _foundBands.value = emptyList()
        _connection.value = ConnectionState.CONNECTING
        connectTo(device)
    }

    /** Forget the saved band, so the next Connect pairs again. */
    fun forgetBand() {
        disconnect()
        scope.launch { settings.setBandAddress(null) }
        _savedBand.value = null
        addLog("Saved band forgotten")
    }

    /** Send FIND, CANCEL or ACK to the band. */
    fun sendCommand(command: String) {
        val c = commandChar
        if (c == null) {
            _message.value = "Not connected to the band."
            return
        }
        enqueue { writeCharacteristic(c, command) }
        addLog("Sent: $command")
    }

    // =====================================================================
    //  Scanning
    // =====================================================================

    private fun startScan() {
        scope.launch {
            if (!_wantConnected.value || _connection.value != ConnectionState.DISCONNECTED) return@launch
            beginScan(settings.bandAddress.first())
        }
    }

    private fun beginScan(address: String?) {
        if (adapter?.isEnabled != true) {
            _message.value = "Bluetooth is turned off. Turn it on and the band will reconnect."
            _connection.value = ConnectionState.DISCONNECTED
            return // the Bluetooth-state receiver will call startScan() when it is switched on
        }
        val scanner = adapter?.bluetoothLeScanner
        if (scanner == null) {
            scheduleReconnect()
            return
        }
        scanAddress = address
        seenDevices.clear()
        _foundBands.value = emptyList()
        pairingTimerStarted = false
        _connection.value = ConnectionState.SCANNING
        addLog(if (address != null) "Looking for your band ($address)..." else "Looking for an Aura Band...")

        // Only report devices that advertise OUR service UUID (and, once paired, only MY band's address).
        val filter = ScanFilter.Builder()
            .setServiceUuid(ParcelUuid(BleConstants.SERVICE_UUID))
            .apply { if (address != null) setDeviceAddress(address) }
            .build()
        val scanSettings = ScanSettings.Builder()
            // Quick for the user's first connect, gentler on the battery for background reconnects.
            .setScanMode(if (retries == 0) ScanSettings.SCAN_MODE_LOW_LATENCY else ScanSettings.SCAN_MODE_BALANCED)
            .build()
        try {
            scanner.startScan(listOf(filter), scanSettings, scanCallback)
        } catch (e: SecurityException) {
            _message.value = "Bluetooth permission is missing."
            _connection.value = ConnectionState.DISCONNECTED
            return
        }
        mainHandler.postDelayed(scanTimeout, if (address != null) SCAN_WINDOW_MS else PAIRING_SCAN_MS)
    }

    private fun stopScan() {
        mainHandler.removeCallbacks(scanTimeout)
        mainHandler.removeCallbacks(finishPairing)
        try {
            adapter?.bluetoothLeScanner?.stopScan(scanCallback)
        } catch (_: Exception) {
        }
    }

    private val scanTimeout = Runnable {
        if (_connection.value == ConnectionState.SCANNING) {
            stopScan()
            _connection.value = ConnectionState.DISCONNECTED
            if (_wantConnected.value && scanAddress != null) {
                addLog("Band not in range - will keep trying")
                scheduleReconnect()
            } else {
                _wantConnected.value = false
                _foundBands.value = emptyList()
                _message.value = "Aura Band not found. Is the band powered on and nearby?"
                addLog("Scan timed out")
            }
        }
    }

    /** First-time pairing: after a few seconds, auto-pick if exactly one band was seen. */
    private val finishPairing = Runnable {
        val bands = _foundBands.value
        if (_connection.value == ConnectionState.SCANNING && bands.size == 1) pickBand(bands[0].address)
        // more than one band: the Home screen shows a list and waits for the user's choice
    }

    private val scanCallback = object : ScanCallback() {
        override fun onScanResult(callbackType: Int, result: ScanResult) {
            val device = result.device
            if (scanAddress != null) {
                // Paired: connect straight to my band.
                synchronized(this@BleManager) {
                    if (_connection.value != ConnectionState.SCANNING) return
                    _connection.value = ConnectionState.CONNECTING
                }
                stopScan()
                addLog("Found your band, connecting...")
                connectTo(device)
            } else {
                // Pairing: collect every band we hear.
                seenDevices[device.address] = device
                _foundBands.value = (_foundBands.value.filterNot { it.address == device.address } +
                    FoundBand(device.address, result.rssi)).sortedByDescending { it.rssi }
                if (!pairingTimerStarted) {
                    pairingTimerStarted = true
                    mainHandler.postDelayed(finishPairing, PAIRING_COLLECT_MS)
                }
            }
        }

        override fun onScanFailed(errorCode: Int) {
            _connection.value = ConnectionState.DISCONNECTED
            addLog("Scan failed (error $errorCode)")
            if (_wantConnected.value) scheduleReconnect() else _message.value = "Bluetooth scan failed (error $errorCode)."
        }
    }

    /** Try again later; wait a little longer after each failure (1 s, 2 s, 5 s, 10 s, 20 s, then every 30 s). */
    private fun scheduleReconnect() {
        if (!_wantConnected.value) return
        val delayMs = BACKOFF_MS[minOf(retries, BACKOFF_MS.size - 1)]
        retries++
        addLog("Retrying in ${delayMs / 1000} s")
        mainHandler.postDelayed({ if (_wantConnected.value) startScan() }, delayMs)
    }

    // =====================================================================
    //  Connecting
    // =====================================================================

    private fun connectTo(device: BluetoothDevice) {
        gatt = device.connectGatt(appContext, false, gattCallback, BluetoothDevice.TRANSPORT_LE)
    }

    /** Close the GATT object and forget everything about the old connection. */
    private fun cleanup(g: BluetoothGatt) {
        try {
            g.close() // always close, otherwise Android runs out of GATT slots
        } catch (_: Exception) {
        }
        gatt = null
        statusChar = null
        commandChar = null
        synchronized(this) {
            queue.clear()
            busy = false
        }
        _status.value = BandStatus.Unknown
    }

    private val gattCallback = object : BluetoothGattCallback() {

        override fun onConnectionStateChange(g: BluetoothGatt, status: Int, newState: Int) {
            if (newState == BluetoothProfile.STATE_CONNECTED && status == BluetoothGatt.GATT_SUCCESS) {
                addLog("Connected, discovering services...")
                mainHandler.post { g.discoverServices() }
                return
            }

            // Disconnected, or an error such as status 133 (a common "try again" error).
            cleanup(g)
            _connection.value = ConnectionState.DISCONNECTED
            val failed = status != BluetoothGatt.GATT_SUCCESS
            addLog(if (failed) "Connection failed (status $status)" else "Band disconnected")

            if (_wantConnected.value) {
                // Pairing with no saved band: do not retry forever.
                if (scanAddress == null && retries >= PAIRING_MAX_RETRIES) {
                    _wantConnected.value = false
                    _message.value = "Could not connect (error $status)."
                } else {
                    mainHandler.post { scheduleReconnect() }
                }
            }
        }

        override fun onServicesDiscovered(g: BluetoothGatt, status: Int) {
            val service = g.getService(BleConstants.SERVICE_UUID)
            val st = service?.getCharacteristic(BleConstants.STATUS_UUID)
            val cmd = service?.getCharacteristic(BleConstants.COMMAND_UUID)
            if (status != BluetoothGatt.GATT_SUCCESS || st == null || cmd == null) {
                _message.value = "This device does not look like an Aura Band."
                addLog("Service/characteristics not found")
                _wantConnected.value = false
                g.disconnect()
                return
            }
            statusChar = st
            commandChar = cmd

            // Step 1: tell Android we want notifications, then tell the band (write the CCCD descriptor).
            g.setCharacteristicNotification(st, true)
            val cccd = st.getDescriptor(BleConstants.CCCD_UUID)
            enqueue { writeDescriptor(cccd) }
            // Step 2: read STATUS once, because an alert may have started while we were away.
            enqueue { g.readCharacteristic(st) }
        }

        override fun onDescriptorWrite(g: BluetoothGatt, d: BluetoothGattDescriptor, status: Int) {
            if (status == BluetoothGatt.GATT_SUCCESS) {
                retries = 0 // a good connection: restart the back-off
                _message.value = null
                _connection.value = ConnectionState.CONNECTED
                addLog("Notifications enabled")
            } else {
                addLog("Enabling notifications failed ($status)")
            }
            operationFinished()
        }

        // --- reading STATUS (Android 13+ passes the bytes directly) ---
        override fun onCharacteristicRead(g: BluetoothGatt, c: BluetoothGattCharacteristic, value: ByteArray, status: Int) {
            handleRead(c, value, status)
        }

        @Deprecated("Used on Android 12 and older")
        @Suppress("DEPRECATION")
        override fun onCharacteristicRead(g: BluetoothGatt, c: BluetoothGattCharacteristic, status: Int) {
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) handleRead(c, c.value ?: ByteArray(0), status)
        }

        // --- notifications: the band pushes a new STATUS ---
        override fun onCharacteristicChanged(g: BluetoothGatt, c: BluetoothGattCharacteristic, value: ByteArray) {
            handleStatusBytes(c, value)
        }

        @Deprecated("Used on Android 12 and older")
        @Suppress("DEPRECATION")
        override fun onCharacteristicChanged(g: BluetoothGatt, c: BluetoothGattCharacteristic) {
            if (Build.VERSION.SDK_INT < Build.VERSION_CODES.TIRAMISU) handleStatusBytes(c, c.value ?: ByteArray(0))
        }

        override fun onCharacteristicWrite(g: BluetoothGatt, c: BluetoothGattCharacteristic, status: Int) {
            if (status != BluetoothGatt.GATT_SUCCESS) addLog("Write failed ($status)")
            operationFinished()
        }
    }

    private fun handleRead(c: BluetoothGattCharacteristic, value: ByteArray, status: Int) {
        if (status == BluetoothGatt.GATT_SUCCESS) handleStatusBytes(c, value) else addLog("Read failed ($status)")
        operationFinished()
    }

    private fun handleStatusBytes(c: BluetoothGattCharacteristic, value: ByteArray) {
        if (c.uuid != BleConstants.STATUS_UUID) return
        val text = value.toString(Charsets.UTF_8).trim()
        addLog("Band says: $text")
        _status.value = BandStatus.parse(text)
    }

    // =====================================================================
    //  GATT operation queue - Android can only do ONE GATT operation at a time,
    //  so we line them up and start the next one when the previous one finishes.
    // =====================================================================

    private val queue = ArrayDeque<() -> Boolean>()
    private var busy = false

    @Synchronized
    private fun enqueue(op: () -> Boolean) {
        queue.addLast(op)
        if (!busy) runNext()
    }

    @Synchronized
    private fun operationFinished() = runNext()

    @Synchronized
    private fun runNext() {
        val op = queue.removeFirstOrNull()
        if (op == null) {
            busy = false
            return
        }
        busy = true
        val started = try {
            op()
        } catch (e: Exception) {
            Log.w(TAG, "GATT operation failed to start", e)
            false
        }
        if (!started) runNext() // could not even start it -> skip to the next one
    }

    private fun writeDescriptor(d: BluetoothGattDescriptor): Boolean {
        val g = gatt ?: return false
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            g.writeDescriptor(d, BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE) == BluetoothStatusCodes.SUCCESS
        } else {
            @Suppress("DEPRECATION")
            run {
                d.value = BluetoothGattDescriptor.ENABLE_NOTIFICATION_VALUE
                g.writeDescriptor(d)
            }
        }
    }

    private fun writeCharacteristic(c: BluetoothGattCharacteristic, text: String): Boolean {
        val g = gatt ?: return false
        val bytes = text.toByteArray(Charsets.UTF_8)
        return if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.TIRAMISU) {
            g.writeCharacteristic(c, bytes, BluetoothGattCharacteristic.WRITE_TYPE_DEFAULT) == BluetoothStatusCodes.SUCCESS
        } else {
            @Suppress("DEPRECATION")
            run {
                c.writeType = BluetoothGattCharacteristic.WRITE_TYPE_DEFAULT
                c.value = bytes
                g.writeCharacteristic(c)
            }
        }
    }

    // =====================================================================

    private fun addLog(text: String) {
        val time = SimpleDateFormat("HH:mm:ss", Locale.getDefault()).format(Date())
        Log.d(TAG, text)
        _log.value = (listOf("$time  $text") + _log.value).take(40)
    }

    companion object {
        private const val TAG = "AuraBle"
        private const val SCAN_WINDOW_MS = 15_000L      // looking for my (saved) band
        private const val PAIRING_SCAN_MS = 30_000L     // first-time scan
        private const val PAIRING_COLLECT_MS = 4_000L   // how long to collect bands before auto-picking
        private const val PAIRING_MAX_RETRIES = 3
        private val BACKOFF_MS = longArrayOf(1_000, 2_000, 5_000, 10_000, 20_000, 30_000)
    }
}


package com.nsync.app

import android.Manifest
import android.bluetooth.BluetoothAdapter
import android.bluetooth.BluetoothDevice
import android.bluetooth.BluetoothHidDevice
import android.bluetooth.BluetoothHidDeviceAppSdpSettings
import android.bluetooth.BluetoothProfile
import android.content.pm.PackageManager
import android.os.Build
import android.util.Log

import androidx.core.content.ContextCompat

import com.getcapacitor.Plugin
import com.getcapacitor.PluginCall
import com.getcapacitor.PluginMethod
import com.getcapacitor.JSObject
import com.getcapacitor.PermissionState
import com.getcapacitor.annotation.CapacitorPlugin
import com.getcapacitor.annotation.Permission
import com.getcapacitor.annotation.PermissionCallback

import java.util.concurrent.Executors
import java.util.concurrent.ExecutorService
import java.util.concurrent.atomic.AtomicBoolean

@CapacitorPlugin(
    name = "NsyncRemote",
    permissions = [
        Permission(
            alias = "bluetooth",
            strings = [Manifest.permission.BLUETOOTH_CONNECT]
        )
    ]
)
class NsyncRemotePlugin : Plugin() {

    companion object {
        private const val TAG = "NSYNC"
        private const val PAIRING_PORT = 6467

        private val APP_LINKS = mapOf(
            "youtube" to "com.google.android.youtube.tv",
            "netflix" to "com.netflix.ninja",
            "hotstar" to "in.startv.hotstar",
            "vlc" to "org.videolan.vlc"
        )

        // HID mouse report descriptor:
        // Buttons, relative X, relative Y and wheel.
        private val MOUSE_DESCRIPTOR = byteArrayOf(
            0x05, 0x01,
            0x09, 0x02,
            0xA1.toByte(), 0x01,
            0x85.toByte(), 0x01,
            0x09, 0x01,
            0xA1.toByte(), 0x00,
            0x05, 0x09,
            0x19, 0x01,
            0x29, 0x03,
            0x15, 0x00,
            0x25, 0x01,
            0x95.toByte(), 0x03,
            0x75, 0x01,
            0x81.toByte(), 0x02,
            0x95.toByte(), 0x01,
            0x75, 0x05,
            0x81.toByte(), 0x01,
            0x05, 0x01,
            0x09, 0x30,
            0x09, 0x31,
            0x09, 0x38,
            0x15, 0x81.toByte(),
            0x25, 0x7F,
            0x75, 0x08,
            0x95.toByte(), 0x03,
            0x81.toByte(), 0x06,
            0xC0.toByte(),
            0xC0.toByte()
        )
    }

    // =====================================
    // NATIVE STATE
    // =====================================

    @Volatile
    private var discoveryManager: TvDiscoveryManager? = null

    @Volatile
    private var pairingConnection: AtvTlsConnection? = null

    @Volatile
    private var pairingManager: AtvPairingManager? = null

    @Volatile
    private var remoteSession: AtvRemoteControlSession? = null

    @Volatile
    private var selectedHost: String? = null

    private val operationExecutor: ExecutorService =
        Executors.newSingleThreadExecutor()

    private val destroyed = AtomicBoolean(false)
    private val stateLock = Any()

    // =====================================
    // BLUETOOTH MOUSE STATE
    // =====================================

    @Volatile
    private var bluetoothAdapter: BluetoothAdapter? = null

    @Volatile
    private var hidDevice: BluetoothHidDevice? = null

    @Volatile
    private var mouseDevice: BluetoothDevice? = null

    @Volatile
    private var mouseRegistered = false

    @Volatile
    private var pendingMouseStartCall: PluginCall? = null

    private val mouseExecutor = Executors.newSingleThreadExecutor()

    private val mouseCallback =
        object : BluetoothHidDevice.Callback() {

            override fun onAppStatusChanged(
                pluggedDevice: BluetoothDevice?,
                registered: Boolean
            ) {
                mouseRegistered = registered

                val data = JSObject()
                data.put("registered", registered)
                notifyListeners("mouseRegistrationChanged", data)

                val pending = pendingMouseStartCall
                pendingMouseStartCall = null

                if (pending != null) {
                    if (registered) {
                        val result = JSObject()
                        result.put("registered", true)
                        result.put("message", "Bluetooth mouse is ready")
                        pending.resolve(result)
                    } else {
                        pending.reject("Bluetooth mouse registration failed")
                    }
                }
            }

            override fun onConnectionStateChanged(
                device: BluetoothDevice,
                state: Int
            ) {
                if (state == BluetoothProfile.STATE_CONNECTED) {
                    mouseDevice = device
                } else if (state == BluetoothProfile.STATE_DISCONNECTED) {
                    if (mouseDevice?.address == device.address) {
                        mouseDevice = null
                    }
                }

                val data = JSObject()
                data.put("address", safeAddress(device))
                data.put("connected", state == BluetoothProfile.STATE_CONNECTED)
                data.put("state", state)

                notifyListeners("mouseConnectionChanged", data)
            }
        }

    private val hidServiceListener =
        object : BluetoothProfile.ServiceListener {

            override fun onServiceConnected(
                profile: Int,
                proxy: BluetoothProfile
            ) {
                if (profile != BluetoothProfile.HID_DEVICE) return

                val hid = proxy as? BluetoothHidDevice
                if (hid == null) {
                    pendingMouseStartCall?.reject(
                        "Bluetooth HID service unavailable"
                    )
                    pendingMouseStartCall = null
                    return
                }

                hidDevice = hid

                try {
                    val sdp = BluetoothHidDeviceAppSdpSettings(
                        "NSYNC Mouse",
                        "NSYNC Bluetooth Mouse",
                        "NSYNC",
                        BluetoothHidDevice.SUBCLASS1_COMBO,
                        MOUSE_DESCRIPTOR
                    )

                    val accepted = hid.registerApp(
                        sdp,
                        null,
                        null,
                        mouseExecutor,
                        mouseCallback
                    )

                    if (!accepted) {
                        pendingMouseStartCall?.reject(
                            "Android rejected Bluetooth mouse registration"
                        )
                        pendingMouseStartCall = null
                    }

                } catch (error: Exception) {
                    pendingMouseStartCall?.reject(
                        error.message ?: "Could not register mouse"
                    )
                    pendingMouseStartCall = null
                }
            }

            override fun onServiceDisconnected(profile: Int) {
                hidDevice = null
                mouseRegistered = false
                mouseDevice = null

                val data = JSObject()
                data.put("connected", false)
                data.put("message", "Bluetooth HID service disconnected")
                notifyListeners("mouseConnectionChanged", data)
            }
        }

    // =====================================
    // LIFECYCLE CHECK
    // =====================================

    private fun isDestroyed(): Boolean = destroyed.get()

    private fun rejectIfDestroyed(call: PluginCall): Boolean {
        if (isDestroyed()) {
            call.reject("NSYNC plugin is no longer available")
            return true
        }
        return false
    }

    private fun executeOperation(
        call: PluginCall,
        operation: () -> Unit
    ) {
        if (rejectIfDestroyed(call)) return

        try {
            operationExecutor.execute {
                if (isDestroyed()) {
                    call.reject("NSYNC plugin is shutting down")
                    return@execute
                }

                try {
                    operation()
                } catch (error: Exception) {
                    Log.e(TAG, "Native operation failed", error)
                    call.reject(error.message ?: "Operation failed")
                }
            }
        } catch (error: Exception) {
            call.reject(error.message ?: "Operation could not be started")
        }
    }

    // =====================================
    // NATIVE PING
    // =====================================

    @PluginMethod
    fun ping(call: PluginCall) {
        if (rejectIfDestroyed(call)) return

        val result = JSObject()
        result.put("native", true)
        result.put("platform", "android")
        result.put("plugin", "NsyncRemote")
        result.put("version", 3)
        result.put("mouseSupported", Build.VERSION.SDK_INT >= 28)

        call.resolve(result)
    }

    // =====================================
    // IP VALIDATION
    // =====================================

    private fun checkHost(host: String?): String? {
        if (host.isNullOrBlank()) return null

        val value = host.trim()

        val valid = Regex(
            """^(?:(?:25[0-5]|2[0-4]\d|1?\d?\d)\.){3}(?:25[0-5]|2[0-4]\d|1?\d?\d)$"""
        )

        return value.takeIf { valid.matches(it) }
    }

    // =====================================
    // PACKAGE ID VALIDATION
    // =====================================

    private fun checkPackageId(packageId: String?): String? {
        if (packageId.isNullOrBlank()) return null

        val value = packageId.trim()

        val valid = Regex(
            """^[a-zA-Z][a-zA-Z0-9_]*(\.[a-zA-Z][a-zA-Z0-9_]*)+$"""
        )

        return value.takeIf {
            it.length <= 200 && valid.matches(it)
        }
    }

    // =====================================
    // PROTECT MODE CHECK
    // =====================================

    private fun checkTvProtection(call: PluginCall): Boolean {
        if (isDestroyed()) {
            call.reject("NSYNC plugin is unavailable")
            return true
        }

        return try {
            ProtectMode.check()
            false
        } catch (error: Exception) {
            call.reject(error.message ?: "TV Protect Mode is enabled")
            true
        }
    }

    private fun ensureCommandsAllowed() {
        if (isDestroyed()) {
            throw IllegalStateException("NSYNC is shutting down")
        }
        ProtectMode.check()
    }

    // =====================================
    // BLUETOOTH PERMISSION
    // =====================================

    private fun hasBluetoothPermission(): Boolean {
        return Build.VERSION.SDK_INT < Build.VERSION_CODES.S ||
            ContextCompat.checkSelfPermission(
                context,
                Manifest.permission.BLUETOOTH_CONNECT
            ) == PackageManager.PERMISSION_GRANTED
    }

    @PluginMethod
    fun requestMousePermission(call: PluginCall) {
        if (rejectIfDestroyed(call)) return

        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S &&
            getPermissionState("bluetooth") != PermissionState.GRANTED
        ) {
            requestPermissionForAlias(
                "bluetooth",
                call,
                "mousePermissionCallback"
            )
            return
        }

        val result = JSObject()
        result.put("granted", true)
        call.resolve(result)
    }

    @PermissionCallback
    private fun mousePermissionCallback(call: PluginCall) {
        val granted = hasBluetoothPermission()

        if (!granted) {
            call.reject("Bluetooth permission is required for mouse mode")
            return
        }

        val result = JSObject()
        result.put("granted", true)
        call.resolve(result)
    }

    private fun requireMousePermission() {
        if (!hasBluetoothPermission()) {
            throw SecurityException(
                "Call requestMousePermission first"
            )
        }
    }

    // =====================================
    // START BLUETOOTH MOUSE
    // =====================================

    @PluginMethod
    fun startMouse(call: PluginCall) {
        if (checkTvProtection(call)) return

        try {
            ensureCommandsAllowed()
            requireMousePermission()

            if (Build.VERSION.SDK_INT < 28) {
                call.reject("Bluetooth HID Mouse requires Android 9 or newer")
                return
            }

            val adapter = BluetoothAdapter.getDefaultAdapter()

            if (adapter == null) {
                call.reject("Bluetooth is not available on this phone")
                return
            }

            if (!adapter.isEnabled) {
                call.reject("Turn on Bluetooth first")
                return
            }

            bluetoothAdapter = adapter

            if (mouseRegistered && hidDevice != null) {
                val result = JSObject()
                result.put("registered", true)
                result.put("message", "Mouse is already ready")
                call.resolve(result)
                return
            }

            if (pendingMouseStartCall != null) {
                call.reject("Mouse initialization is already running")
                return
            }

            pendingMouseStartCall = call
            call.setKeepAlive(true)

            val accepted = adapter.getProfileProxy(
                context,
                hidServiceListener,
                BluetoothProfile.HID_DEVICE
            )

            if (!accepted) {
                pendingMouseStartCall = null
                call.reject(
                    "This phone does not expose Bluetooth HID Device support"
                )
            }

        } catch (error: Exception) {
            pendingMouseStartCall = null
            call.reject(error.message ?: "Could not start mouse")
        }
    }

    // =====================================
    // GET PAIRED BLUETOOTH DEVICES
    // =====================================

    @PluginMethod
    fun getMouseDevices(call: PluginCall) {
        if (checkTvProtection(call)) return

        try {
            ensureCommandsAllowed()
            requireMousePermission()

            val adapter = BluetoothAdapter.getDefaultAdapter()
                ?: throw IllegalStateException("Bluetooth unavailable")

            val devices = com.getcapacitor.JSArray()

            adapter.bondedDevices?.forEach { device ->
                val item = JSObject()
                item.put("name", safeName(device))
                item.put("address", safeAddress(device))
                devices.put(item)
            }

            val result = JSObject()
            result.put("devices", devices)
            call.resolve(result)

        } catch (error: Exception) {
            call.reject(error.message ?: "Could not read paired devices")
        }
    }

    // =====================================
    // CONNECT TO PAIRED TV AS MOUSE
    // =====================================

    @PluginMethod
    fun connectMouse(call: PluginCall) {
        if (checkTvProtection(call)) return

        try {
            ensureCommandsAllowed()
            requireMousePermission()

            val address = call.getString("address")?.trim()

            if (address.isNullOrBlank() ||
                !address.matches(
                    Regex("(?i)^([0-9A-F]{2}:){5}[0-9A-F]{2}$")
                )
            ) {
                call.reject("Valid paired Bluetooth device address required")
                return
            }

            val hid = hidDevice
                ?: throw IllegalStateException("Start mouse first")

            if (!mouseRegistered) {
                throw IllegalStateException("Bluetooth mouse is not registered")
            }

            val adapter = bluetoothAdapter
                ?: BluetoothAdapter.getDefaultAdapter()
                ?: throw IllegalStateException("Bluetooth unavailable")

            val device = adapter.bondedDevices.firstOrNull {
                it.address.equals(address, ignoreCase = true)
            } ?: throw IllegalStateException(
                "Pair this TV from Android Bluetooth settings first"
            )

            val accepted = hid.connect(device)

            if (!accepted) {
                throw IllegalStateException(
                    "TV rejected the Bluetooth mouse connection request"
                )
            }

            val result = JSObject()
            result.put("requestSent", true)
            result.put("address", address)
            result.put("message", "Mouse connection requested")

            call.resolve(result)

        } catch (error: Exception) {
            call.reject(error.message ?: "Could not connect mouse")
        }
    }

    // =====================================
    // SEND MOUSE MOVEMENT / BUTTON REPORT
    //
    // buttons:
    // 0 = released
    // 1 = left
    // 2 = right
    // 4 = middle
    //
    // dx, dy, wheel: -127 to 127
    // =====================================

    @PluginMethod
    fun sendMouseReport(call: PluginCall) {
        if (checkTvProtection(call)) return

        try {
            ensureCommandsAllowed()
            requireMousePermission()

            val hid = hidDevice
                ?: throw IllegalStateException("Start mouse first")

            if (!mouseRegistered) {
                throw IllegalStateException("Mouse is not registered")
            }

            val device = mouseDevice
                ?: throw IllegalStateException(
                    "Connect the TV as a paired Bluetooth mouse first"
                )

            val buttons = (call.getInt("buttons") ?: 0).coerceIn(0, 7)
            val dx = (call.getInt("dx") ?: 0).coerceIn(-127, 127)
            val dy = (call.getInt("dy") ?: 0).coerceIn(-127, 127)
            val wheel = (call.getInt("wheel") ?: 0).coerceIn(-127, 127)

            val report = byteArrayOf(
                buttons.toByte(),
                dx.toByte(),
                dy.toByte(),
                wheel.toByte()
            )

            val sent = hid.sendReport(device, 1, report)

            if (!sent) {
                throw IllegalStateException("Bluetooth mouse report failed")
            }

            call.resolve()

        } catch (error: Exception) {
            call.reject(error.message ?: "Could not send mouse report")
        }
    }

    // =====================================
    // STOP BLUETOOTH MOUSE
    // =====================================

    @PluginMethod
    fun stopMouse(call: PluginCall) {
        if (rejectIfDestroyed(call)) return

        try {
            requireMousePermission()
            stopMouseInternal()

            val result = JSObject()
            result.put("stopped", true)
            call.resolve(result)

        } catch (error: Exception) {
            call.reject(error.message ?: "Could not stop mouse")
        }
    }

    private fun stopMouseInternal() {
        val hid = hidDevice
        val device = mouseDevice

        try {
            if (hid != null && device != null && mouseRegistered) {
                hid.sendReport(
                    device,
                    1,
                    byteArrayOf(0, 0, 0, 0)
                )
                hid.disconnect(device)
            }
        } catch (error: Exception) {
            Log.w(TAG, "Mouse disconnect failed", error)
        }

        mouseDevice = null

        try {
            if (hid != null && mouseRegistered) {
                hid.unregisterApp()
            }
        } catch (error: Exception) {
            Log.w(TAG, "Mouse unregister failed", error)
        }

        mouseRegistered = false

        try {
            bluetoothAdapter?.closeProfileProxy(
                BluetoothProfile.HID_DEVICE,
                hid
            )
        } catch (error: Exception) {
            Log.w(TAG, "HID profile close failed", error)
        }

        hidDevice = null
        bluetoothAdapter = null
    }

    private fun safeName(device: BluetoothDevice): String {
        return try {
            device.name ?: "Bluetooth device"
        } catch (_: SecurityException) {
            "Bluetooth device"
        }
    }

    private fun safeAddress(device: BluetoothDevice): String {
        return try {
            device.address ?: ""
        } catch (_: SecurityException) {
            ""
        }
    }

    // =====================================
    // PROTECT MODE ON
    // =====================================

    @PluginMethod
    fun enableTvProtect(call: PluginCall) {
        if (rejectIfDestroyed(call)) return

        ProtectMode.enable()

        synchronized(stateLock) {
            disconnectRemoteInternal()
            closePairingInternal()
        }

        try {
            if (hasBluetoothPermission()) {
                stopMouseInternal()
            }
        } catch (error: Exception) {
            Log.w(TAG, "Could not stop mouse for Protect Mode", error)
        }

        val result = JSObject()
        result.put("protected", true)
        result.put("message", "TV Protect enabled")

        notifyListeners("tvProtectChanged", result)
        call.resolve(result)
    }

    // =====================================
    // PROTECT MODE OFF
    // =====================================

    @PluginMethod
    fun disableTvProtect(call: PluginCall) {
        if (rejectIfDestroyed(call)) return

        ProtectMode.disable()

        val result = JSObject()
        result.put("protected", false)
        result.put("message", "TV Protect disabled")

        notifyListeners("tvProtectChanged", result)
        call.resolve(result)
    }

    // =====================================
    // GET PROTECT STATUS
    // =====================================

    @PluginMethod
    fun getTvProtectStatus(call: PluginCall) {
        if (rejectIfDestroyed(call)) return

        val result = JSObject()
        result.put("protected", ProtectMode.isEnabled())
        call.resolve(result)
    }

    // =====================================
    // START TV DISCOVERY
    // =====================================

    @PluginMethod
    fun startDiscovery(call: PluginCall) {
        if (checkTvProtection(call)) return

        try {
            synchronized(stateLock) {
                ensureCommandsAllowed()

                if (discoveryManager == null) {
                    discoveryManager = TvDiscoveryManager(
                        context = context,
                        listener = object : TvDiscoveryManager.Listener {

                            override fun onTvFound(
                                name: String,
                                host: String,
                                port: Int
                            ) {
                                if (isDestroyed() || ProtectMode.isEnabled()) return

                                val validHost = checkHost(host) ?: return
                                val data = JSObject()
                                data.put("name", name)
                                data.put("host", validHost)
                                data.put("port", port)

                                notifyListeners("tvFound", data)
                            }

                            override fun onTvLost(name: String) {
                                if (isDestroyed()) return

                                val data = JSObject()
                                data.put("name", name)
                                notifyListeners("tvLost", data)
                            }

                            override fun onError(message: String) {
                                if (isDestroyed()) return

                                val data = JSObject()
                                data.put("message", message)
                                notifyListeners("discoveryError", data)
                            }
                        }
                    )
                }

                discoveryManager?.startDiscovery()
            }

            call.resolve()

        } catch (error: Exception) {
            call.reject(error.message ?: "TV discovery failed")
        }
    }

    // =====================================
    // STOP TV DISCOVERY
    // =====================================

    @PluginMethod
    fun stopDiscovery(call: PluginCall) {
        if (rejectIfDestroyed(call)) return

        try {
            synchronized(stateLock) {
                discoveryManager?.stopDiscovery()
            }
            call.resolve()

        } catch (error: Exception) {
            call.reject(error.message ?: "Could not stop discovery")
        }
    }

    // =====================================
    // SELECT TV
    // =====================================

    @PluginMethod
    fun selectTv(call: PluginCall) {
        if (rejectIfDestroyed(call)) return

        val host = checkHost(call.getString("host"))

        if (host == null) {
            call.reject("Valid TV IP address is required")
            return
        }

        synchronized(stateLock) {
            if (selectedHost != host) {
                selectedHost = host
                closePairingInternal()
                disconnectRemoteInternal()
            }
        }

        val result = JSObject()
        result.put("selected", true)
        result.put("host", host)
        call.resolve(result)
    }

    // =====================================
    // START PAIRING
    // =====================================

    @PluginMethod
    fun startPairing(call: PluginCall) {
        if (checkTvProtection(call)) return

        val host = checkHost(call.getString("host"))

        if (host == null) {
            call.reject("Valid TV IP address is required")
            return
        }

        executeOperation(call) {
            ensureCommandsAllowed()

            if (selectedHost != null && selectedHost != host) {
                throw IllegalStateException(
                    "Selected TV does not match pairing target"
                )
            }

            closePairingInternal()
            disconnectRemoteInternal()

            var connection: AtvTlsConnection? = null

            try {
                connection = AtvTlsConnection(
                    context = context,
                    host = host,
                    port = PAIRING_PORT
                )

                connection.connect()
                ensureCommandsAllowed()

                val manager = AtvPairingManager(connection)

                synchronized(stateLock) {
                    ensureCommandsAllowed()
                    pairingConnection = connection
                    pairingManager = manager
                    selectedHost = host
                }

                val state = manager.start("NSYNC")
                ensureCommandsAllowed()

                val result = JSObject()
                result.put("state", stateName(state))
                result.put("host", host)

                if (state is AtvPairingState.Failed) {
                    throw IllegalStateException(state.reason)
                }

                if (state !is AtvPairingState.AwaitingPin) {
                    throw IllegalStateException(
                        "Pairing initialization failed: ${stateName(state)}"
                    )
                }

                notifyListeners("pairingState", result)
                call.resolve(result)

            } catch (error: Exception) {
                synchronized(stateLock) {
                    if (pairingConnection === connection) {
                        closePairingInternal()
                    } else {
                        try {
                            connection?.close()
                        } catch (_: Exception) {
                        }
                    }
                }
                throw error
            }
        }
    }

    // =====================================
    // FINISH PAIRING
    // =====================================

    @PluginMethod
    fun finishPairing(call: PluginCall) {
        if (checkTvProtection(call)) return

        val pin = call.getString("pin")

        if (pin.isNullOrBlank() ||
            !pin.matches(Regex("^[0-9A-Fa-f]{6}$"))
        ) {
            call.reject("Enter the six-character hexadecimal TV PIN")
            return
        }

        executeOperation(call) {
            ensureCommandsAllowed()

            val manager = pairingManager
                ?: throw IllegalStateException("Start TV pairing first")

            val connection = pairingConnection
                ?: throw IllegalStateException("Pairing connection unavailable")

            val state = manager.finish(pin)
            ensureCommandsAllowed()

            val result = JSObject()
            result.put("state", stateName(state))

            if (state is AtvPairingState.Failed) {
                throw IllegalStateException(state.reason)
            }

            if (state !is AtvPairingState.Paired) {
                throw IllegalStateException("TV pairing was not completed")
            }

            val certificate = connection.pairedCertificate()
                ?: throw IllegalStateException("Paired TV certificate unavailable")

            ensureCommandsAllowed()

            AtvCertificate(context).savePairedTvCertificate(certificate)

            notifyListeners("pairingState", result)
            call.resolve(result)
        }
    }

    // =====================================
    // CANCEL PAIRING
    // =====================================

    @PluginMethod
    fun cancelPairing(call: PluginCall) {
        if (rejectIfDestroyed(call)) return

        synchronized(stateLock) {
            closePairingInternal()
        }

        call.resolve()
    }

    // =====================================
    // CONNECT REMOTE
    // =====================================

    @PluginMethod
    fun connectRemote(call: PluginCall) {
        if (checkTvProtection(call)) return

        val host = checkHost(call.getString("host"))

        if (host == null) {
            call.reject("Valid TV IP address is required")
            return
        }

        executeOperation(call) {
            ensureCommandsAllowed()

            if (selectedHost != host) {
                throw IllegalStateException(
                    "Select this TV and pair it first"
                )
            }

            val certificate = AtvCertificate(context)
                .loadPairedTvCertificate()
                ?: throw IllegalStateException(
                    "TV is not paired. Pair the TV first."
                )

            disconnectRemoteInternal()

            val connection = AtvRemoteControlConnection(
                context = context,
                host = host,
                pairedTvCertificate = certificate
            )

            val session = AtvRemoteControlSession(connection)

            try {
                session.start()
                ensureCommandsAllowed()

                synchronized(stateLock) {
                    ensureCommandsAllowed()
                    remoteSession = session
                }

                val result = JSObject()
                result.put("connected", true)
                result.put("host", host)

                notifyListeners("remoteConnected", result)
                call.resolve(result)

            } catch (error: Exception) {
                try {
                    session.close()
                } catch (_: Exception) {
                }
                throw error
            }
        }
    }

    // =====================================
    // SEND REMOTE KEY
    // =====================================

    @PluginMethod
    fun sendKey(call: PluginCall) {
        sendKeyInternal(call, "normal")
    }

    @PluginMethod
    fun sendKeyDown(call: PluginCall) {
        sendKeyInternal(call, "down")
    }

    @PluginMethod
    fun sendKeyUp(call: PluginCall) {
        sendKeyInternal(call, "up")
    }

    private fun sendKeyInternal(
        call: PluginCall,
        action: String
    ) {
        if (checkTvProtection(call)) return

        val keyCode = call.getInt("keyCode")

        if (keyCode == null || keyCode <= 0) {
            call.reject("Valid Android keyCode is required")
            return
        }

        try {
            ensureCommandsAllowed()

            synchronized(stateLock) {
                ensureCommandsAllowed()

                val session = remoteSession
                    ?: throw IllegalStateException("Connect to TV first")

                when (action) {
                    "down" -> session.sendKeyDown(keyCode)
                    "up" -> session.sendKeyUp(keyCode)
                    else -> session.sendKey(keyCode)
                }
            }

            call.resolve()

        } catch (error: Exception) {
            call.reject(error.message ?: "Could not send remote key")
        }
    }

    // =====================================
    // LAUNCH TV APP
    // =====================================

    @PluginMethod
    fun launchApp(call: PluginCall) {
        if (checkTvProtection(call)) return

        val app = call.getString("app")?.lowercase()?.trim()
        val requestedPackage = call.getString("packageId")?.trim()

        val packageId = when {
            !requestedPackage.isNullOrBlank() ->
                checkPackageId(requestedPackage)

            !app.isNullOrBlank() ->
                APP_LINKS[app]

            else -> null
        }

        if (packageId == null) {
            call.reject("Provide a supported app name or valid packageId")
            return
        }

        try {
            ensureCommandsAllowed()

            synchronized(stateLock) {
                ensureCommandsAllowed()

                val session = remoteSession
                    ?: throw IllegalStateException("Connect to TV first")

                session.launchApp(packageId)
            }

            val result = JSObject()
            result.put("success", true)
            result.put("requestSent", true)
            result.put("packageId", packageId)

            if (!app.isNullOrBlank()) {
                result.put("app", app)
            }

            call.resolve(result)

        } catch (error: Exception) {
            call.reject(error.message ?: "Could not launch TV app")
        }
    }

    // =====================================
    // DISCONNECT REMOTE
    // =====================================

    @PluginMethod
    fun disconnectRemote(call: PluginCall) {
        if (rejectIfDestroyed(call)) return

        synchronized(stateLock) {
            disconnectRemoteInternal()
        }

        call.resolve()
    }

    private fun disconnectRemoteInternal() {
        val session = remoteSession
        remoteSession = null

        try {
            session?.close()
        } catch (error: Exception) {
            Log.w(TAG, "Remote disconnect failed", error)
        }
    }

    // =====================================
    // PAIRING STATE NAME
    // =====================================

    private fun stateName(state: AtvPairingState): String {
        return when (state) {
            is AtvPairingState.Idle -> "idle"
            is AtvPairingState.Connecting -> "connecting"
            is AtvPairingState.WaitingForRequestAck -> "waiting_request_ack"
            is AtvPairingState.WaitingForOption -> "waiting_option"
            is AtvPairingState.WaitingForConfigurationAck ->
                "waiting_configuration_ack"
            is AtvPairingState.AwaitingPin -> "awaiting_pin"
            is AtvPairingState.WaitingForSecretAck -> "waiting_secret_ack"
            is AtvPairingState.Paired -> "paired"
            is AtvPairingState.Failed -> "failed"
        }
    }

    // =====================================
    // CLOSE PAIRING
    // =====================================

    private fun closePairingInternal() {
        val manager = pairingManager
        val connection = pairingConnection

        pairingManager = null
        pairingConnection = null

        try {
            manager?.close()
        } catch (error: Exception) {
            Log.w(TAG, "Pairing manager close failed", error)
        }

        try {
            connection?.close()
        } catch (error: Exception) {
            Log.w(TAG, "Pairing connection close failed", error)
        }
    }

    // =====================================
    // DESTROY CLEANUP
    // =====================================

    override fun handleOnDestroy() {
        destroyed.set(true)

        try {
            synchronized(stateLock) {
                discoveryManager?.stopDiscovery()
                discoveryManager = null

                disconnectRemoteInternal()
                closePairingInternal()
            }
        } catch (error: Exception) {
            Log.e(TAG, "Cleanup failed", error)
        }

        try {
            if (hasBluetoothPermission()) {
                stopMouseInternal()
            }
        } catch (error: Exception) {
            Log.w(TAG, "Mouse cleanup failed", error)
        }

        pendingMouseStartCall?.reject("NSYNC plugin destroyed")
        pendingMouseStartCall = null

        operationExecutor.shutdownNow()
        mouseExecutor.shutdownNow()

        super.handleOnDestroy()
    }
}

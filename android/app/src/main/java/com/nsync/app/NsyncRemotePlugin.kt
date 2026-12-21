
package com.nsync.app

import android.util.Log
import com.getcapacitor.Plugin
import com.getcapacitor.PluginCall
import com.getcapacitor.PluginMethod
import com.getcapacitor.JSObject
import com.getcapacitor.annotation.CapacitorPlugin

import java.util.concurrent.Executors
import java.util.concurrent.ExecutorService
import java.util.concurrent.atomic.AtomicBoolean

@CapacitorPlugin(name = "NsyncRemote")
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
    // LIFECYCLE CHECK
    // =====================================

    private fun isDestroyed(): Boolean {
        return destroyed.get()
    }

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
                    call.reject(
                        error.message ?: "Operation failed"
                    )
                }
            }
        } catch (error: Exception) {
            call.reject(
                error.message ?: "Operation could not be started"
            )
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
        result.put("version", 2)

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
            call.reject(
                error.message ?: "TV Protect Mode is enabled"
            )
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
                                if (
                                    isDestroyed() ||
                                    ProtectMode.isEnabled()
                                ) return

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
            call.reject(
                error.message ?: "TV discovery failed"
            )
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
            call.reject(
                error.message ?: "Could not stop discovery"
            )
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

        if (
            pin.isNullOrBlank() ||
            !pin.matches(Regex("^[0-9A-Fa-f]{6}$"))
        ) {
            call.reject(
                "Enter the six-character hexadecimal TV PIN"
            )
            return
        }

        executeOperation(call) {
            ensureCommandsAllowed()

            val manager = pairingManager
                ?: throw IllegalStateException(
                    "Start TV pairing first"
                )

            val connection = pairingConnection
                ?: throw IllegalStateException(
                    "Pairing connection unavailable"
                )

            val state = manager.finish(pin)
            ensureCommandsAllowed()

            val result = JSObject()
            result.put("state", stateName(state))

            if (state is AtvPairingState.Failed) {
                throw IllegalStateException(state.reason)
            }

            if (state !is AtvPairingState.Paired) {
                throw IllegalStateException(
                    "TV pairing was not completed"
                )
            }

            val certificate = connection.pairedCertificate()
                ?: throw IllegalStateException(
                    "Paired TV certificate unavailable"
                )

            ensureCommandsAllowed()

            AtvCertificate(context)
                .savePairedTvCertificate(certificate)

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
                    ?: throw IllegalStateException(
                        "Connect to TV first"
                    )

                when (action) {
                    "down" -> session.sendKeyDown(keyCode)
                    "up" -> session.sendKeyUp(keyCode)
                    else -> session.sendKey(keyCode)
                }
            }

            call.resolve()

        } catch (error: Exception) {
            call.reject(
                error.message ?: "Could not send remote key"
            )
        }
    }

    // =====================================
    // LAUNCH TV APP
    // Supports built-in app names and
    // custom Android TV package IDs.
    // =====================================

    @PluginMethod
    fun launchApp(call: PluginCall) {
        if (checkTvProtection(call)) return

        val app = call.getString("app")
            ?.lowercase()
            ?.trim()

        val requestedPackage = call.getString("packageId")
            ?.trim()

        val packageId = when {
            !requestedPackage.isNullOrBlank() ->
                checkPackageId(requestedPackage)

            !app.isNullOrBlank() ->
                APP_LINKS[app]

            else -> null
        }

        if (packageId == null) {
            call.reject(
                "Provide a supported app name or valid packageId"
            )
            return
        }

        try {
            ensureCommandsAllowed()

            synchronized(stateLock) {
                ensureCommandsAllowed()

                val session = remoteSession
                    ?: throw IllegalStateException(
                        "Connect to TV first"
                    )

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
            call.reject(
                error.message ?: "Could not launch TV app"
            )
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
            is AtvPairingState.Idle ->
                "idle"

            is AtvPairingState.Connecting ->
                "connecting"

            is AtvPairingState.WaitingForRequestAck ->
                "waiting_request_ack"

            is AtvPairingState.WaitingForOption ->
                "waiting_option"

            is AtvPairingState.WaitingForConfigurationAck ->
                "waiting_configuration_ack"

            is AtvPairingState.AwaitingPin ->
                "awaiting_pin"

            is AtvPairingState.WaitingForSecretAck ->
                "waiting_secret_ack"

            is AtvPairingState.Paired ->
                "paired"

            is AtvPairingState.Failed ->
                "failed"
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

        operationExecutor.shutdownNow()

        super.handleOnDestroy()
    }
}

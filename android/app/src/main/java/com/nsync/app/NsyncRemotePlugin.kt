
package com.nsync.app

import com.getcapacitor.Plugin
import com.getcapacitor.PluginCall
import com.getcapacitor.PluginMethod
import com.getcapacitor.JSObject
import com.getcapacitor.annotation.CapacitorPlugin

import java.util.concurrent.Executors
import java.util.concurrent.atomic.AtomicBoolean

@CapacitorPlugin(name = "NsyncRemote")
class NsyncRemotePlugin : Plugin() {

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

    private val operationExecutor =
        Executors.newSingleThreadExecutor()

    private val destroyed = AtomicBoolean(false)

    private val stateLock = Any()

    // =====================================
    // NATIVE PING
    // =====================================

    @PluginMethod
    fun ping(call: PluginCall) {

        val result = JSObject()

        result.put("native", true)
        result.put("platform", "android")
        result.put("plugin", "NsyncRemote")
        result.put("version", 1)

        call.resolve(result)
    }

    // =====================================
    // COMMON ERROR HANDLER
    // =====================================

    private fun reject(
        call: PluginCall,
        message: String
    ) {
        call.reject(message)
    }

    private fun checkTvProtection(
        call: PluginCall
    ): Boolean {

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

    private fun checkHost(host: String?): String? {

        if (host.isNullOrBlank()) {
            return null
        }

        val valid = Regex(
            "^(?:(?:25[0-5]|2[0-4]\\\\d|1?\\\\d?\\\\d)\\\\.){3}(?:25[0-5]|2[0-4]\\\\d|1?\\\\d?\\\\d)$"
        )

        return if (valid.matches(host)) host else null
    }

    // =====================================
    // PROTECT MODE ON
    // =====================================

    @PluginMethod
    fun enableTvProtect(call: PluginCall) {

        ProtectMode.enable()

        disconnectRemoteInternal()
        closePairing()

        val result = JSObject()

        result.put("protected", true)
        result.put("message", "TV Protect enabled")

        notifyListeners(
            "tvProtectChanged",
            result
        )

        call.resolve(result)
    }

    // =====================================
    // PROTECT MODE OFF
    // =====================================

    @PluginMethod
    fun disableTvProtect(call: PluginCall) {

        ProtectMode.disable()

        val result = JSObject()

        result.put("protected", false)
        result.put("message", "TV Protect disabled")

        notifyListeners(
            "tvProtectChanged",
            result
        )

        call.resolve(result)
    }

    // =====================================
    // GET PROTECT STATUS
    // =====================================

    @PluginMethod
    fun getTvProtectStatus(call: PluginCall) {

        val result = JSObject()

        result.put(
            "protected",
            ProtectMode.isEnabled()
        )

        call.resolve(result)
    }

    // =====================================
    // START TV DISCOVERY
    // =====================================

    @PluginMethod
    fun startDiscovery(call: PluginCall) {

        if (checkTvProtection(call)) return

        try {

            if (discoveryManager == null) {

                synchronized(stateLock) {

                    if (discoveryManager == null) {

                        discoveryManager = TvDiscoveryManager(
                            context = context,
                            listener = object :
                                TvDiscoveryManager.Listener {

                                override fun onTvFound(
                                    name: String,
                                    host: String,
                                    port: Int
                                ) {

                                    if (ProtectMode.isEnabled()) {
                                        return
                                    }

                                    val data = JSObject()

                                    data.put("name", name)
                                    data.put("host", host)
                                    data.put("port", port)

                                    notifyListeners(
                                        "tvFound",
                                        data
                                    )
                                }

                                override fun onTvLost(
                                    name: String
                                ) {

                                    val data = JSObject()

                                    data.put("name", name)

                                    notifyListeners(
                                        "tvLost",
                                        data
                                    )
                                }

                                override fun onError(
                                    message: String
                                ) {

                                    val data = JSObject()

                                    data.put(
                                        "message",
                                        message
                                    )

                                    notifyListeners(
                                        "discoveryError",
                                        data
                                    )
                                }
                            }
                        )
                    }
                }
            }

            if (ProtectMode.isEnabled()) {
                call.reject("TV Protect Mode is enabled")
                return
            }

            discoveryManager?.startDiscovery()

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

        try {

            discoveryManager?.stopDiscovery()

            call.resolve()

        } catch (error: Exception) {

            call.reject(
                error.message ?: "Could not stop discovery"
            )
        }
    }

    // =====================================
    // START PAIRING
    // =====================================

    @PluginMethod
    fun startPairing(call: PluginCall) {

        if (checkTvProtection(call)) return

        val host = checkHost(
            call.getString("host")
        )

        if (host == null) {
            call.reject("Valid TV IP address is required")
            return
        }

        operationExecutor.execute {

            var connection: AtvTlsConnection? = null

            try {

                if (ProtectMode.isEnabled()) {
                    throw IllegalStateException(
                        "TV Protect Mode is enabled"
                    )
                }

                closePairing()

                disconnectRemoteInternal()

                connection = AtvTlsConnection(
                    context = context,
                    host = host,
                    port = 6467
                )

                connection.connect()

                if (ProtectMode.isEnabled()) {
                    throw IllegalStateException(
                        "TV Protect Mode enabled during pairing"
                    )
                }

                val manager = AtvPairingManager(
                    connection
                )

                synchronized(stateLock) {
                    pairingConnection = connection
                    pairingManager = manager
                    selectedHost = host
                }

                val state = manager.start("NSYNC")

                if (ProtectMode.isEnabled()) {
                    closePairing()

                    throw IllegalStateException(
                        "TV Protect Mode is enabled"
                    )
                }

                val result = JSObject()

                result.put(
                    "state",
                    stateName(state)
                )

                result.put("host", host)

                if (state is AtvPairingState.Failed) {

                    result.put(
                        "message",
                        state.reason
                    )

                    notifyListeners(
                        "pairingState",
                        result
                    )

                    throw IllegalStateException(
                        state.reason
                    )
                }

                notifyListeners(
                    "pairingState",
                    result
                )

                if (state is AtvPairingState.AwaitingPin) {

                    call.resolve(result)

                } else {

                    throw IllegalStateException(
                        "Pairing initialization failed"
                    )
                }

            } catch (error: Exception) {

                try {
                    connection?.close()
                } catch (_: Exception) {
                }

                synchronized(stateLock) {
                    if (pairingConnection === connection) {
                        pairingConnection = null
                        pairingManager = null
                    }
                }

                call.reject(
                    error.message ?: "TV pairing failed"
                )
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

        operationExecutor.execute {

            try {

                if (ProtectMode.isEnabled()) {
                    throw IllegalStateException(
                        "TV Protect Mode is enabled"
                    )
                }

                val manager = pairingManager
                    ?: throw IllegalStateException(
                        "Start TV pairing first"
                    )

                val state = manager.finish(pin)

                if (ProtectMode.isEnabled()) {

                    closePairing()

                    throw IllegalStateException(
                        "TV Protect Mode enabled during pairing"
                    )
                }

                val result = JSObject()

                result.put(
                    "state",
                    stateName(state)
                )

                if (state is AtvPairingState.Failed) {

                    result.put(
                        "message",
                        state.reason
                    )

                    throw IllegalStateException(
                        state.reason
                    )
                }

                if (state is AtvPairingState.Paired) {

                    val certificate =
                        pairingConnection?.pairedCertificate()
                            ?: throw IllegalStateException(
                                "Paired TV certificate unavailable"
                            )

                    AtvCertificate(context)
                        .savePairedTvCertificate(certificate)

                    notifyListeners(
                        "pairingState",
                        result
                    )

                    call.resolve(result)

                } else {

                    throw IllegalStateException(
                        "TV pairing failed"
                    )
                }

            } catch (error: Exception) {

                call.reject(
                    error.message ?: "PIN verification failed"
                )
            }
        }
    }

    // =====================================
    // CANCEL PAIRING
    // =====================================

    @PluginMethod
    fun cancelPairing(call: PluginCall) {

        closePairing()

        call.resolve()
    }

    // =====================================
    // CONNECT REMOTE
    // =====================================

    @PluginMethod
    fun connectRemote(call: PluginCall) {

        if (checkTvProtection(call)) return

        val host = checkHost(
            call.getString("host")
        )

        if (host == null) {
            call.reject("Valid TV IP address is required")
            return
        }

        operationExecutor.execute {

            var newSession: AtvRemoteControlSession? = null

            try {

                if (ProtectMode.isEnabled()) {
                    throw IllegalStateException(
                        "TV Protect Mode is enabled"
                    )
                }

                if (selectedHost != host) {
                    throw IllegalStateException(
                        "Selected TV changed. Pair the selected TV first."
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

                newSession = AtvRemoteControlSession(
                    connection
                )

                newSession.start()

                if (ProtectMode.isEnabled()) {

                    newSession.close()

                    throw IllegalStateException(
                        "TV Protect Mode enabled during connection"
                    )
                }

                remoteSession = newSession

                val result = JSObject()

                result.put("connected", true)
                result.put("host", host)

                notifyListeners(
                    "remoteConnected",
                    result
                )

                call.resolve(result)

            } catch (error: Exception) {

                try {
                    newSession?.close()
                } catch (_: Exception) {
                }

                call.reject(
                    error.message ?: "Remote connection failed"
                )
            }
        }
    }

    // =====================================
    // SEND REMOTE KEY
    // =====================================

    @PluginMethod
    fun sendKey(call: PluginCall) {

        if (checkTvProtection(call)) return

        val keyCode = call.getInt("keyCode")

        if (keyCode == null || keyCode <= 0) {

            call.reject(
                "Valid Android keyCode is required"
            )

            return
        }

        try {

            ProtectMode.check()

            val session = remoteSession
                ?: throw IllegalStateException(
                    "Connect to TV first"
                )

            session.sendKey(keyCode)

            call.resolve()

        } catch (error: Exception) {

            call.reject(
                error.message ?: "Could not send remote key"
            )
        }
    }

    // =====================================
    // SEND KEY DOWN
    // =====================================

    @PluginMethod
    fun sendKeyDown(call: PluginCall) {

        if (checkTvProtection(call)) return

        val keyCode = call.getInt("keyCode")

        if (keyCode == null || keyCode <= 0) {
            call.reject("Valid keyCode is required")
            return
        }

        try {

            ProtectMode.check()

            val session = remoteSession
                ?: throw IllegalStateException(
                    "Connect to TV first"
                )

            session.sendKeyDown(keyCode)

            call.resolve()

        } catch (error: Exception) {

            call.reject(
                error.message ?: "Could not send key down"
            )
        }
    }

    // =====================================
    // SEND KEY UP
    // =====================================

    @PluginMethod
    fun sendKeyUp(call: PluginCall) {

        if (checkTvProtection(call)) return

        val keyCode = call.getInt("keyCode")

        if (keyCode == null || keyCode <= 0) {
            call.reject("Valid keyCode is required")
            return
        }

        try {

            ProtectMode.check()

            val session = remoteSession
                ?: throw IllegalStateException(
                    "Connect to TV first"
                )

            session.sendKeyUp(keyCode)

            call.resolve()

        } catch (error: Exception) {

            call.reject(
                error.message ?: "Could not send key up"
            )
        }
    }

    // =====================================
    // LAUNCH ANDROID TV APP
    // =====================================

    @PluginMethod
    fun launchApp(call: PluginCall) {

        if (checkTvProtection(call)) return

        val app = call.getString("app")
            ?.lowercase()
            ?.trim()

        val appLinks = mapOf(
            "youtube" to "com.google.android.youtube.tv",
            "netflix" to "com.netflix.ninja",
            "hotstar" to "in.startv.hotstar",
            "vlc" to "org.videolan.vlc"
        )

        val appLink = appLinks[app]

        if (appLink == null) {
            call.reject("Unknown app")
            return
        }

        try {

            ProtectMode.check()

            val session = remoteSession
                ?: throw IllegalStateException(
                    "Connect to TV first"
                )

            session.launchApp(appLink)

            val result = JSObject()

            result.put("success", true)
            result.put("requestSent", true)
            result.put("app", app)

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

        disconnectRemoteInternal()

        call.resolve()
    }

    private fun disconnectRemoteInternal() {

        val session = remoteSession

        remoteSession = null

        try {
            session?.close()
        } catch (error: Exception) {
            android.util.Log.w(
                "NSYNC",
                "Remote disconnect failed",
                error
            )
        }
    }

    // =====================================
    // PAIRING STATE NAME
    // =====================================

    private fun stateName(
        state: AtvPairingState
    ): String {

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

    @Synchronized
    private fun closePairing() {

        val manager = pairingManager
        val connection = pairingConnection

        pairingManager = null
        pairingConnection = null

        try {
            manager?.close()
        } catch (error: Exception) {
            android.util.Log.w(
                "NSYNC",
                "Pairing manager close failed",
                error
            )
        }

        try {
            connection?.close()
        } catch (error: Exception) {
            android.util.Log.w(
                "NSYNC",
                "Pairing connection close failed",
                error
            )
        }
    }

    // =====================================
    // APP DESTROY CLEANUP
    // =====================================

    override fun handleOnDestroy() {

        destroyed.set(true)

        try {
            discoveryManager?.stopDiscovery()
        } catch (_: Exception) {
        }

        discoveryManager = null

        disconnectRemoteInternal()
        closePairing()

        operationExecutor.shutdownNow()

        super.handleOnDestroy()
    }
}

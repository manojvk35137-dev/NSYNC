
package com.nsync.app

import com.getcapacitor.Plugin
import com.getcapacitor.PluginCall
import com.getcapacitor.PluginMethod
import com.getcapacitor.annotation.CapacitorPlugin
import com.getcapacitor.JSObject

@CapacitorPlugin(name = "NsyncRemote")
class NsyncRemotePlugin : Plugin() {

    private var discoveryManager: TvDiscoveryManager? = null
    private var pairingConnection: AtvTlsConnection? = null
    private var pairingManager: AtvPairingManager? = null

    @Volatile
    private var remoteSession: AtvRemoteControlSession? = null

    // =====================================
    // TV PROTECT CHECK
    // =====================================

    private fun checkTvProtection(call: PluginCall): Boolean {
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

    // =====================================
    // ENABLE TV PROTECT
    // =====================================

    @PluginMethod
    fun enableTvProtect(call: PluginCall) {
        ProtectMode.enable()

        disconnectRemoteInternal()
        closePairing()

        val result = JSObject()
        result.put("protected", true)
        result.put("message", "TV Protect enabled")

        notifyListeners("tvProtectChanged", result)
        call.resolve(result)
    }

    // =====================================
    // DISABLE TV PROTECT
    // =====================================

    @PluginMethod
    fun disableTvProtect(call: PluginCall) {
        ProtectMode.disable()

        val result = JSObject()
        result.put("protected", false)
        result.put("message", "TV Protect disabled")

        notifyListeners("tvProtectChanged", result)
        call.resolve(result)
    }

    // =====================================
    // GET PROTECTION STATUS
    // =====================================

    @PluginMethod
    fun getTvProtectStatus(call: PluginCall) {
        val result = JSObject()
        result.put("protected", ProtectMode.isEnabled())
        call.resolve(result)
    }

    // =====================================
    // TV DISCOVERY
    // =====================================

    @PluginMethod
    fun startDiscovery(call: PluginCall) {
        if (discoveryManager == null) {
            discoveryManager = TvDiscoveryManager(
                context = context,
                listener = object : TvDiscoveryManager.Listener {

                    override fun onTvFound(
                        name: String,
                        host: String,
                        port: Int
                    ) {
                        val data = JSObject()
                        data.put("name", name)
                        data.put("host", host)
                        data.put("port", port)

                        notifyListeners("tvFound", data)
                    }

                    override fun onTvLost(name: String) {
                        val data = JSObject()
                        data.put("name", name)

                        notifyListeners("tvLost", data)
                    }

                    override fun onError(message: String) {
                        val data = JSObject()
                        data.put("message", message)

                        notifyListeners("discoveryError", data)
                    }
                }
            )
        }

        discoveryManager?.startDiscovery()
        call.resolve()
    }

    // =====================================
    // STOP DISCOVERY
    // =====================================

    @PluginMethod
    fun stopDiscovery(call: PluginCall) {
        discoveryManager?.stopDiscovery()
        call.resolve()
    }

    // =====================================
    // START PAIRING
    // =====================================

    @PluginMethod
    fun startPairing(call: PluginCall) {

        if (checkTvProtection(call)) return

        val host = call.getString("host")

        if (host.isNullOrBlank()) {
            call.reject("TV IP address is required")
            return
        }

        closePairing()

        val connection = AtvTlsConnection(
            context = context,
            host = host,
            port = 6467
        )

        pairingConnection = connection

        Thread {
            try {
                if (ProtectMode.isEnabled()) {
                    throw IllegalStateException(
                        "TV Protect Mode is enabled"
                    )
                }

                connection.connect()

                if (ProtectMode.isEnabled()) {
                    connection.close()
                    throw IllegalStateException(
                        "TV Protect Mode enabled during pairing"
                    )
                }

                val manager = AtvPairingManager(connection)
                pairingManager = manager

                val state = manager.start("NSYNC")

                val result = JSObject()
                result.put("state", stateName(state))

                if (state is AtvPairingState.Failed) {
                    result.put("message", state.reason)
                }

                notifyListeners("pairingState", result)

                if (state is AtvPairingState.AwaitingPin) {
                    call.resolve(result)
                } else {
                    call.reject(
                        (state as? AtvPairingState.Failed)?.reason
                            ?: "Pairing initialization failed"
                    )
                }

            } catch (error: Exception) {
                closePairing()

                call.reject(
                    error.message ?: "TV pairing connection failed"
                )
            }
        }.start()
    }

    // =====================================
    // FINISH PAIRING
    // =====================================

    @PluginMethod
    fun finishPairing(call: PluginCall) {

        if (checkTvProtection(call)) return

        val pin = call.getString("pin")

        if (pin.isNullOrBlank()) {
            call.reject("Enter the TV pairing PIN")
            return
        }

        val manager = pairingManager

        if (manager == null) {
            call.reject("Start TV pairing first")
            return
        }

        Thread {
            try {
                if (ProtectMode.isEnabled()) {
                    throw IllegalStateException(
                        "TV Protect Mode is enabled"
                    )
                }

                val state = manager.finish(pin)

                if (ProtectMode.isEnabled()) {
                    closePairing()
                    throw IllegalStateException(
                        "TV Protect Mode enabled during pairing"
                    )
                }

                val result = JSObject()
                result.put("state", stateName(state))

                if (state is AtvPairingState.Failed) {
                    result.put("message", state.reason)
                }

                notifyListeners("pairingState", result)

                if (state is AtvPairingState.Paired) {

                    val certificate =
                        pairingConnection?.pairedCertificate()
                            ?: throw IllegalStateException(
                                "Paired TV certificate unavailable"
                            )

                    AtvCertificate(context)
                        .savePairedTvCertificate(certificate)

                    call.resolve(result)

                } else {
                    call.reject(
                        (state as? AtvPairingState.Failed)?.reason
                            ?: "TV pairing failed"
                    )
                }

            } catch (error: Exception) {
                call.reject(
                    error.message ?: "PIN verification failed"
                )
            }
        }.start()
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

        val host = call.getString("host")

        if (host.isNullOrBlank()) {
            call.reject("TV IP address is required")
            return
        }

        Thread {
            var newSession: AtvRemoteControlSession? = null

            try {
                if (ProtectMode.isEnabled()) {
                    throw IllegalStateException(
                        "TV Protect Mode is enabled"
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

                newSession = AtvRemoteControlSession(connection)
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

                notifyListeners("remoteConnected", result)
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
        }.start()
    }

    // =====================================
    // SEND REMOTE KEY
    // =====================================

    @PluginMethod
    fun sendKey(call: PluginCall) {

        if (checkTvProtection(call)) return

        val keyCode = call.getInt("keyCode")

        if (keyCode == null || keyCode <= 0) {
            call.reject("Valid Android keyCode is required")
            return
        }

        try {
            val session = remoteSession
                ?: throw IllegalStateException(
                    "Connect to TV first"
                )

            ProtectMode.check()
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
            call.reject("Valid Android keyCode is required")
            return
        }

        try {
            val session = remoteSession
                ?: throw IllegalStateException(
                    "Connect to TV first"
                )

            ProtectMode.check()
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
            call.reject("Valid Android keyCode is required")
            return
        }

        try {
            val session = remoteSession
                ?: throw IllegalStateException(
                    "Connect to TV first"
                )

            ProtectMode.check()
            session.sendKeyUp(keyCode)

            call.resolve()

        } catch (error: Exception) {
            call.reject(
                error.message ?: "Could not send key up"
            )
        }
    }

    // =====================================
    // OPEN APPS ON ANDROID TV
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
            val session = remoteSession
                ?: throw IllegalStateException(
                    "Connect to TV first"
                )

            ProtectMode.check()
            session.launchApp(appLink)

            val result = JSObject()
            result.put("success", true)
            result.put("requestSent", true)
            result.put("app", app)

            call.resolve(result)

        } catch (error: Exception) {
            call.reject(
                error.message ?: "Could not send TV app launch request"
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
        try {
            remoteSession?.close()
        } catch (_: Exception) {
        }

        remoteSession = null
    }

    // =====================================
    // PAIRING STATE
    // =====================================

    private fun stateName(state: AtvPairingState): String {
        return when (state) {
            is AtvPairingState.Idle -> "idle"
            is AtvPairingState.Connecting -> "connecting"
            is AtvPairingState.WaitingForRequestAck ->
                "waiting_request_ack"

            is AtvPairingState.WaitingForOption ->
                "waiting_option"

            is AtvPairingState.WaitingForConfigurationAck ->
                "waiting_configuration_ack"

            is AtvPairingState.AwaitingPin -> "awaiting_pin"

            is AtvPairingState.WaitingForSecretAck ->
                "waiting_secret_ack"

            is AtvPairingState.Paired -> "paired"
            is AtvPairingState.Failed -> "failed"
        }
    }

    // =====================================
    // CLOSE PAIRING
    // =====================================

    @Synchronized
    private fun closePairing() {
        try {
            pairingManager?.close()
        } catch (_: Exception) {
        }

        try {
            pairingConnection?.close()
        } catch (_: Exception) {
        }

        pairingManager = null
        pairingConnection = null
    }

    // =====================================
    // CLEANUP
    // =====================================

    override fun handleOnDestroy() {
        disconnectRemoteInternal()
        closePairing()

        discoveryManager?.stopDiscovery()
        discoveryManager = null

        super.handleOnDestroy()
    }
}

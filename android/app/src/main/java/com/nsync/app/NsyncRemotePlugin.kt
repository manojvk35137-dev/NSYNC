
package com.nsync.app

import android.content.Intent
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

    // TV DISCOVERY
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

    @PluginMethod
    fun stopDiscovery(call: PluginCall) {
        discoveryManager?.stopDiscovery()
        call.resolve()
    }

    // START PAIRING
    @PluginMethod
    fun startPairing(call: PluginCall) {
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
                connection.connect()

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

    // FINISH PAIRING
    @PluginMethod
    fun finishPairing(call: PluginCall) {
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
                val state = manager.finish(pin)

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
                                "Paired TV certificate is unavailable"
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

    // CANCEL PAIRING
    @PluginMethod
    fun cancelPairing(call: PluginCall) {
        closePairing()
        call.resolve()
    }

    // CONNECT REMOTE
    @PluginMethod
    fun connectRemote(call: PluginCall) {
        val host = call.getString("host")

        if (host.isNullOrBlank()) {
            call.reject("TV IP address is required")
            return
        }

        Thread {
            var newSession: AtvRemoteControlSession? = null

            try {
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

    // SEND REMOTE KEY
    @PluginMethod
    fun sendKey(call: PluginCall) {
        val keyCode = call.getInt("keyCode")

        if (keyCode == null || keyCode <= 0) {
            call.reject("Valid Android keyCode is required")
            return
        }

        try {
            val session = remoteSession
                ?: throw IllegalStateException("Connect to TV first")

            session.sendKey(keyCode)
            call.resolve()

        } catch (error: Exception) {
            call.reject(
                error.message ?: "Could not send remote key"
            )
        }
    }

    // SEND KEY DOWN
    @PluginMethod
    fun sendKeyDown(call: PluginCall) {
        val keyCode = call.getInt("keyCode")

        if (keyCode == null || keyCode <= 0) {
            call.reject("Valid Android keyCode is required")
            return
        }

        try {
            val session = remoteSession
                ?: throw IllegalStateException("Connect to TV first")

            session.sendKeyDown(keyCode)
            call.resolve()

        } catch (error: Exception) {
            call.reject(
                error.message ?: "Could not send key down"
            )
        }
    }

    // SEND KEY UP
    @PluginMethod
    fun sendKeyUp(call: PluginCall) {
        val keyCode = call.getInt("keyCode")

        if (keyCode == null || keyCode <= 0) {
            call.reject("Valid Android keyCode is required")
            return
        }

        try {
            val session = remoteSession
                ?: throw IllegalStateException("Connect to TV first")

            session.sendKeyUp(keyCode)
            call.resolve()

        } catch (error: Exception) {
            call.reject(
                error.message ?: "Could not send key up"
            )
        }
    }

    // OPEN TV APPS
    @PluginMethod
    fun launchApp(call: PluginCall) {

        val app = call.getString("app")?.lowercase()

        val packages = when (app) {

            "youtube" -> listOf(
                "com.google.android.youtube.tv",
                "com.google.android.youtube"
            )

            "netflix" -> listOf(
                "com.netflix.ninja"
            )

            "hotstar" -> listOf(
                "in.startv.hotstar",
                "in.jiohotstar.tv"
            )

            "vlc" -> listOf(
                "org.videolan.vlc"
            )

            else -> {
                call.reject("Unknown app")
                return
            }
        }

        val launchIntent = packages.firstNotNullOfOrNull {
            packageName ->
            context.packageManager
                .getLaunchIntentForPackage(packageName)
        }

        if (launchIntent == null) {
            call.reject(
                "App not installed or not visible on this device"
            )
            return
        }

        launchIntent.addFlags(
            Intent.FLAG_ACTIVITY_NEW_TASK
        )

        try {
            context.startActivity(launchIntent)
            call.resolve()

        } catch (error: Exception) {
            call.reject(
                error.message ?: "Could not launch app"
            )
        }
    }

    // DISCONNECT REMOTE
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

    // PAIRING STATE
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

    // CLOSE PAIRING
    @Synchronized
    private fun closePairing() {
        try {
            pairingManager?.close()
        } catch (_: Exception) {
        }

        pairingManager = null
        pairingConnection = null
    }

    // CLEANUP
    override fun handleOnDestroy() {
        disconnectRemoteInternal()
        closePairing()

        discoveryManager?.stopDiscovery()
        discoveryManager = null

        super.handleOnDestroy()
    }
}

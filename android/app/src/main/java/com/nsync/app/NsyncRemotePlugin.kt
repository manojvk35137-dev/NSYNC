
package com.nsync.app

import com.getcapacitor.Plugin
import com.getcapacitor.PluginCall
import com.getcapacitor.PluginMethod
import com.getcapacitor.annotation.CapacitorPlugin
import com.getcapacitor.JSObject

class NsyncRemotePlugin : Plugin() {

    private var discoveryManager: TvDiscoveryManager? = null
    private var pairingConnection: AtvTlsConnection? = null
    private var pairingManager: AtvPairingManager? = null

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

    @PluginMethod
    fun cancelPairing(call: PluginCall) {
        closePairing()
        call.resolve()
    }

    private fun stateName(state: AtvPairingState): String {
        return when (state) {
            is AtvPairingState.Idle -> "idle"
            is AtvPairingState.Connecting -> "connecting"
            is AtvPairingState.WaitingForRequestAck -> "waiting_request_ack"
            is AtvPairingState.WaitingForOption -> "waiting_option"
            is AtvPairingState.WaitingForConfigurationAck -> "waiting_configuration_ack"
            is AtvPairingState.AwaitingPin -> "awaiting_pin"
            is AtvPairingState.WaitingForSecretAck -> "waiting_secret_ack"
            is AtvPairingState.Paired -> "paired"
            is AtvPairingState.Failed -> "failed"
        }
    }

    @Synchronized
    private fun closePairing() {
        try {
            pairingManager?.close()
        } catch (_: Exception) {
        }

        pairingManager = null
        pairingConnection = null
    }

    override fun handleOnDestroy() {
        closePairing()
        discoveryManager?.stopDiscovery()
        discoveryManager = null
        super.handleOnDestroy()
    }
}


package com.nsync.app

import com.getcapacitor.Plugin
import com.getcapacitor.PluginCall
import com.getcapacitor.PluginMethod
import com.getcapacitor.annotation.CapacitorPlugin
import com.getcapacitor.JSObject

@CapacitorPlugin(name = "NsyncRemote")
class NsyncRemotePlugin : Plugin() {

    private var discoveryManager: TvDiscoveryManager? = null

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

    override fun handleOnDestroy() {
        discoveryManager?.stopDiscovery()
        discoveryManager = null
        super.handleOnDestroy()
    }
}

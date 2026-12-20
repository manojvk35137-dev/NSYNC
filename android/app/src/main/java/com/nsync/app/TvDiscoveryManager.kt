
package com.nsync.app

import android.content.Context
import android.net.nsd.NsdManager
import android.net.nsd.NsdServiceInfo
import android.os.Build
import android.os.Handler
import android.os.Looper

class TvDiscoveryManager(
    context: Context,
    private val listener: Listener
) {
    interface Listener {
        fun onTvFound(name: String, host: String, port: Int)
        fun onTvLost(name: String)
        fun onError(message: String)
    }

    private val nsdManager =
        context.applicationContext.getSystemService(
            Context.NSD_SERVICE
        ) as NsdManager

    private val handler = Handler(Looper.getMainLooper())
    private val serviceType = "_androidtvremote2._tcp."

    private val foundServices = mutableSetOf<String>()
    private var discovering = false

    private val discoveryListener =
        object : NsdManager.DiscoveryListener {

            override fun onDiscoveryStarted(type: String) {
                discovering = true
            }

            override fun onServiceFound(service: NsdServiceInfo) {
                if (service.serviceType.contains("androidtvremote2")) {
                    resolve(service)
                }
            }

            override fun onServiceLost(service: NsdServiceInfo) {
                handler.post {
                    foundServices.remove(service.serviceName)
                    listener.onTvLost(service.serviceName)
                }
            }

            override fun onDiscoveryStopped(type: String) {
                discovering = false
            }

            override fun onStartDiscoveryFailed(type: String, errorCode: Int) {
                discovering = false
                listener.onError("TV discovery could not start: $errorCode")
                nsdManager.stopServiceDiscovery(this)
            }

            override fun onStopDiscoveryFailed(type: String, errorCode: Int) {
                listener.onError("Could not stop discovery: $errorCode")
            }
        }

    @Suppress("DEPRECATION")
    private fun resolve(service: NsdServiceInfo) {
        nsdManager.resolveService(
            service,
            object : NsdManager.ResolveListener {

                override fun onResolveFailed(
                    serviceInfo: NsdServiceInfo,
                    errorCode: Int
                ) {
                    listener.onError(
                        "Could not resolve ${serviceInfo.serviceName}"
                    )
                }

                override fun onServiceResolved(
                    serviceInfo: NsdServiceInfo
                ) {
                    val address = serviceInfo.host
                        ?: return

                    val host = address.hostAddress
                        ?: return

                    handler.post {
                        if (foundServices.add(serviceInfo.serviceName)) {
                            listener.onTvFound(
                                serviceInfo.serviceName,
                                host,
                                serviceInfo.port
                            )
                        }
                    }
                }
            }
        )
    }

    fun startDiscovery() {
        if (discovering) return

        try {
            nsdManager.discoverServices(
                serviceType,
                NsdManager.PROTOCOL_DNS_SD,
                discoveryListener
            )
        } catch (e: Exception) {
            listener.onError(
                e.message ?: "TV discovery failed"
            )
        }
    }

    fun stopDiscovery() {
        if (!discovering) return

        try {
            nsdManager.stopServiceDiscovery(discoveryListener)
        } catch (e: Exception) {
            listener.onError(
                e.message ?: "Could not stop discovery"
            )
        }
    }
}

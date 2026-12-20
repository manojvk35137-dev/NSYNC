
package com.nsync.app

import com.getcapacitor.BridgeActivity

class MainActivity : BridgeActivity() {

    override fun onCreate(savedInstanceState: android.os.Bundle?) {
        super.onCreate(savedInstanceState)

        registerPlugin(NsyncRemotePlugin::class.java)
    }
}

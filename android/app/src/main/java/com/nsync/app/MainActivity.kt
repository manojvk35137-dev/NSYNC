
package com.nsync.app

import android.os.Bundle
import android.view.View
import com.getcapacitor.BridgeActivity

class MainActivity : BridgeActivity() {

    override fun onCreate(savedInstanceState: Bundle?) {

        // Register custom plugin BEFORE super.onCreate()
        registerPlugin(NsyncRemotePlugin::class.java)

        super.onCreate(savedInstanceState)

        hideStatusBar()
    }

    private fun hideStatusBar() {
        window.decorView.systemUiVisibility =
            View.SYSTEM_UI_FLAG_FULLSCREEN
    }

    override fun onWindowFocusChanged(hasFocus: Boolean) {
        super.onWindowFocusChanged(hasFocus)

        if (hasFocus) {
            hideStatusBar()
        }
    }
}

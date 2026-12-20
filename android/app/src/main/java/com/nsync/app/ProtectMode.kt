
package com.nsync.app

import java.util.concurrent.atomic.AtomicBoolean

/**
 * NSYNC TV Protect Mode
 * Blocks new remote operations when protection is enabled.
 */
internal object ProtectMode {

    private val enabled = AtomicBoolean(false)

    fun enable() {
        enabled.set(true)
    }

    fun disable() {
        enabled.set(false)
    }

    fun isEnabled(): Boolean {
        return enabled.get()
    }

    fun check() {
        check(!enabled.get()) {
            "TV Protect Mode is enabled. Remote operation blocked."
        }
    }
}

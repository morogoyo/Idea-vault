package com.morogoyo.ideavault.widget

/**
 * Screen-off forces the capture-only layout immediately, even if KeyguardManager
 * has not flipped to locked yet.
 */
object WidgetLockPolicy {
    fun isLocked(keyguardLocked: Boolean, forceLocked: Boolean): Boolean =
        keyguardLocked || forceLocked
}

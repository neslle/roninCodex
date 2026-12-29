package com.ronincodex.app

import android.accessibilityservice.AccessibilityService
import android.accessibilityservice.GestureDescription
import android.graphics.Path
import android.util.Log
import android.view.accessibility.AccessibilityEvent

/**
 * Performs the synthetic tap ("shot") at a calibrated screen point.
 * This service only dispatches gestures — it never reads window content.
 *
 * NOTE: synthetic input generated this way is distinguishable from a real
 * finger by some anti-automation systems. Even outside ranked matches this
 * can still trigger a game's own bot detection; that risk sits with however
 * this service is used, not with the tap mechanism itself.
 */
class FireAccessibilityService : AccessibilityService() {

    companion object {
        private const val TAG = "FireAccessibilityService"
        @Volatile var instance: FireAccessibilityService? = null
    }

    override fun onServiceConnected() {
        super.onServiceConnected()
        instance = this
    }

    override fun onDestroy() {
        super.onDestroy()
        if (instance === this) instance = null
    }

    override fun onAccessibilityEvent(event: AccessibilityEvent?) {
        // No content inspection needed: taps are driven entirely by calibrated coordinates.
    }

    override fun onInterrupt() {}

    /** Dispatches a short tap-and-release at (x, y) in screen pixel coordinates. */
    fun tapAt(x: Float, y: Float): Boolean {
        val path = Path().apply { moveTo(x, y) }
        val stroke = GestureDescription.StrokeDescription(path, 0L, 45L)
        val gesture = GestureDescription.Builder().addStroke(stroke).build()
        return dispatchGesture(
            gesture,
            object : GestureResultCallback() {
                override fun onCancelled(gestureDescription: GestureDescription?) {
                    Log.w(TAG, "Gesture cancelled at ($x, $y)")
                }
            },
            null
        )
    }
}

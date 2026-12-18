package com.spaceapp.triwindowchronos.content

import android.os.SystemClock
import kotlinx.coroutines.delay

/**
 * A static SpatialView may receive Compose frame callbacks only once a second.
 * The visible scene owns this cancellable clock. Sampling uptime from the
 * composition scope keeps ECS writes on the UI thread even when the HUD is idle.
 * Loading, leaving the volume and switching scenes cancel the effect and discard
 * the previous timestamp, so a resume never counts time spent away.
 */
internal suspend fun runStageClock(visible: () -> Boolean, frame: (Long) -> Unit) {
    var previous = SystemClock.uptimeMillis()
    while (visible()) {
        delay(16L)
        if (!visible()) break
        val now = SystemClock.uptimeMillis()
        frame((now - previous).coerceIn(0L, 64L))
        previous = now
    }
}

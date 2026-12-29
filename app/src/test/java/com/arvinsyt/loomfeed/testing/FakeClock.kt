package com.arvinsyt.loomfeed.testing

import com.arvinsyt.loomfeed.core.model.Clock
import java.time.Duration
import java.time.Instant

class FakeClock(
    initialInstant: Instant = Instant.EPOCH,
) : Clock {

    private var currentInstant: Instant = initialInstant

    override fun now(): Instant = currentInstant

    fun setNow(instant: Instant) {
        currentInstant = instant
    }

    fun advanceByMillis(millis: Long) {
        currentInstant = currentInstant.plusMillis(millis)
    }

    fun advanceBy(duration: Duration) {
        currentInstant = currentInstant.plus(duration)
    }
}

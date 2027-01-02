package com.arvinsyt.loomfeed.core.model

import java.time.Instant

fun interface Clock {
    fun now(): Instant
}

class SystemClock : Clock {
    override fun now(): Instant = Instant.now()
}

package com.arvinsyt.loomfeed.core.model

enum class NetworkStatus {
    OFFLINE,
    METERED,
    UNMETERED,
    ;

    val isOnline: Boolean
        get() = this != OFFLINE
}

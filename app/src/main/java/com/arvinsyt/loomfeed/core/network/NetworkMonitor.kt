package com.arvinsyt.loomfeed.core.network

import com.arvinsyt.loomfeed.core.model.NetworkStatus
import kotlinx.coroutines.flow.Flow

interface NetworkMonitor {
    val status: Flow<NetworkStatus>

    fun currentStatus(): NetworkStatus
}

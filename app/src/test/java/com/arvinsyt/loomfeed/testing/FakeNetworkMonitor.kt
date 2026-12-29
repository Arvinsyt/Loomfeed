package com.arvinsyt.loomfeed.testing

import com.arvinsyt.loomfeed.core.model.NetworkStatus
import com.arvinsyt.loomfeed.core.network.NetworkMonitor
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.asStateFlow

class FakeNetworkMonitor(
    initialStatus: NetworkStatus = NetworkStatus.UNMETERED,
) : NetworkMonitor {

    private val _status = MutableStateFlow(initialStatus)

    override val status: Flow<NetworkStatus> = _status.asStateFlow()

    override fun currentStatus(): NetworkStatus = _status.value

    fun setStatus(status: NetworkStatus) {
        _status.value = status
    }
}

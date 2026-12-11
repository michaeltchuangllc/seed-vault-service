package io.github.michaeltchuangllc.seedvault.demo.ui.viewmodel

import android.app.Application
import androidx.lifecycle.AndroidViewModel
import androidx.lifecycle.viewModelScope
import io.github.michaeltchuangllc.seedvault.demo.lightclient.LightClientCheck
import io.github.michaeltchuangllc.seedvault.demo.lightclient.LightClientLog
import io.github.michaeltchuangllc.seedvault.demo.lightclient.LightClientRunner
import io.github.michaeltchuangllc.seedvault.demo.ui.foundation.StateDelegate
import io.github.michaeltchuangllc.seedvault.demo.ui.foundation.StateViewModel
import io.github.michaeltchuangllc.seedvault.sdk.domain.model.LightClientNetwork
import io.github.michaeltchuangllc.seedvault.sdk.domain.model.LightClientProgress
import io.github.michaeltchuangllc.seedvault.sdk.domain.model.LightClientStatus
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

data class LightClientNetworkState(
    val network: LightClientNetwork,
    val status: LightClientStatus? = null,
    /** Why the status could not be read, e.g. the Seed Vault app has no Trusty applet. */
    val error: String? = null,
    val lastCheck: LightClientCheck? = null,
    /** How far the running check of this network is, null when none runs. */
    val progress: LightClientProgress? = null,
)

data class LightClientUiState(
    val networks: List<LightClientNetworkState> = LightClientNetwork.entries.map { LightClientNetworkState(it) },
    val busy: Boolean = false,
)

/**
 * Shows the Seed Vault light client of each network. The background job (`LightClientWorker`) keeps them up to
 * date, so the last check shown is whenever that ran; "Verify now" runs one right away.
 */
class LightClientViewModel private constructor(
    application: Application,
    private val stateDelegate: StateDelegate<LightClientUiState>,
) : AndroidViewModel(application),
    StateViewModel<LightClientUiState> by stateDelegate {
    constructor(application: Application) : this(application, StateDelegate())

    private val runner = LightClientRunner(application)

    init {
        stateDelegate.setDefaultState(LightClientUiState())
        viewModelScope.launch {
            // The background job writes the log, so the progress is read again after it
            LightClientLog.get(application).checks.collect { checks ->
                val statuses = runner.status()
                stateDelegate.updateState { state ->
                    state.copy(
                        networks =
                            state.networks.map { item ->
                                val result = statuses.getValue(item.network)
                                item.copy(
                                    status = result.getOrNull(),
                                    error = result.exceptionOrNull()?.let { it.message ?: it::class.java.simpleName },
                                    lastCheck = checks[item.network],
                                )
                            },
                    )
                }
            }
        }
    }

    fun reset(network: LightClientNetwork) {
        viewModelScope.launch {
            stateDelegate.updateState { it.copy(busy = true) }
            try {
                runner.reset(network, ::showProgress)
            } finally {
                endProgress()
            }
        }
    }

    fun verifyNow() {
        viewModelScope.launch {
            stateDelegate.updateState { it.copy(busy = true) }
            try {
                runner.check(onProgress = ::showProgress)
            } finally {
                endProgress()
            }
        }
    }

    /** Called on a background thread; [MutableStateFlow.update] is safe there. */
    private fun showProgress(progress: LightClientProgress) {
        stateDelegate.updateState { state ->
            state.copy(
                networks =
                    state.networks.map {
                        it.copy(progress = if (it.network == progress.network) progress else null)
                    },
            )
        }
    }

    private fun endProgress() {
        stateDelegate.updateState { state -> state.copy(busy = false, networks = state.networks.map { it.copy(progress = null) }) }
    }
}

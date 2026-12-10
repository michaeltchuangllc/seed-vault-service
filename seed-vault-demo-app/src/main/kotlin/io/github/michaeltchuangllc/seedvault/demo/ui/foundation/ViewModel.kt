package io.github.michaeltchuangllc.seedvault.demo.ui.foundation

import kotlinx.coroutines.CoroutineScope
import kotlinx.coroutines.flow.Flow
import kotlinx.coroutines.flow.MutableSharedFlow
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.asSharedFlow
import kotlinx.coroutines.flow.asStateFlow
import kotlinx.coroutines.flow.update
import kotlinx.coroutines.launch

/*
 * State and one-shot event helpers for the demo's view models. Copied from wallet-sdk-core
 * (`com.michaeltchuang.walletsdk.core.foundation`) so the demo keeps no dependency on it.
 * A view model exposes its [State] as a [StateFlow] and sends [ViewEvent]s (anything that needs an
 * Activity, such as launching an intent) that the UI consumes once.
 */

interface StateViewModel<State> {
    val state: StateFlow<State>
}

interface EventViewModel<ViewEvent> {
    val viewEvent: Flow<ViewEvent>
}

class StateDelegate<State> : StateViewModel<State> {
    private lateinit var _state: MutableStateFlow<State>
    override val state: StateFlow<State>
        get() = _state.asStateFlow()

    fun setDefaultState(state: State) {
        _state = MutableStateFlow(state)
    }

    fun updateState(block: (State) -> State) {
        _state.update { block(it) }
    }
}

class EventDelegate<ViewEvent> : EventViewModel<ViewEvent> {
    // replay = 0: an event is handled once and not re-delivered to a later collector
    private val _viewEvent = MutableSharedFlow<ViewEvent>(replay = 0, extraBufferCapacity = 10)
    override val viewEvent: Flow<ViewEvent> = _viewEvent.asSharedFlow()

    fun sendEvent(
        scope: CoroutineScope,
        newEvent: ViewEvent,
    ) {
        scope.launch { sendEvent(newEvent) }
    }

    suspend fun sendEvent(newEvent: ViewEvent) {
        _viewEvent.emit(newEvent)
    }
}

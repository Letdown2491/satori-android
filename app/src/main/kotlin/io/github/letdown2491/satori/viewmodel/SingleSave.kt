package io.github.letdown2491.satori.viewmodel

import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.StateFlow

/** Allows one save at a time, and shows when one is running. */
class SingleSave {
    private val _running = MutableStateFlow(false)
    val running: StateFlow<Boolean> = _running

    /** Returns false without calling [save] if another save is running. */
    suspend fun run(save: suspend () -> Boolean): Boolean {
        if (!_running.compareAndSet(false, true)) return false
        try {
            return save()
        } finally {
            _running.value = false
        }
    }
}

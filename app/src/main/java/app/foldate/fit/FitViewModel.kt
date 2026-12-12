// SPDX-License-Identifier: GPL-3.0-or-later
package app.foldate.fit

import android.os.SystemClock
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.foldate.device.DeviceProfile
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.Job
import kotlinx.coroutines.flow.MutableStateFlow
import kotlinx.coroutines.flow.SharingStarted
import kotlinx.coroutines.flow.StateFlow
import kotlinx.coroutines.flow.combine
import kotlinx.coroutines.flow.stateIn
import kotlinx.coroutines.launch

class FitViewModel(private val scanner: AppScanner) : ViewModel() {

    data class Row(val app: ScannedApp, val prediction: FitPrediction)

    data class UiState(
        val loading: Boolean = true,
        val rows: List<Row> = emptyList(),
        val error: String? = null,
    )

    private val apps = MutableStateFlow<List<ScannedApp>?>(null)
    private val profile = MutableStateFlow<DeviceProfile?>(null)
    private val error = MutableStateFlow<String?>(null)
    private var scanJob: Job? = null
    private var lastScanAt = 0L

    val state: StateFlow<UiState> = combine(apps, profile, error) { a, p, e ->
        when {
            a == null && e != null -> UiState(loading = false, error = e)
            a == null || p == null -> UiState(loading = true)
            else -> UiState(
                loading = false,
                rows = a.map { Row(it, FitRules.predict(it.facts, p.osSdk, p.innerShape)) },
            )
        }
    }.stateIn(viewModelScope, SharingStarted.WhileSubscribed(5_000), UiState())

    fun setProfile(p: DeviceProfile) {
        profile.value = p
    }

    /** Rescans installed apps. Skips if a scan ran in the last few seconds, unless forced. */
    fun refresh(force: Boolean = false) {
        val now = SystemClock.elapsedRealtime()
        if (scanJob?.isActive == true) return
        if (!force && apps.value != null && now - lastScanAt < RESCAN_GAP_MS) return
        lastScanAt = now
        scanJob = viewModelScope.launch {
            try {
                apps.value = scanner.scan()
                error.value = null
            } catch (c: CancellationException) {
                throw c
            } catch (t: Throwable) {
                error.value = t.message ?: "Couldn't read your apps."
            }
        }
    }

    private companion object {
        const val RESCAN_GAP_MS = 10_000L
    }
}

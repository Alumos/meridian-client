package app.meridian.client.ui.home

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.meridian.client.api.CinemaHome
import app.meridian.client.api.MeridianClient
import app.meridian.client.api.MeridianException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

sealed interface HomeState {
    data object Loading : HomeState
    data class Ready(val home: CinemaHome) : HomeState
    data class Failed(val message: String) : HomeState
}

class HomeViewModel(
    private val client: MeridianClient,
    private val onSessionExpired: () -> Unit,
) : ViewModel() {
    var state by mutableStateOf<HomeState>(HomeState.Loading)
        private set
    var refreshing by mutableStateOf(false)
        private set

    init {
        load()
    }

    private var loading = false

    /** Picks up new progress without a spinner; skipped until the first load is done. */
    fun refreshQuietly() {
        if (state is HomeState.Ready && !loading) load(refresh = true, quiet = true)
    }

    fun load(refresh: Boolean = false, quiet: Boolean = false) {
        loading = true
        if (!refresh) state = HomeState.Loading else if (!quiet) refreshing = true
        viewModelScope.launch {
            try {
                state = HomeState.Ready(client.home())
            } catch (e: CancellationException) {
                throw e
            } catch (e: MeridianException) {
                if (e.status == 401) onSessionExpired() else state = HomeState.Failed(e.message)
            } catch (e: Exception) {
                if (state !is HomeState.Ready) {
                    state = HomeState.Failed("连不上服务器：${e.message ?: e::class.simpleName}")
                }
            } finally {
                loading = false
                refreshing = false
            }
        }
    }
}

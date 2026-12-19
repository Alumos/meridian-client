package app.meridian.client.ui.detail

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.meridian.client.api.ItemDetail
import app.meridian.client.api.MeridianClient
import app.meridian.client.api.MeridianException
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

sealed interface DetailState {
    data object Loading : DetailState
    data class Ready(val detail: ItemDetail) : DetailState
    data class Failed(val message: String) : DetailState
}

class DetailViewModel(
    private val client: MeridianClient,
    private val itemId: String,
    private val onSessionExpired: () -> Unit,
) : ViewModel() {
    var state by mutableStateOf<DetailState>(DetailState.Loading)
        private set

    /** Season shown in the episode list; `null` until the first load picks one. */
    var season by mutableStateOf<Int?>(null)

    private var loading = false

    init {
        load()
    }

    /** Picks up new progress after playing; skipped until the first load is done. */
    fun refreshQuietly() {
        if (state is DetailState.Ready && !loading) load(quiet = true)
    }

    fun load(quiet: Boolean = false) {
        loading = true
        if (!quiet) state = DetailState.Loading
        viewModelScope.launch {
            try {
                val detail = client.item(itemId)
                if (season == null || season !in detail.playableSeasons) {
                    season = detail.playTarget()?.episode?.seasonNumber ?: detail.playableSeasons.firstOrNull()
                }
                state = DetailState.Ready(detail)
            } catch (e: CancellationException) {
                throw e
            } catch (e: MeridianException) {
                if (e.status == 401) onSessionExpired() else if (!quiet) state = DetailState.Failed(e.message)
            } catch (e: Exception) {
                if (!quiet) state = DetailState.Failed("连不上服务器：${e.message ?: e::class.simpleName}")
            } finally {
                loading = false
            }
        }
    }
}

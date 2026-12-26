package app.meridian.client.ui.detail

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.meridian.client.api.CastMember
import app.meridian.client.api.ItemCard
import app.meridian.client.api.ItemDetail
import app.meridian.client.api.MeridianClient
import app.meridian.client.api.MeridianException
import app.meridian.client.api.SkipRule
import app.meridian.client.api.people
import app.meridian.client.api.similar
import app.meridian.client.ui.player.TrackPick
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

    /** The episode picked from the list, which the page is then about; `null` for the one to watch next. */
    var chosen by mutableStateOf<String?>(null)

    /** The other films of this one's collection that are in the library. */
    var collectionItems by mutableStateOf<List<ItemCard>>(emptyList())
        private set

    /** Works in the library that share genres or cast with this one. */
    var similar by mutableStateOf<List<ItemCard>>(emptyList())
        private set

    /** Cast and crew with what it takes to look up their works; the page's own cast until they arrive, or for good. */
    var people by mutableStateOf<List<CastMember>>(emptyList())
        private set

    /** Rotten Tomatoes score in percent; arrives after the page, or never. */
    var tomatoes by mutableStateOf<Int?>(null)
        private set

    var isAdmin by mutableStateOf(false)
        private set

    /** Tracks picked here for the next playback; kept while the page lives. */
    var tracks by mutableStateOf(TrackPick())

    /** A one-line failure to show, cleared once shown. */
    var notice by mutableStateOf<String?>(null)

    /** The item's skip rules while the editor is open; `null` while loading. */
    var skipRules by mutableStateOf<List<SkipRule>?>(null)
        private set
    var skipError by mutableStateOf<String?>(null)
    var skipSaving by mutableStateOf(false)
        private set

    private var loading = false
    private var collectionLoaded: Long? = null

    init {
        load()
        viewModelScope.launch { similar = runCatching { client.similar(itemId) }.getOrDefault(emptyList()) }
        viewModelScope.launch { people = runCatching { client.people(itemId) }.getOrDefault(emptyList()) }
        viewModelScope.launch { isAdmin = runCatching { client.me().isAdmin }.getOrDefault(false) }
    }

    /**
     * Picks up new progress after playing; skipped until the first load is done. A picked episode
     * that has been watched to its end meanwhile gives way to the one to watch next.
     */
    fun refreshQuietly() {
        val before = (state as? DetailState.Ready)?.detail ?: return
        if (loading) return
        fun ItemDetail.watched() = episodes.firstOrNull { it.id == chosen }?.isPlayed == true
        val unwatched = !before.watched()
        load(quiet = true) { if (unwatched && it.watched()) chosen = null }
    }

    fun load(quiet: Boolean = false, onLoaded: (ItemDetail) -> Unit = {}) {
        loading = true
        if (!quiet) {
            state = DetailState.Loading
            viewModelScope.launch { tomatoes = runCatching { client.tomatoes(itemId) }.getOrNull() }
        }
        viewModelScope.launch {
            try {
                val detail = client.item(itemId)
                if (season == null || season !in detail.playableSeasons) {
                    season = detail.playTarget()?.episode?.seasonNumber ?: detail.playableSeasons.firstOrNull()
                }
                onLoaded(detail)
                state = DetailState.Ready(detail)
                detail.item.collection?.let { loadCollection(it.id) }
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

    private fun loadCollection(tmdbId: Long) {
        if (collectionLoaded == tmdbId) return
        collectionLoaded = tmdbId
        viewModelScope.launch {
            collectionItems = runCatching { client.collection(tmdbId).items.filter { it.id != itemId } }
                .getOrDefault(emptyList())
        }
    }

    /** Flips the favourite at once and puts it back if the server refuses. */
    fun toggleFavorite() {
        val detail = (state as? DetailState.Ready)?.detail ?: return
        val wanted = !detail.isFavorite
        setFavorite(wanted)
        act(onFailure = { setFavorite(!wanted) }) { setFavorite(client.setFavorite(itemId, wanted)) }
    }

    private fun setFavorite(value: Boolean) {
        (state as? DetailState.Ready)?.let { state = DetailState.Ready(it.detail.copy(isFavorite = value)) }
    }

    /** Marks [mediaFileId], or the whole item when it is `null`, then reloads the progress. */
    fun setPlayed(mediaFileId: String?, played: Boolean) {
        act {
            client.setPlayed(itemId, mediaFileId, played)
            load(quiet = true)
        }
    }

    fun openSkipRules() {
        skipRules = null
        skipError = null
        viewModelScope.launch {
            try {
                skipRules = client.skipRules(itemId)
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                skipRules = emptyList()
                skipError = failure(e)
            }
        }
    }

    fun saveSkipRule(rule: SkipRule, onSaved: () -> Unit) {
        skipSaving = true
        skipError = null
        viewModelScope.launch {
            try {
                skipRules = client.saveSkipRule(itemId, rule)
                onSaved()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                skipError = failure(e)
            } finally {
                skipSaving = false
            }
        }
    }

    private fun act(onFailure: () -> Unit = {}, block: suspend () -> Unit) {
        viewModelScope.launch {
            try {
                block()
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                onFailure()
                notice = failure(e)
            }
        }
    }

    private fun failure(e: Exception): String {
        if (e is MeridianException && e.status == 401) onSessionExpired()
        return (e as? MeridianException)?.message ?: "连不上服务器"
    }
}

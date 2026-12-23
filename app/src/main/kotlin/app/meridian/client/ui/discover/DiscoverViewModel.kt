package app.meridian.client.ui.discover

import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.runtime.snapshotFlow
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import app.meridian.client.api.Acquisition
import app.meridian.client.api.CalendarEntry
import app.meridian.client.api.DiscoverItem
import app.meridian.client.api.MediaRequest
import app.meridian.client.api.MeridianClient
import app.meridian.client.api.MeridianException
import app.meridian.client.api.PointsLimits
import app.meridian.client.api.ShareDrive
import app.meridian.client.api.Subscription
import app.meridian.client.api.acquire
import app.meridian.client.api.acquisitions
import app.meridian.client.api.browseSources
import app.meridian.client.api.calendar
import app.meridian.client.api.discover
import app.meridian.client.api.mediaRequests
import app.meridian.client.api.pointsLimits
import app.meridian.client.api.refreshSubscription
import app.meridian.client.api.requestMedia
import app.meridian.client.api.reviewRequest
import app.meridian.client.api.setPointsLimits
import app.meridian.client.api.shareDrives
import app.meridian.client.api.subscribe
import app.meridian.client.api.subscriptions
import app.meridian.client.api.unsubscribe
import app.meridian.client.ui.common.Pager
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.FlowPreview
import kotlinx.coroutines.flow.debounce
import kotlinx.coroutines.flow.distinctUntilChanged
import kotlinx.coroutines.launch
import java.time.LocalDate

enum class Section(val label: String) { Charts("片单"), Subscriptions("订阅"), Calendar("日历"), Requests("求片") }

data class Chart(val id: String, val label: String)

private val BuiltInCharts = listOf(
    Chart("trending_all", "本周热门"),
    Chart("trending_movie", "热门电影"),
    Chart("trending_tv", "热门剧集"),
    Chart("anime", "热门动画"),
    Chart("top_rated_movie", "高分电影"),
    Chart("bangumi_rank", "Bangumi 排行"),
    Chart(FILTERED, "筛选"),
)

/** The chart that takes filters. */
internal const val FILTERED = "discover"

@OptIn(FlowPreview::class)
class DiscoverViewModel(private val client: MeridianClient, private val onSessionExpired: () -> Unit) : ViewModel() {
    var section by mutableStateOf(Section.Charts)
        private set
    var isAdmin by mutableStateOf(false)
        private set

    var query by mutableStateOf("")

    /** What pasted shares can be opened on; `null` until known. */
    private var drives by mutableStateOf<List<ShareDrive>?>(null)

    /** The pasted link, which only an admin can open and which is never a title to look for. */
    private val link: String?
        get() = query.takeIf { text -> isAdmin && ("://" in text || drives.orEmpty().any { it.shareIn(text) != null }) }

    /** The drives that open the pasted link, none when no drive does; `null` without a link. */
    val linkDrives: List<ShareDrive>?
        get() = drives?.let { all -> link?.let { text -> all.filter { it.shareIn(text) != null } } }

    private val title: String get() = if (link == null) query.trim() else ""
    var charts by mutableStateOf(BuiltInCharts)
        private set
    var chart by mutableStateOf("trending_all")
        private set
    var filters by mutableStateOf(mapOf("kind" to "movie", "sort" to "popular"))
        private set

    /** The server's word on an empty chart, such as a missing TMDB key. */
    var chartMessage by mutableStateOf<String?>(null)
        private set

    /** One chart or search being paged; a new one starts whenever the choice changes. */
    private inner class Feed(val chart: String, val query: String, val filters: Map<String, String>) {
        private var page = 1
        private var cursor: String? = null
        private val seen = HashSet<String>()

        suspend fun load(first: Boolean): Pair<List<DiscoverItem>, Long> {
            if (first) {
                page = 1
                cursor = null
                seen.clear()
            }
            val result = client.discover(chart, query, page, cursor, filters)
            page++
            cursor = result.nextCursor
            if (this === feed) chartMessage = result.message
            // Charts shift between pages and repeat titles; grid keys must not. Nothing new ends it.
            val fresh = result.items.filter { seen.add(it.key) }
            val plugin = chart.startsWith("plugin:") && query.isEmpty()
            return fresh to if (plugin && cursor == null) 0L else Long.MAX_VALUE
        }
    }

    private var feed = Feed(chart, "", emptyMap())
    val items = Pager<DiscoverItem>(viewModelScope, onSessionExpired) { offset -> feed.load(first = offset == 0) }

    /** The title whose sheet is open. */
    var selected by mutableStateOf<DiscoverItem?>(null)

    /** An action is on its way to the server. */
    var busy by mutableStateOf(false)
        private set
    var notice by mutableStateOf<String?>(null)

    val subscriptions = Pager<Subscription>(viewModelScope, onSessionExpired) { offset ->
        client.subscriptions(offset / PAGE + 1, PAGE).let { it.items to it.total }
    }
    var downloads by mutableStateOf<List<Acquisition>>(emptyList())
        private set
    var points by mutableStateOf<PointsLimits?>(null)
        private set
    val requests = Pager<MediaRequest>(viewModelScope, onSessionExpired) { offset ->
        client.mediaRequests(offset / PAGE + 1).let { it.items to it.total }
    }
    val calendar = Pager<CalendarEntry>(viewModelScope, onSessionExpired) {
        val today = LocalDate.now()
        client.calendar(today.minusDays(7).toString(), today.plusDays(30).toString()).entries.let { it to it.size.toLong() }
    }

    init {
        items.reset()
        viewModelScope.launch {
            isAdmin = runCatching { client.me().isAdmin }.getOrDefault(false)
            refreshSection()
        }
        viewModelScope.launch {
            val more = runCatching { client.browseSources() }.getOrDefault(emptyList()).flatMap { source ->
                source.categories.map { Chart("plugin:${source.instanceId}:${it.id}", it.name) }
            }
            charts = BuiltInCharts + more
        }
        viewModelScope.launch {
            snapshotFlow { title }
                .debounce(400)
                .distinctUntilChanged()
                .collect { if (it != feed.query) restart() }
        }
        viewModelScope.launch {
            // The drives did not load earlier: with a link waiting, try again and say what is wrong.
            snapshotFlow { link != null && drives == null }.collect { missing ->
                if (missing) act {
                    drives = client.shareDrives()
                    null
                }
            }
        }
    }

    private fun restart() {
        chartMessage = null
        feed = Feed(chart, title, if (chart == FILTERED) filters else emptyMap())
        items.reset()
    }

    fun show(value: Section) {
        section = value
        refreshSection()
    }

    /** Also on coming back, when something may have been taken or finished meanwhile. */
    fun refreshSection() {
        when (section) {
            Section.Charts -> if (isAdmin) {
                viewModelScope.launch { drives = runCatching { client.shareDrives() }.getOrDefault(drives) }
            }
            Section.Subscriptions -> {
                subscriptions.refresh()
                if (isAdmin) {
                    viewModelScope.launch {
                        downloads = runCatching { client.acquisitions() }.getOrDefault(downloads).filter { it.status == "downloading" }
                    }
                    viewModelScope.launch { points = runCatching { client.pointsLimits() }.getOrDefault(points) }
                }
            }
            Section.Calendar -> calendar.refresh()
            Section.Requests -> requests.refresh()
        }
    }

    fun chooseChart(id: String) {
        if (id == chart && query.isEmpty()) return
        chart = id
        query = ""
        restart()
    }

    /** Sets one filter, or drops it when [value] is `null`. */
    fun filter(name: String, value: String?) {
        // Genres differ between films and series.
        val base = if (name == "kind") filters - "genre" else filters
        filters = if (value == null) base - name else base + (name to value)
        restart()
    }

    fun subscribe(item: DiscoverItem) = act {
        val result = client.subscribe(item)
        mark(item) { it.copy(subscribed = true) }
        when {
            result.subscription.done -> "库里已经齐了"
            result.created -> "已订阅「${item.title}」"
            else -> "之前已经订阅过"
        }
    }

    fun request(item: DiscoverItem) = act {
        client.requestMedia(item)
        mark(item) { it.copy(requested = true) }
        "已提交求片"
    }

    private fun mark(item: DiscoverItem, change: (DiscoverItem) -> DiscoverItem) {
        items.update { if (it.key == item.key) change(it) else it }
        selected = selected?.let { if (it.key == item.key) change(it) else it }
    }

    fun acquire(subscription: Subscription) = act {
        val report = client.acquire(subscription.id)
        refreshSection()
        report.note?.takeIf { it.isNotBlank() } ?: if (report.submitted > 0) "已提交 ${report.submitted} 个资源" else "没有找到合适的资源"
    }

    fun recount(subscription: Subscription) = act {
        val fresh = client.refreshSubscription(subscription.id)
        subscriptions.update { if (it.id == fresh.id) fresh else it }
        null
    }

    fun unsubscribe(subscription: Subscription) = act {
        client.unsubscribe(subscription.id)
        subscriptions.refresh()
        "已取消订阅"
    }

    fun review(request: MediaRequest, approve: Boolean) = act {
        val fresh = client.reviewRequest(request.id, approve)
        requests.update { if (it.id == fresh.id) fresh else it }
        null
    }

    fun savePoints(perRelease: Int, perDay: Int) = act {
        points = client.setPointsLimits(perRelease, perDay)
        "已保存"
    }

    /** Runs [block] unless another action is running, then shows what it returns. */
    private fun act(block: suspend () -> String?) {
        if (busy) return
        busy = true
        viewModelScope.launch {
            try {
                block()?.let { notice = it }
            } catch (e: CancellationException) {
                throw e
            } catch (e: Exception) {
                if (e is MeridianException && e.status == 401) onSessionExpired()
                notice = failureText(e)
            } finally {
                busy = false
            }
        }
    }

    private companion object {
        const val PAGE = 60
    }
}

internal fun failureText(e: Exception): String = (e as? MeridianException)?.message ?: "连不上服务器"

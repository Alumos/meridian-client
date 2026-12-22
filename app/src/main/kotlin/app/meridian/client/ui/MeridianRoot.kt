package app.meridian.client.ui

import androidx.annotation.DrawableRes
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.navigationBarsPadding
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.selection.selectable
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.MaterialTheme
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.semantics.Role
import androidx.compose.ui.unit.dp
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.Icon
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.adaptive.currentWindowAdaptiveInfo
import androidx.compose.material3.adaptive.navigationsuite.NavigationSuiteScaffold
import androidx.compose.material3.adaptive.navigationsuite.NavigationSuiteType
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.painterResource
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.navigation3.rememberViewModelStoreNavEntryDecorator
import androidx.navigation3.runtime.NavKey
import androidx.navigation3.runtime.entryProvider
import androidx.navigation3.runtime.rememberDecoratedNavEntries
import androidx.navigation3.runtime.rememberNavBackStack
import androidx.navigation3.runtime.rememberSaveableStateHolderNavEntryDecorator
import androidx.navigation3.scene.Scene
import androidx.navigation3.ui.NavDisplay
import androidx.navigationevent.NavigationEvent
import androidx.window.core.layout.WindowSizeClass
import app.meridian.client.AppContainer
import app.meridian.client.R
import app.meridian.client.SignedInScope
import app.meridian.client.api.CollectionSummary
import app.meridian.client.api.DiscoverItem
import app.meridian.client.data.Session
import app.meridian.client.ui.detail.DetailScreen
import app.meridian.client.ui.discover.DiscoverScreen
import app.meridian.client.ui.discover.ReleasesScreen
import app.meridian.client.ui.discover.ShareScreen
import app.meridian.client.ui.home.HomeScreen
import app.meridian.client.ui.library.CollectionScreen
import app.meridian.client.ui.library.ContinueScreen
import app.meridian.client.ui.library.FavoritesScreen
import app.meridian.client.ui.library.LibrariesScreen
import app.meridian.client.ui.library.LibraryScreen
import app.meridian.client.ui.login.LoginScreen
import app.meridian.client.ui.me.MeScreen
import app.meridian.client.ui.me.SettingsPage
import app.meridian.client.ui.me.SettingsScreen
import app.meridian.client.ui.player.PlayerActivity
import app.meridian.client.ui.search.SearchScreen
import kotlinx.coroutines.launch
import kotlinx.serialization.Serializable

/** Sentinel for "the stored session has not been read yet". */
private val Loading = Session("", "", "")

@Serializable
data object HomeRoute : NavKey

@Serializable
data object LibraryRoute : NavKey

@Serializable
data object DiscoverRoute : NavKey

@Serializable
data class ReleasesRoute(val item: DiscoverItem) : NavKey

@Serializable
data class ShareRoute(val link: String, val code: String? = null, val accountId: String? = null) : NavKey

@Serializable
data object SearchRoute : NavKey

@Serializable
data object MeRoute : NavKey

@Serializable
data class DetailRoute(val itemId: String) : NavKey

@Serializable
data class CollectionRoute(val tmdbId: Long, val name: String) : NavKey

@Serializable
data object FavoritesRoute : NavKey

@Serializable
data object ContinueRoute : NavKey

/** Works of one library, or of all when [libraryId] is `null`. */
@Serializable
data class BrowseRoute(val libraryId: String?) : NavKey

@Serializable
data class SettingsRoute(val page: SettingsPage) : NavKey

/** Top-level destinations; each keeps its own back stack. */
private enum class Tab(val label: String, val root: NavKey, @DrawableRes val icon: Int, @DrawableRes val selectedIcon: Int) {
    Home("首页", HomeRoute, R.drawable.ic_home, R.drawable.ic_home_filled),
    Library("片库", LibraryRoute, R.drawable.ic_library, R.drawable.ic_library_filled),
    Discover("发现", DiscoverRoute, R.drawable.ic_explore, R.drawable.ic_explore_filled),
    Search("搜索", SearchRoute, R.drawable.ic_search, R.drawable.ic_search),
    Me("我的", MeRoute, R.drawable.ic_person, R.drawable.ic_person_filled),
}

@Composable
fun MeridianRoot(container: AppContainer) {
    val session by container.sessions.session.collectAsStateWithLifecycle(initialValue = Loading)
    Surface(Modifier.fillMaxSize()) {
        when (val current = session) {
            Loading -> Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) { LoadingIndicator() }
            null -> LoginScreen(container)
            else -> {
                val signedIn = remember(current) { container.signedIn(current) }
                CompositionLocalProvider(LocalSignedIn provides signedIn) {
                    SignedInNavigation(container, signedIn)
                }
            }
        }
    }
}

/**
 * Bottom bar on phones, rail on tablets and in landscape. Every tab keeps its own stack, scroll
 * positions and view models while another tab is shown; Back at the root of a tab returns to 首页.
 */
@Composable
private fun SignedInNavigation(container: AppContainer, signedIn: SignedInScope) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val stacks = Tab.entries.associateWith { rememberNavBackStack(it.root) }
    var tab by rememberSaveable { mutableStateOf(Tab.Home) }
    val back: () -> Unit = { stacks.getValue(tab).removeLastOrNull() }
    val openLibrary: (String?) -> Unit = { stacks.getValue(tab).add(BrowseRoute(it)) }
    val expired: () -> Unit = { scope.launch { container.sessions.signOut() } }
    // Dropped here first so the screen changes at once; the server revokes the token after.
    val logOut: () -> Unit = {
        container.appScope.launch {
            container.sessions.signOut()
            signedIn.client.logout()
        }
    }
    val play: (String, String, String?) -> Unit = { fileId, title, subtitle ->
        PlayerActivity.start(context, fileId, title, subtitle)
    }
    val open: (String) -> Unit = { stacks.getValue(tab).add(DetailRoute(it)) }
    val openCollection: (CollectionSummary) -> Unit = { stacks.getValue(tab).add(CollectionRoute(it.tmdbId, it.name)) }
    val provider = entryProvider {
        entry<HomeRoute> {
            HomeScreen(
                signedIn = signedIn,
                onSessionExpired = expired,
                onOpen = open,
                onPlay = play,
                onOpenLibrary = openLibrary,
                onOpenFavorites = { stacks.getValue(tab).add(FavoritesRoute) },
                onOpenContinue = { stacks.getValue(tab).add(ContinueRoute) },
            )
        }
        entry<ContinueRoute> {
            ContinueScreen(signedIn = signedIn, onBack = back, onSessionExpired = expired, onPlay = play)
        }
        entry<FavoritesRoute> {
            FavoritesScreen(
                signedIn = signedIn,
                onBack = back,
                onSessionExpired = expired,
                onOpen = open,
            )
        }
        entry<LibraryRoute> {
            LibrariesScreen(signedIn = signedIn, onSessionExpired = expired, onOpenLibrary = openLibrary)
        }
        entry<BrowseRoute> { route ->
            LibraryScreen(
                signedIn = signedIn,
                onSessionExpired = expired,
                onOpen = open,
                onOpenCollection = openCollection,
                libraryId = route.libraryId,
                onBack = back,
            )
        }
        entry<DiscoverRoute> {
            DiscoverScreen(
                signedIn = signedIn,
                onSessionExpired = expired,
                onOpen = open,
                onFindReleases = { stacks.getValue(tab).add(ReleasesRoute(it)) },
                onOpenShare = { stacks.getValue(tab).add(ShareRoute(it)) },
            )
        }
        entry<ReleasesRoute> { route ->
            ReleasesScreen(
                signedIn = signedIn,
                item = route.item,
                onBack = back,
                onSessionExpired = expired,
                onOpenShare = { link, code, account -> stacks.getValue(tab).add(ShareRoute(link, code, account)) },
            )
        }
        entry<ShareRoute> { route ->
            ShareScreen(
                signedIn = signedIn,
                link = route.link,
                code = route.code,
                accountId = route.accountId,
                onBack = back,
                onSessionExpired = expired,
            )
        }
        entry<SearchRoute> {
            SearchScreen(signedIn = signedIn, onSessionExpired = expired, onOpen = open, onOpenCollection = openCollection)
        }
        entry<CollectionRoute> { route ->
            CollectionScreen(
                signedIn = signedIn,
                tmdbId = route.tmdbId,
                name = route.name,
                onBack = back,
                onSessionExpired = expired,
                onOpen = open,
            )
        }
        entry<MeRoute> {
            MeScreen(
                signedIn = signedIn,
                onSessionExpired = expired,
                onOpen = { stacks.getValue(tab).add(SettingsRoute(it)) },
                onLogOut = logOut,
            )
        }
        entry<SettingsRoute> { route ->
            SettingsScreen(
                signedIn = signedIn,
                page = route.page,
                onOpen = { stacks.getValue(tab).add(SettingsRoute(it)) },
                onBack = back,
            )
        }
        entry<DetailRoute> { route ->
            DetailScreen(
                signedIn = signedIn,
                itemId = route.itemId,
                onBack = back,
                onSessionExpired = expired,
                onPlay = { fileId, title, subtitle, tracks -> PlayerActivity.start(context, fileId, title, subtitle, tracks) },
                onOpen = open,
                onOpenCollection = { id, name -> stacks.getValue(tab).add(CollectionRoute(id, name)) },
            )
        }
    }
    val entries = Tab.entries.associateWith { t ->
        rememberDecoratedNavEntries(
            backStack = stacks.getValue(t),
            entryDecorators = listOf(
                rememberSaveableStateHolderNavEntryDecorator(),
                rememberViewModelStoreNavEntryDecorator(),
            ),
            entryProvider = provider,
        )
    }
    val home = entries.getValue(Tab.Home)
    // Under another tab only the home root sits below it, so one item open in two tabs never repeats.
    val shown = if (tab == Tab.Home) home else home.take(1) + entries.getValue(tab)

    // A rail whenever the window is wide, so landscape phones keep their height for the picture.
    val wide = currentWindowAdaptiveInfo().windowSizeClass.isWidthAtLeastBreakpoint(WindowSizeClass.WIDTH_DP_MEDIUM_LOWER_BOUND)
    val select: (Tab) -> Unit = { t ->
        if (t == tab) {
            val stack = stacks.getValue(t)
            while (stack.size > 1) stack.removeAt(stack.lastIndex)
        } else {
            tab = t
        }
    }
    val display: @Composable () -> Unit = {
        NavDisplay(
            entries = shown,
            onBack = {
                val stack = stacks.getValue(tab)
                if (stack.size > 1) stack.removeAt(stack.lastIndex) else tab = Tab.Home
            },
            transitionSpec = { if (initialState.tab() == targetState.tab()) pushPage() else switchTab() },
            popTransitionSpec = { if (initialState.tab() == targetState.tab()) popPage() else switchTab() },
            predictivePopTransitionSpec = { edge ->
                if (initialState.tab() == targetState.tab()) {
                    popPage(gesture = true, fromRight = edge == NavigationEvent.EDGE_RIGHT)
                } else {
                    switchTab()
                }
            },
        )
    }
    if (wide) {
        NavigationSuiteScaffold(
            layoutType = NavigationSuiteType.NavigationRail,
            navigationSuiteItems = {
                Tab.entries.forEach { t ->
                    val selected = t == tab
                    item(
                        selected = selected,
                        onClick = { select(t) },
                        icon = { Icon(painterResource(if (selected) t.selectedIcon else t.icon), contentDescription = null) },
                        label = { Text(t.label) },
                    )
                }
            },
            content = display,
        )
    } else {
        // Pages run edge to edge under a floating bar, as the artwork on 首页 should.
        Box(Modifier.fillMaxSize()) {
            CompositionLocalProvider(LocalBottomBar provides FloatingBarSpace, content = display)
            FloatingBar(
                selected = tab,
                onSelect = select,
                modifier = Modifier.align(Alignment.BottomCenter).navigationBarsPadding().padding(bottom = 12.dp),
            )
        }
    }
}

/** The tab a scene belongs to: other tabs' roots sit right above the home root (see `shown`). */
private fun Scene<NavKey>.tab(): Tab {
    val second = (previousEntries + entries).getOrNull(1) ?: return Tab.Home
    return Tab.entries.firstOrNull { it.root.toString() == second.contentKey } ?: Tab.Home
}

private val FloatingBarSpace = 88.dp

@Composable
private fun FloatingBar(selected: Tab, onSelect: (Tab) -> Unit, modifier: Modifier) {
    Surface(
        modifier = modifier,
        shape = CircleShape,
        color = MaterialTheme.colorScheme.surfaceContainer.copy(alpha = 0.94f),
        shadowElevation = 8.dp,
    ) {
        Row(Modifier.padding(6.dp), horizontalArrangement = Arrangement.spacedBy(2.dp)) {
            Tab.entries.forEach { t ->
                val on = t == selected
                Column(
                    horizontalAlignment = Alignment.CenterHorizontally,
                    modifier = Modifier
                        .clip(CircleShape)
                        .background(if (on) MaterialTheme.colorScheme.secondaryContainer else Color.Transparent)
                        .selectable(selected = on, role = Role.Tab, onClick = { onSelect(t) })
                        .padding(horizontal = 16.dp, vertical = 6.dp),
                ) {
                    val tint = if (on) MaterialTheme.colorScheme.onSecondaryContainer else MaterialTheme.colorScheme.onSurfaceVariant
                    Icon(painterResource(if (on) t.selectedIcon else t.icon), contentDescription = null, tint = tint)
                    Text(t.label, style = MaterialTheme.typography.labelMedium, color = tint)
                }
            }
        }
    }
}

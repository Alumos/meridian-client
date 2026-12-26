package app.meridian.client.ui

import androidx.annotation.DrawableRes
import androidx.compose.animation.EnterTransition
import androidx.compose.animation.ExitTransition
import androidx.compose.animation.core.LinearEasing
import androidx.compose.animation.core.tween
import androidx.compose.animation.fadeIn
import androidx.compose.animation.fadeOut
import androidx.compose.animation.togetherWith
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.WindowInsetsSides
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.calculateStartPadding
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.only
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.union
import androidx.compose.foundation.layout.windowInsetsPadding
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
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.platform.LocalWindowInfo
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.navigation3.rememberViewModelStoreNavEntryDecorator
import androidx.navigation3.runtime.NavKey
import androidx.navigation3.runtime.entryProvider
import androidx.navigation3.runtime.rememberDecoratedNavEntries
import androidx.navigation3.runtime.rememberNavBackStack
import androidx.navigation3.runtime.rememberSaveableStateHolderNavEntryDecorator
import androidx.navigation3.ui.NavDisplay
import app.meridian.client.AppContainer
import app.meridian.client.R
import app.meridian.client.SignedInScope
import app.meridian.client.api.CollectionSummary
import app.meridian.client.api.DiscoverItem
import app.meridian.client.data.Session
import app.meridian.client.ui.common.Icon
import app.meridian.client.ui.common.Loading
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
import app.meridian.client.ui.library.PersonScreen
import app.meridian.client.ui.login.LoginScreen
import app.meridian.client.ui.me.MeScreen
import app.meridian.client.ui.me.SettingsPage
import app.meridian.client.ui.me.SettingsScreen
import app.meridian.client.ui.player.PlayerActivity
import app.meridian.client.ui.player.TrackPick
import app.meridian.client.ui.search.SearchScreen
import kotlinx.collections.immutable.toImmutableList
import kotlinx.coroutines.launch
import kotlinx.serialization.Serializable
import ui.feice.mochi.basic.MochiTabBar
import ui.feice.mochi.basic.MochiTabBarDefaults
import ui.feice.mochi.basic.MochiTabItem
import ui.feice.mochi.effect.glass.LocalMochiBackdrop
import ui.feice.mochi.effect.glass.mochiBackdropSource
import ui.feice.mochi.effect.glass.rememberMochiBackdrop
import ui.feice.mochi.navigation.MochiNavHost
import ui.feice.mochi.navigation.MochiNavigationRail
import ui.feice.mochi.navigation.MochiNavigationRailDefaults
import ui.feice.mochi.navigation.rememberMochiNavigator
import ui.feice.mochi.theme.MochiDefaults

/** Sentinel for "the stored session has not been read yet". */
private val Pending = Session("", "", "")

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

/** Works in the library that a person took part in. */
@Serializable
data class PersonRoute(val personId: String, val name: String) : NavKey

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
    val session by container.sessions.session.collectAsStateWithLifecycle(initialValue = Pending)
    // Its one page is the whole app: menus, dialogs and sheets refract what this host has drawn.
    MochiNavHost(rememberMochiNavigator("app")) {
        when (val current = session) {
            Pending -> Loading(Modifier.background(MochiDefaults.groupedBackground()))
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
 * Pages fill the window under a floating glass bar: at the bottom on phones, at the side on tablets
 * and in landscape. Both share one [NavDisplay], so turning the device keeps every page as it was.
 * Every tab keeps its own stack, scroll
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
    val playPicked: (String, String, String?, TrackPick?) -> Unit = { fileId, title, subtitle, tracks ->
        signedIn.openAhead(fileId)
        PlayerActivity.start(context, fileId, title, subtitle, tracks)
    }
    val play: (String, String, String?) -> Unit = { fileId, title, subtitle -> playPicked(fileId, title, subtitle, null) }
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
        entry<PersonRoute> { route ->
            PersonScreen(signedIn, route.personId, route.name, onBack = back, onSessionExpired = expired, onOpen = open)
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
                onOpenShare = { link, account -> stacks.getValue(tab).add(ShareRoute(link, accountId = account)) },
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
                onPlay = playPicked,
                onOpen = open,
                onOpenCollection = { id, name -> stacks.getValue(tab).add(CollectionRoute(id, name)) },
                onOpenPerson = { id, name -> stacks.getValue(tab).add(PersonRoute(id, name)) },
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

    val select: (Tab) -> Unit = { t ->
        if (t == tab) {
            val stack = stacks.getValue(t)
            while (stack.size > 1) stack.removeAt(stack.lastIndex)
        } else {
            tab = t
        }
    }
    // The side whenever the window is wide, so landscape phones keep their height for the picture.
    val wide = LocalWindowInfo.current.containerDpSize.width >= WideWindow
    val side = WindowInsets.displayCutout.union(WindowInsets.systemBars).only(WindowInsetsSides.Start)
    val sidePadding = side.asPaddingValues().calculateStartPadding(LocalLayoutDirection.current)
    val backdrop = rememberMochiBackdrop()
    CompositionLocalProvider(
        LocalBottomBar provides if (wide) 0.dp else BottomBar.height + BarMargin,
        LocalSideBar provides if (wide) sidePadding + MochiNavigationRailDefaults.Width else 0.dp,
    ) {
        Box(Modifier.fillMaxSize()) {
            NavDisplay(
                entries = shown,
                onBack = {
                    val stack = stacks.getValue(tab)
                    if (stack.size > 1) stack.removeAt(stack.lastIndex) else tab = Tab.Home
                },
                modifier = Modifier.mochiBackdropSource(backdrop),
                // Pages are opaque, so the one on top fades over the other, which stays whole beneath it.
                transitionSpec = { fadeIn(tween(FadeMillis)) togetherWith ExitTransition.KeepUntilTransitionsFinished },
                popTransitionSpec = { EnterTransition.None togetherWith fadeOut(tween(FadeMillis)) },
                predictivePopTransitionSpec = { EnterTransition.None togetherWith fadeOut(tween(FadeMillis, easing = LinearEasing)) },
            )
            CompositionLocalProvider(LocalMochiBackdrop provides backdrop) {
                if (wide) {
                    MochiNavigationRail(
                        items = TabItems,
                        selectedIndex = tab.ordinal,
                        onSelect = { select(Tab.entries[it]) },
                        preset = MochiNavigationRailDefaults.FloatingPreset,
                        modifier = Modifier.align(Alignment.CenterStart).windowInsetsPadding(side),
                    )
                } else {
                    MochiTabBar(
                        selectedIndex = tab.ordinal,
                        onSelect = { select(Tab.entries[it]) },
                        onReselect = { select(Tab.entries[it]) },
                        items = TabItems,
                        modifier = Modifier.align(Alignment.BottomCenter),
                        behavior = BottomBar,
                    )
                }
            }
        }
    }
}

private const val FadeMillis = 200
private val WideWindow = 600.dp
private val BarMargin = 16.dp

/** A capsule in the middle, about three quarters of a phone wide. */
private val BottomBar = MochiTabBarDefaults.behavior(height = 60.dp, itemWidth = 62.dp)

private val TabItems = Tab.entries.map { t ->
    MochiTabItem(t.label, selectedIcon = { Icon(painterResource(t.selectedIcon), contentDescription = null, tint = it) }) {
        Icon(painterResource(t.icon), contentDescription = null, tint = it)
    }
}.toImmutableList()

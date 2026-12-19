package app.meridian.client.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.material3.LoadingIndicator
import androidx.compose.material3.Surface
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import androidx.lifecycle.viewmodel.navigation3.rememberViewModelStoreNavEntryDecorator
import androidx.navigation3.runtime.NavKey
import androidx.navigation3.runtime.entryProvider
import androidx.navigation3.runtime.rememberNavBackStack
import androidx.navigation3.runtime.rememberSaveableStateHolderNavEntryDecorator
import androidx.navigation3.ui.NavDisplay
import app.meridian.client.AppContainer
import app.meridian.client.SignedInScope
import app.meridian.client.data.Session
import app.meridian.client.ui.detail.DetailScreen
import app.meridian.client.ui.home.HomeScreen
import app.meridian.client.ui.login.LoginScreen
import app.meridian.client.ui.player.PlayerActivity
import kotlinx.coroutines.launch
import kotlinx.serialization.Serializable

/** Sentinel for "the stored session has not been read yet". */
private val Loading = Session("", "", "")

@Serializable
data object HomeRoute : NavKey

@Serializable
data class DetailRoute(val itemId: String) : NavKey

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

@Composable
private fun SignedInNavigation(container: AppContainer, signedIn: SignedInScope) {
    val context = LocalContext.current
    val scope = rememberCoroutineScope()
    val backStack = rememberNavBackStack(HomeRoute)
    val signOut: () -> Unit = { scope.launch { container.sessions.signOut() } }
    val play: (String, String, String?) -> Unit = { fileId, title, subtitle ->
        PlayerActivity.start(context, fileId, title, subtitle)
    }
    NavDisplay(
        backStack = backStack,
        onBack = { backStack.removeLastOrNull() },
        entryDecorators = listOf(
            rememberSaveableStateHolderNavEntryDecorator(),
            rememberViewModelStoreNavEntryDecorator(),
        ),
        entryProvider = entryProvider {
            entry<HomeRoute> {
                HomeScreen(
                    signedIn = signedIn,
                    onSignOut = signOut,
                    onOpen = { backStack.add(DetailRoute(it)) },
                    onPlay = play,
                )
            }
            entry<DetailRoute> { route ->
                DetailScreen(
                    signedIn = signedIn,
                    itemId = route.itemId,
                    onBack = { backStack.removeLastOrNull() },
                    onSessionExpired = signOut,
                    onPlay = play,
                )
            }
        },
    )
}

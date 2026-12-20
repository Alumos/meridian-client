package app.meridian.client.ui.me

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.lifecycle.ViewModel
import androidx.lifecycle.viewModelScope
import androidx.lifecycle.viewmodel.compose.viewModel
import app.meridian.client.R
import app.meridian.client.SignedInScope
import app.meridian.client.api.MeridianClient
import app.meridian.client.api.MeridianException
import app.meridian.client.api.SessionUser
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import kotlinx.serialization.Serializable

/** Second-level pages under 我的. */
@Serializable
enum class SettingsPage(val title: String) {
    Playback("播放设置"),
    Exo("ExoPlayer"),
    Subtitles("字幕设置"),
    Danmaku("弹幕设置"),
    Cache("缓存管理"),
    About("关于"),
}

@Composable
fun MeScreen(
    signedIn: SignedInScope,
    onSessionExpired: () -> Unit,
    onOpen: (SettingsPage) -> Unit,
    onLogOut: () -> Unit,
) {
    val vm = viewModel(key = signedIn.session.token) { AccountViewModel(signedIn.client, onSessionExpired) }
    val colors = MaterialTheme.colorScheme
    val primary = colors.primaryContainer to colors.onPrimaryContainer
    val secondary = colors.secondaryContainer to colors.onSecondaryContainer
    val tertiary = colors.tertiaryContainer to colors.onTertiaryContainer
    val neutral = colors.surfaceContainerHighest to colors.onSurfaceVariant
    Scaffold { padding ->
        SettingsColumn(padding) {
            item(key = "account") {
                Account(
                    name = vm.user?.username ?: signedIn.session.username,
                    detail = listOfNotNull(
                        vm.user?.roleLabel?.takeIf { it.isNotBlank() },
                        signedIn.session.serverUrl.substringAfter("://").trimEnd('/'),
                    ).joinToString(" · "),
                )
            }
            item(key = "player") {
                SectionTitle("播放器")
                Group(
                    listOf(
                        { Entry(SettingsPage.Playback.title, R.drawable.ic_play, primary) { onOpen(SettingsPage.Playback) } },
                        { Entry(SettingsPage.Subtitles.title, R.drawable.ic_subtitles, tertiary) { onOpen(SettingsPage.Subtitles) } },
                        { Entry(SettingsPage.Danmaku.title, R.drawable.ic_danmaku, secondary) { onOpen(SettingsPage.Danmaku) } },
                        { Entry("AI 字幕翻译", R.drawable.ic_ai, tertiary, onClick = null) },
                    ),
                )
            }
            item(key = "data") {
                SectionTitle("数据")
                Group(
                    listOf(
                        { Entry("下载管理", R.drawable.ic_download, primary, onClick = null) },
                        { Entry(SettingsPage.Cache.title, R.drawable.ic_storage, secondary) { onOpen(SettingsPage.Cache) } },
                    ),
                )
            }
            item(key = "about") {
                Spacer(Modifier.height(16.dp))
                Group(listOf({ Entry(SettingsPage.About.title, R.drawable.ic_info, neutral) { onOpen(SettingsPage.About) } }))
            }
            item(key = "logout") {
                Button(
                    onClick = onLogOut,
                    modifier = Modifier.fillMaxWidth().padding(top = 16.dp),
                    colors = ButtonDefaults.buttonColors(
                        containerColor = colors.errorContainer,
                        contentColor = colors.onErrorContainer,
                    ),
                ) { Text("退出登录") }
            }
        }
    }
}

@Composable
private fun Account(name: String, detail: String) {
    Row(
        verticalAlignment = Alignment.CenterVertically,
        horizontalArrangement = Arrangement.spacedBy(16.dp),
        modifier = Modifier.padding(horizontal = 8.dp, vertical = 16.dp),
    ) {
        Box(
            Modifier.size(64.dp).clip(CircleShape).background(MaterialTheme.colorScheme.primaryContainer),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                name.take(1).uppercase(),
                style = MaterialTheme.typography.headlineSmall,
                color = MaterialTheme.colorScheme.onPrimaryContainer,
            )
        }
        Column {
            Text(name, style = MaterialTheme.typography.titleLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(
                detail,
                style = MaterialTheme.typography.bodyMedium,
                color = MaterialTheme.colorScheme.onSurfaceVariant,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
        }
    }
}

class AccountViewModel(client: MeridianClient, onSessionExpired: () -> Unit) : ViewModel() {
    var user by mutableStateOf<SessionUser?>(null)
        private set

    init {
        viewModelScope.launch {
            try {
                user = client.me()
            } catch (e: CancellationException) {
                throw e
            } catch (e: MeridianException) {
                if (e.status == 401) onSessionExpired()
            } catch (_: Exception) {
                // The stored name stands in until the server answers.
            }
        }
    }
}

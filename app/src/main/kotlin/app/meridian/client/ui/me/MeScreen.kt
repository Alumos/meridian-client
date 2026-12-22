package app.meridian.client.ui.me

import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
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
import androidx.compose.ui.graphics.Color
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
    App("应用偏好"),
    Ai("AI 字幕翻译"),
    Playback("播放设置"),
    Interface("播放界面"),
    Gestures("播放手势"),
    Kernel("播放内核"),
    Subtitles("字幕设置"),
    Danmaku("弹幕设置"),
    Cache("缓存管理"),
    About("关于"),
    Licenses("开源许可"),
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
    // The page's name on a square of its color.
    val entry: (SettingsPage, Int, Color) -> @Composable () -> Unit = { page, icon, color -> { Entry(page.title, icon, color) { onOpen(page) } } }
    Scaffold { padding ->
        // No top bar here: rows end below the clock instead of running under it.
        SettingsColumn(
            PaddingValues(bottom = padding.calculateBottomPadding()),
            Modifier.padding(top = padding.calculateTopPadding()),
        ) {
            item(key = "account") {
                Account(
                    name = vm.user?.username ?: signedIn.session.username,
                    detail = listOfNotNull(
                        vm.user?.roleLabel?.takeIf { it.isNotBlank() },
                        signedIn.session.serverUrl.substringAfter("://").trimEnd('/'),
                    ).joinToString(" · "),
                )
            }
            item(key = "general") {
                SectionTitle("通用")
                Group(
                    listOf(
                        entry(SettingsPage.App, R.drawable.ic_palette, Blue),
                        entry(SettingsPage.Ai, R.drawable.ic_ai, Purple),
                    ),
                )
            }
            item(key = "player") {
                SectionTitle("播放器")
                Group(
                    listOf(
                        entry(SettingsPage.Playback, R.drawable.ic_play, Red),
                        entry(SettingsPage.Interface, R.drawable.ic_aspect_ratio, Orange),
                        entry(SettingsPage.Gestures, R.drawable.ic_gesture, Green),
                    ),
                )
            }
            item(key = "media") {
                SectionTitle("音视频")
                Group(
                    listOf(
                        entry(SettingsPage.Kernel, R.drawable.ic_movie, Indigo),
                        entry(SettingsPage.Subtitles, R.drawable.ic_subtitles, Teal),
                        entry(SettingsPage.Danmaku, R.drawable.ic_danmaku, Pink),
                    ),
                )
            }
            item(key = "data") {
                SectionTitle("数据")
                Group(
                    listOf(
                        { Entry("下载管理", R.drawable.ic_download, Blue, onClick = null) },
                        entry(SettingsPage.Cache, R.drawable.ic_storage, Orange),
                        entry(SettingsPage.About, R.drawable.ic_info, Grey),
                    ),
                )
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

// Fixed, so an entry is found by its color whatever the wallpaper; white icons read on all of them.
private val Blue = Color(0xFF2F80ED)
private val Purple = Color(0xFF8E5CF7)
private val Red = Color(0xFFE5484D)
private val Orange = Color(0xFFE8730C)
private val Green = Color(0xFF2E9E5B)
private val Indigo = Color(0xFF5561D6)
private val Teal = Color(0xFF0E919B)
private val Pink = Color(0xFFD9468C)
private val Grey = Color(0xFF7A7F87)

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

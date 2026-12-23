package app.meridian.client.ui.me

import androidx.annotation.DrawableRes
import androidx.compose.foundation.background
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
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
import app.meridian.client.ui.common.Icon
import app.meridian.client.ui.common.Page
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import kotlinx.serialization.Serializable
import ui.feice.mochi.basic.Text
import ui.feice.mochi.list.MochiListLeadingStyle
import ui.feice.mochi.list.MochiListRow
import ui.feice.mochi.list.MochiListSection
import ui.feice.mochi.navigation.MochiScrollEdgeDefaults
import ui.feice.mochi.theme.MochiTheme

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
    val list = rememberLazyListState()
    Page("我的", scrolled = MochiScrollEdgeDefaults.progress(list)) { padding ->
        SettingsColumn(padding, list) {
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
                MochiListSection(header = "通用") {
                    Entry(SettingsPage.App, R.drawable.ic_palette, Blue, onOpen)
                    Entry(SettingsPage.Ai, R.drawable.ic_ai, Purple, onOpen)
                }
            }
            item(key = "player") {
                MochiListSection(header = "播放器") {
                    Entry(SettingsPage.Playback, R.drawable.ic_play, Red, onOpen)
                    Entry(SettingsPage.Interface, R.drawable.ic_aspect_ratio, Orange, onOpen)
                    Entry(SettingsPage.Gestures, R.drawable.ic_gesture, Green, onOpen)
                }
            }
            item(key = "media") {
                MochiListSection(header = "音视频") {
                    Entry(SettingsPage.Kernel, R.drawable.ic_movie, Indigo, onOpen)
                    Entry(SettingsPage.Subtitles, R.drawable.ic_subtitles, Teal, onOpen)
                    Entry(SettingsPage.Danmaku, R.drawable.ic_danmaku, Pink, onOpen)
                }
            }
            item(key = "data") {
                MochiListSection(header = "数据") {
                    MochiListRow("下载管理", leading = { Tile(R.drawable.ic_download, Blue) }, leadingStyle = MochiListLeadingStyle.Tile, enabled = false)
                    Entry(SettingsPage.Cache, R.drawable.ic_storage, Orange, onOpen)
                    Entry(SettingsPage.About, R.drawable.ic_info, Grey, onOpen)
                }
            }
            item(key = "logout") {
                MochiListSection { MochiListRow("退出登录", onClick = onLogOut, destructive = true) }
            }
        }
    }
}

/** Opens [page]; its name after a white icon on a square of [color]. */
@Composable
private fun Entry(page: SettingsPage, @DrawableRes icon: Int, color: Color, onOpen: (SettingsPage) -> Unit) {
    MochiListRow(
        page.title,
        onClick = { onOpen(page) },
        leading = { Tile(icon, color) },
        leadingStyle = MochiListLeadingStyle.Tile,
        chevron = true,
    )
}

@Composable
private fun Tile(@DrawableRes icon: Int, color: Color) {
    Box(Modifier.fillMaxSize().clip(RoundedCornerShape(7.dp)).background(color), contentAlignment = Alignment.Center) {
        Icon(painterResource(icon), contentDescription = null, tint = Color.White, modifier = Modifier.size(18.dp))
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
            Modifier.size(64.dp).clip(CircleShape).background(MochiTheme.colorScheme.primaryContainer),
            contentAlignment = Alignment.Center,
        ) {
            Text(
                name.take(1).uppercase(),
                style = MochiTheme.textStyles.headlineSmall,
                color = MochiTheme.colorScheme.onPrimaryContainer,
            )
        }
        Column {
            Text(name, style = MochiTheme.textStyles.titleLarge, maxLines = 1, overflow = TextOverflow.Ellipsis)
            Text(
                detail,
                style = MochiTheme.textStyles.bodyMedium,
                color = MochiTheme.colorScheme.onSurfaceVariant,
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

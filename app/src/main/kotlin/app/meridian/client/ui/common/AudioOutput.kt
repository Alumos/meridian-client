package app.meridian.client.ui.common

import android.content.Context
import android.content.Intent
import android.content.pm.PackageManager
import android.media.MediaRouter
import android.media.MediaRouter2
import android.os.Build
import android.provider.Settings
import androidx.compose.runtime.Composable
import androidx.compose.runtime.DisposableEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.platform.LocalContext
import ui.feice.mochi.list.MochiListRow
import ui.feice.mochi.list.MochiListSection

/** A television plays through what it is wired to and has nothing to switch. */
internal fun Context.switchesAudioOutput(): Boolean = !packageManager.hasSystemFeature(PackageManager.FEATURE_LEANBACK)

/** Where the system sends sound now; opens the system's own switcher, which moves everything that plays. */
@Composable
internal fun AudioOutputSection() {
    val context = LocalContext.current
    if (!remember { context.switchesAudioOutput() }) return
    val router = remember { context.getSystemService(MediaRouter::class.java) } ?: return
    fun current() = router.getSelectedRoute(MediaRouter.ROUTE_TYPE_LIVE_AUDIO)?.getName(context)?.toString().orEmpty()
    var output by remember { mutableStateOf(current()) }
    DisposableEffect(router) {
        val changes = object : MediaRouter.SimpleCallback() {
            override fun onRouteSelected(router: MediaRouter, type: Int, info: MediaRouter.RouteInfo) {
                output = current()
            }

            override fun onRouteChanged(router: MediaRouter, info: MediaRouter.RouteInfo) {
                output = current()
            }
        }
        router.addCallback(MediaRouter.ROUTE_TYPE_LIVE_AUDIO, changes)
        onDispose { router.removeCallback(changes) }
    }
    MochiListSection(header = "播放设备") {
        MochiListRow(output, onClick = { context.openAudioOutputs() }, chevron = true)
    }
}

/**
 * The system's list of speakers, headphones and cast devices. Each Android version opens it in its
 * own way; where none works, the Bluetooth settings are the nearest thing.
 */
private fun Context.openAudioOutputs() {
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.UPSIDE_DOWN_CAKE && MediaRouter2.getInstance(this).showSystemOutputSwitcher()) return
    if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.S) {
        val dialog = Intent("com.android.systemui.action.LAUNCH_MEDIA_OUTPUT_DIALOG")
            .setPackage("com.android.systemui")
            .putExtra("package_name", packageName)
        if (packageManager.queryBroadcastReceivers(dialog, 0).isNotEmpty()) {
            sendBroadcast(dialog)
            return
        }
    }
    val panel = Intent("com.android.settings.panel.action.MEDIA_OUTPUT")
        .putExtra("com.android.settings.panel.extra.PACKAGE_NAME", packageName)
    if (Build.VERSION.SDK_INT == Build.VERSION_CODES.R && runCatching { startActivity(panel) }.isSuccess) return
    runCatching { startActivity(Intent(Settings.ACTION_BLUETOOTH_SETTINGS)) }
}

package app.meridian.client.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.runtime.Composable
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import app.meridian.client.update.Updater
import kotlinx.collections.immutable.persistentListOf
import ui.feice.mochi.basic.MochiButton
import ui.feice.mochi.basic.MochiButtonStyle
import ui.feice.mochi.basic.MochiDialog
import ui.feice.mochi.basic.MochiProgressBar
import ui.feice.mochi.basic.Text

/** Asks whether to take a newer release, and shows it coming in. */
@Composable
fun UpdateDialog(updater: Updater) {
    val step = updater.step
    MochiDialog(
        visible = updater.asking,
        onDismissRequest = updater::turnDown,
        title = "发现新版本",
        message = (step as? Updater.Step.Failed)?.reason
            ?: "${updater.release?.tag.orEmpty()}  ${"%.1f".format((updater.apk?.size ?: 0) / 1e6)} MB",
        // The dialog's own actions close it, and the download is shown in it.
        actions = persistentListOf(),
    ) {
        if (step is Updater.Step.Downloading) {
            MochiProgressBar(step.progress, Modifier.fillMaxWidth().padding(top = 12.dp))
        }
        Row(Modifier.padding(top = 20.dp), horizontalArrangement = Arrangement.spacedBy(10.dp)) {
            val loading = step is Updater.Step.Downloading
            MochiButton(updater::turnDown, Modifier.weight(1f), style = MochiButtonStyle.Tonal) {
                Text(if (loading) "取消" else "以后再说")
            }
            if (!loading) {
                MochiButton(updater::update, Modifier.weight(1f)) {
                    Text(if (step is Updater.Step.Failed) "重试" else "更新")
                }
            }
        }
    }
}

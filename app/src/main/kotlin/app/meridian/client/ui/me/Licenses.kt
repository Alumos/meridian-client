package app.meridian.client.ui.me

import android.content.Context
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.runtime.getValue
import androidx.compose.runtime.produceState
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.unit.dp
import app.meridian.client.mpv.MpvLib
import app.meridian.client.ui.player.Card
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.withContext
import ui.feice.mochi.basic.Text
import ui.feice.mochi.list.MochiListRow
import ui.feice.mochi.list.MochiListSection
import ui.feice.mochi.theme.MochiTheme

/** What the app is made of, by licence; [file] in the assets holds the licence's text. */
private enum class License(val label: String, val file: String, val works: List<String>, val native: Boolean = false) {
    Apache(
        "Apache-2.0", "apache-2.0",
        listOf("AndroidX", "Jetpack Compose", "Media3", "Kotlin", "Ktor", "OkHttp", "Coil", "Material Symbols", "mochi-compose", "Capsule", "Backdrop"),
    ),
    Lgpl("LGPL-2.1", "lgpl-2.1", listOf("mpv 0.42.0", "FFmpeg 9.1", "libplacebo 7.387.0", "FriBidi 1.0.18"), native = true),
    Dav1d("BSD-2-Clause", "dav1d", listOf("dav1d 1.5.5"), native = true),
    Ass("ISC", "libass", listOf("libass 0.17.5"), native = true),
    HarfBuzz("MIT", "harfbuzz", listOf("HarfBuzz 15.2.0"), native = true),
    FreeType("FTL", "freetype", listOf("FreeType 2.15.0"), native = true),
}

/** Works under each licence; a tap on one opens the licence below them. */
internal fun LazyListScope.licenses(open: String?, onOpen: (String?) -> Unit) {
    // A build made without libmpv holds none of its libraries.
    for (license in License.entries.filter { !it.native || MpvLib.available }) {
        item(license.name) {
            MochiListSection {
                license.works.forEach { work ->
                    MochiListRow(work, onClick = { onOpen(license.name.takeIf { it != open }) }, value = license.label)
                }
            }
        }
        if (open == license.name) {
            item("${license.name}.text") {
                val context = LocalContext.current
                val text by produceState("", license) { value = withContext(Dispatchers.IO) { context.read(license) } }
                Card {
                    Text(text, style = MochiTheme.textStyles.bodySmall, modifier = Modifier.padding(16.dp, 8.dp))
                }
            }
        }
    }
}

private fun Context.read(license: License): String =
    assets.open("licenses/${license.file}.txt").bufferedReader().use { it.readText() }

package app.meridian.client.ui.me

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.calculateEndPadding
import androidx.compose.foundation.layout.calculateStartPadding
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.LazyListState
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.unit.dp
import kotlinx.collections.immutable.toImmutableList
import ui.feice.mochi.list.MochiListDefaults
import ui.feice.mochi.list.MochiListPickerRow

/** A centered column no wider than a phone, so tablets keep short lines. */
@Composable
internal fun SettingsColumn(padding: PaddingValues, state: LazyListState, content: LazyListScope.() -> Unit) {
    val direction = LocalLayoutDirection.current
    LazyColumn(
        state = state,
        modifier = Modifier
            .padding(start = padding.calculateStartPadding(direction), end = padding.calculateEndPadding(direction))
            .fillMaxSize()
            .wrapContentWidth()
            .widthIn(max = 640.dp),
        contentPadding = PaddingValues(
            start = 16.dp,
            end = 16.dp,
            top = padding.calculateTopPadding() + 8.dp,
            bottom = padding.calculateBottomPadding() + 32.dp,
        ),
        verticalArrangement = Arrangement.spacedBy(MochiListDefaults.SectionSpacing),
        content = content,
    )
}

/** A setting with several values: the current one at the end of the row, the rest in a menu. */
@Composable
internal fun <T> Choice(title: String, options: List<Pair<T, String>>, value: T, onPick: (T) -> Unit) {
    MochiListPickerRow(
        title = title,
        options = remember(options) { options.map { it.second }.toImmutableList() },
        selectedIndex = options.indexOfFirst { it.first == value }.coerceAtLeast(0),
        onSelect = { onPick(options[it].first) },
    )
}

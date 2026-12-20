package app.meridian.client.ui.me

import androidx.annotation.DrawableRes
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.layout.wrapContentWidth
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material3.Icon
import androidx.compose.material3.ListItem
import androidx.compose.material3.ListItemDefaults
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.RadioButton
import androidx.compose.material3.Surface
import androidx.compose.material3.Switch
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.unit.dp
import app.meridian.client.R
import app.meridian.client.ui.LocalBottomBar

/** A centered column no wider than a phone, so tablets keep short lines. */
@Composable
internal fun SettingsColumn(padding: PaddingValues, content: LazyListScope.() -> Unit) {
    LazyColumn(
        modifier = Modifier.fillMaxSize().wrapContentWidth().widthIn(max = 640.dp),
        contentPadding = PaddingValues(
            start = 16.dp,
            end = 16.dp,
            top = padding.calculateTopPadding() + 8.dp,
            bottom = padding.calculateBottomPadding() + LocalBottomBar.current + 32.dp,
        ),
        verticalArrangement = Arrangement.spacedBy(8.dp),
        content = content,
    )
}

@Composable
internal fun SectionTitle(text: String) {
    Text(
        text,
        style = MaterialTheme.typography.titleSmall,
        color = MaterialTheme.colorScheme.onSurfaceVariant,
        modifier = Modifier.padding(start = 16.dp, top = 16.dp, bottom = 4.dp),
    )
}

/** Rows joined into one rounded block: large corners outside, small ones between rows. */
@Composable
internal fun Group(rows: List<@Composable () -> Unit>) {
    Column(verticalArrangement = Arrangement.spacedBy(2.dp)) {
        rows.forEachIndexed { i, row ->
            val top = if (i == 0) 24.dp else 6.dp
            val bottom = if (i == rows.lastIndex) 24.dp else 6.dp
            Surface(
                shape = RoundedCornerShape(top, top, bottom, bottom),
                color = MaterialTheme.colorScheme.surfaceContainer,
                content = row,
            )
        }
    }
}

/** One block holding free-form controls, such as sliders. */
@Composable
internal fun Card(content: @Composable () -> Unit) {
    Surface(shape = RoundedCornerShape(24.dp), color = MaterialTheme.colorScheme.surfaceContainer) {
        Column(Modifier.padding(vertical = 8.dp)) { content() }
    }
}

@Composable
internal fun Setting(
    title: String,
    enabled: Boolean = true,
    onClick: (() -> Unit)? = null,
    leading: (@Composable () -> Unit)? = null,
    trailing: (@Composable () -> Unit)? = null,
) {
    ListItem(
        leadingContent = leading,
        trailingContent = trailing,
        colors = ListItemDefaults.colors(containerColor = Color.Transparent),
        modifier = Modifier
            .then(if (onClick != null) Modifier.clickable(enabled = enabled, onClick = onClick) else Modifier)
            .alpha(if (enabled) 1f else 0.38f),
    ) {
        Text(title)
    }
}

/** A row opening a page: tinted icon, title and an arrow; without [onClick] it shows dimmed. */
@Composable
internal fun Entry(title: String, @DrawableRes icon: Int, tint: Pair<Color, Color>, onClick: (() -> Unit)?) {
    Setting(
        title,
        enabled = onClick != null,
        onClick = onClick,
        leading = {
            Box(
                Modifier.size(36.dp).clip(RoundedCornerShape(12.dp)).background(tint.first),
                contentAlignment = Alignment.Center,
            ) {
                Icon(painterResource(icon), contentDescription = null, tint = tint.second, modifier = Modifier.size(20.dp))
            }
        },
        trailing = if (onClick != null) {
            { Icon(painterResource(R.drawable.ic_chevron_right), contentDescription = null) }
        } else {
            null
        },
    )
}

@Composable
internal fun Option(title: String, selected: Boolean, enabled: Boolean = true, onClick: () -> Unit) {
    Setting(title, enabled = enabled, onClick = onClick, trailing = { RadioButton(selected = selected, onClick = null) })
}

@Composable
internal fun Toggle(title: String, checked: Boolean, onChange: (Boolean) -> Unit) {
    Setting(title, onClick = { onChange(!checked) }, trailing = { Switch(checked = checked, onCheckedChange = null) })
}

/** A plain row leading to another page; without [onClick] it shows dimmed. */
@Composable
internal fun Link(title: String, onClick: (() -> Unit)?) {
    Setting(
        title,
        enabled = onClick != null,
        onClick = onClick,
        trailing = onClick?.let { { Icon(painterResource(R.drawable.ic_chevron_right), contentDescription = null) } },
    )
}

@Composable
internal fun Value(text: String) {
    Text(text, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
}

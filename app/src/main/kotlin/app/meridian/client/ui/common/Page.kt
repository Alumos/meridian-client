package app.meridian.client.ui.common

import androidx.annotation.DrawableRes
import androidx.compose.foundation.Image
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.RowScope
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.calculateEndPadding
import androidx.compose.foundation.layout.calculateStartPadding
import androidx.compose.foundation.layout.displayCutout
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.systemBars
import androidx.compose.foundation.layout.union
import androidx.compose.runtime.Composable
import androidx.compose.runtime.CompositionLocalProvider
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.draw.drawBehind
import androidx.compose.ui.graphics.Brush
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.graphics.ColorFilter
import androidx.compose.ui.graphics.Shape
import androidx.compose.ui.graphics.compositeOver
import androidx.compose.ui.graphics.painter.Painter
import androidx.compose.ui.platform.LocalLayoutDirection
import androidx.compose.ui.res.painterResource
import androidx.compose.ui.text.TextStyle
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import app.meridian.client.R
import app.meridian.client.ui.LocalBottomBar
import app.meridian.client.ui.LocalSideBar
import kotlinx.collections.immutable.ImmutableList
import kotlinx.collections.immutable.toImmutableList
import ui.feice.mochi.basic.MochiActivityIndicator
import ui.feice.mochi.basic.MochiBarIconDropdown
import ui.feice.mochi.basic.MochiButton
import ui.feice.mochi.basic.MochiChip
import ui.feice.mochi.basic.MochiChipDefaults
import ui.feice.mochi.basic.MochiDropdown
import ui.feice.mochi.basic.MochiDropdownDefaults
import ui.feice.mochi.basic.MochiItem
import ui.feice.mochi.basic.MochiSegmentedControl
import ui.feice.mochi.basic.MochiSegmentedDefaults
import ui.feice.mochi.basic.Text
import ui.feice.mochi.effect.glass.LocalMochiBackdrop
import ui.feice.mochi.effect.glass.mochiBackdropSource
import ui.feice.mochi.effect.glass.rememberMochiBarBackdrop
import ui.feice.mochi.effect.glow.mochiPressIndication
import ui.feice.mochi.navigation.MochiBackButton
import ui.feice.mochi.navigation.MochiTitleBar
import ui.feice.mochi.navigation.MochiTitleBarDefaults
import ui.feice.mochi.shape.mochiFocusRing
import ui.feice.mochi.theme.LocalContentColor
import ui.feice.mochi.theme.MochiDefaults
import ui.feice.mochi.theme.MochiTheme

/** Room for content: clear of the system bars, cut-outs, the rail and the floating tab bar, and [bar] below the status bar. */
@Composable
internal fun pagePadding(bar: Dp = 0.dp): PaddingValues {
    val direction = LocalLayoutDirection.current
    val safe = WindowInsets.systemBars.union(WindowInsets.displayCutout).asPaddingValues()
    return PaddingValues(
        start = maxOf(LocalSideBar.current, safe.calculateStartPadding(direction)),
        top = safe.calculateTopPadding() + bar,
        end = safe.calculateEndPadding(direction),
        bottom = safe.calculateBottomPadding() + LocalBottomBar.current,
    )
}

/** These with room for the content's own margins. */
@Composable
internal fun PaddingValues.plus(horizontal: Dp = 0.dp, top: Dp = 0.dp, bottom: Dp = 0.dp): PaddingValues {
    val direction = LocalLayoutDirection.current
    return PaddingValues(
        start = calculateStartPadding(direction) + horizontal,
        top = calculateTopPadding() + top,
        end = calculateEndPadding(direction) + horizontal,
        bottom = calculateBottomPadding() + bottom,
    )
}

/**
 * A page under a glass title bar: [content] fills the window, pads itself with what it is given and
 * scrolls behind the bar. [scrolled] is how far content has gone under it, from 0 to 1; it then fades
 * out below the bar and the row pinned there, so that nothing shows through or between them.
 * [pinned] is a row of [pinnedHeight] that stays under the title.
 */
@Composable
internal fun Page(
    title: String,
    onBack: (() -> Unit)? = null,
    scrolled: () -> Float = { 0f },
    actions: (@Composable RowScope.() -> Unit)? = null,
    pinnedHeight: Dp = 0.dp,
    pinned: @Composable BoxScope.() -> Unit = {},
    content: @Composable BoxScope.(PaddingValues) -> Unit,
) {
    val background = MochiDefaults.groupedBackground()
    val backdrop = rememberMochiBarBackdrop(background)
    val padding = pagePadding(MochiTitleBarDefaults.Height + pinnedHeight)
    val sides = PaddingValues(
        start = padding.calculateStartPadding(LocalLayoutDirection.current),
        end = padding.calculateEndPadding(LocalLayoutDirection.current),
    )
    Box(Modifier.fillMaxSize().background(background)) {
        // The edge is part of what the glass samples, or the buttons would show what it hides.
        Box(Modifier.fillMaxSize().mochiBackdropSource(backdrop)) {
            content(padding)
            Box(Modifier.fillMaxWidth().height(padding.calculateTopPadding() + EdgeFade).scrollEdge({ background }, scrolled))
        }
        CompositionLocalProvider(LocalMochiBackdrop provides backdrop) {
            MochiTitleBar(
                title = title,
                modifier = Modifier.padding(sides),
                navigationIcon = onBack?.let { { MochiBackButton(onClick = it) } },
                actions = actions,
                background = Color.Transparent,
                backgroundProgress = { 0f },
            )
            if (pinnedHeight > 0.dp) {
                Box(
                    Modifier
                        .padding(sides)
                        .padding(top = padding.calculateTopPadding() - pinnedHeight)
                        .fillMaxWidth()
                        .height(pinnedHeight),
                    contentAlignment = Alignment.Center,
                    content = pinned,
                )
            }
        }
    }
}

/** How far below a bar content fades out. */
internal val EdgeFade = 20.dp

/** The page's [color] over what scrolls to the top, solid down to [EdgeFade] above the bottom and gone there. */
internal fun Modifier.scrollEdge(color: () -> Color, shown: () -> Float): Modifier = drawBehind {
    val alpha = shown().coerceIn(0f, 1f)
    if (alpha == 0f) return@drawBehind
    val solid = color()
    drawRect(Brush.verticalGradient(listOf(solid, solid.copy(alpha = 0f)), startY = size.height - EdgeFade.toPx(), endY = size.height), alpha = alpha)
}

/** What went wrong, and a way to try again, in the middle of the page. */
@Composable
internal fun Failure(message: String, onRetry: () -> Unit, modifier: Modifier = Modifier) {
    Column(
        modifier.fillMaxSize().padding(pagePadding()).padding(24.dp),
        verticalArrangement = Arrangement.spacedBy(16.dp, Alignment.CenterVertically),
        horizontalAlignment = Alignment.CenterHorizontally,
    ) {
        Text(message, style = MochiTheme.textStyles.bodyLarge)
        MochiButton(onClick = onRetry) { Text("重试") }
    }
}

@Composable
internal fun Loading(modifier: Modifier = Modifier) {
    Box(modifier.fillMaxSize().padding(pagePadding()), Alignment.Center) { Spinner() }
}

@Composable
internal fun Spinner(modifier: Modifier = Modifier) = MochiActivityIndicator(modifier, size = 28.dp)

/** [painter] in one colour, by default that of the text around it. */
@Composable
internal fun Icon(
    painter: Painter,
    contentDescription: String?,
    modifier: Modifier = Modifier,
    tint: Color = LocalContentColor.current,
) = Image(painter, contentDescription, modifier, colorFilter = ColorFilter.tint(tint))

/** A title-bar button opening a menu of [options]. */
@Composable
internal fun BarMenu(@DrawableRes icon: Int, label: String, options: List<String>, selected: Int = -1, onPick: (Int) -> Unit) {
    var open by remember { mutableStateOf(false) }
    MochiBarIconDropdown(
        expanded = open,
        onExpandedChange = { open = it },
        items = remember(options) { options.map { MochiItem(it) }.toImmutableList() },
        onItemClick = onPick,
        selectedIndex = selected,
    ) { Icon(painterResource(icon), contentDescription = label) }
}

/** One of several to switch between, in the same veil as the buttons next to it. */
@Composable
internal fun Chip(label: String, selected: Boolean, onClick: () -> Unit) {
    val text = MochiTheme.colorScheme.onSurface
    MochiChip(label, selected, onClick, colors = MochiChipDefaults.colors().copy(container = text.copy(alpha = 0.08f), content = text))
}

/**
 * Text that opens a menu of [options]. Set in a line of its own it is only the text and an arrow;
 * [veiled] makes it one of a row of [Chip]s.
 */
@Composable
internal fun TextMenu(
    label: String,
    options: List<String>,
    selected: Int,
    style: TextStyle,
    veiled: Boolean = false,
    onPick: (Int) -> Unit,
) {
    var open by remember { mutableStateOf(false) }
    val text = MochiTheme.colorScheme.onSurface
    MochiDropdown(
        expanded = open,
        onExpandedChange = { open = it },
        items = remember(options) { options.map { MochiItem(it) }.toImmutableList() },
        onItemClick = onPick,
        selectedIndex = selected,
        colors = MochiDropdownDefaults.dropdownColors()
            .copy(buttonColor = if (veiled) text.copy(alpha = 0.08f) else Color.Transparent, buttonContentColor = text),
        buttonMinHeight = if (veiled) MochiChipDefaults.Height else 40.dp,
        buttonPadding = if (veiled) PaddingValues(start = 14.dp, end = 8.dp) else PaddingValues(0.dp),
    ) {
        Text(label, style = style)
        Icon(painterResource(R.drawable.ic_chevron_down), contentDescription = null, Modifier.size(if (veiled) 18.dp else 22.dp))
    }
}

/** Picks one of a few [items]. In the dark the picked one is the lighter: wallpaper colours leave the default darker than its track. */
@Composable
internal fun Segments(items: ImmutableList<String>, selected: Int, onSelect: (Int) -> Unit, modifier: Modifier = Modifier) {
    val scheme = MochiTheme.colorScheme
    MochiSegmentedControl(
        selectedIndex = selected,
        onSelect = onSelect,
        items = items,
        modifier = modifier,
        colors = if (scheme.isDark) {
            MochiSegmentedDefaults.colors(
                track = scheme.onSurface.copy(alpha = 0.1f).compositeOver(scheme.background),
                thumb = scheme.onSurface.copy(alpha = 0.28f).compositeOver(scheme.background),
            )
        } else {
            MochiSegmentedDefaults.colors()
        },
    )
}

/** Cut to [shape] and tappable all over: lights up under the finger, and is ringed when reached with a remote. */
@Composable
internal fun Modifier.tappable(shape: Shape, enabled: Boolean = true, onClick: () -> Unit): Modifier = this
    .clip(shape)
    .mochiFocusRing(shape)
    .clickable(interactionSource = null, indication = mochiPressIndication(shape), enabled = enabled, onClick = onClick)

package app.meridian.client.ui.common

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.unit.dp
import ui.feice.mochi.basic.MochiButtonColors
import ui.feice.mochi.basic.MochiButtonDefaults
import ui.feice.mochi.basic.MochiButtonStyle
import ui.feice.mochi.basic.MochiSheet
import ui.feice.mochi.basic.MochiSheetHeader
import ui.feice.mochi.basic.MochiTextField
import ui.feice.mochi.basic.MochiToastHost
import ui.feice.mochi.basic.Text
import ui.feice.mochi.basic.rememberMochiSheetState
import ui.feice.mochi.basic.rememberMochiToastState
import ui.feice.mochi.theme.MochiTheme

/** A glass sheet from the bottom, shown as long as it is composed; [content] and [action] get what closes it. */
@Composable
internal fun Sheet(
    title: String,
    onDismiss: () -> Unit,
    action: (@Composable (close: () -> Unit) -> Unit)? = null,
    content: @Composable ColumnScope.(close: () -> Unit) -> Unit,
) {
    val state = rememberMochiSheetState()
    LaunchedEffect(state) { state.show() }
    MochiSheet(state, onDismiss = onDismiss) {
        MochiSheetHeader(title, actions = action?.let { { it(state::hide) } })
        content(state::hide)
    }
}

/** Shows [text] for a moment over whatever is on screen; [onShown] takes it back. */
@Composable
internal fun Notice(text: String?, onShown: () -> Unit) {
    val toasts = rememberMochiToastState()
    LaunchedEffect(text) {
        text?.let {
            onShown()
            toasts.show(it)
        }
    }
    MochiToastHost(toasts)
}

/** A text field under its name. */
@Composable
internal fun Field(
    label: String,
    value: String,
    onValueChange: (String) -> Unit,
    modifier: Modifier = Modifier,
    placeholder: String = "",
    secure: Boolean = false,
    keyboard: KeyboardOptions = KeyboardOptions.Default,
    trailing: (@Composable () -> Unit)? = null,
) {
    Column(modifier, verticalArrangement = Arrangement.spacedBy(6.dp)) {
        Text(
            label,
            style = MochiTheme.textStyles.labelLarge,
            color = MochiTheme.colorScheme.onSurfaceVariant,
            modifier = Modifier.padding(start = 16.dp),
        )
        MochiTextField(
            value = value,
            onValueChange = onValueChange,
            placeholder = placeholder,
            secure = secure,
            clearButton = trailing == null,
            keyboardOptions = keyboard,
            trailing = trailing,
            modifier = Modifier.fillMaxWidth(),
        )
    }
}

/** Buttons lying in a tinted page: a veil of the text colour instead of a grey of their own. */
@Composable
internal fun veiledButton(): MochiButtonColors {
    val text = MochiTheme.colorScheme.onSurface
    return MochiButtonDefaults.colors(MochiButtonStyle.Tonal).copy(container = text.copy(alpha = 0.1f), content = text)
}

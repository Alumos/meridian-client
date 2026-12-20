package app.meridian.client.ui

import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import app.meridian.client.SignedInScope

val LocalSignedIn = staticCompositionLocalOf<SignedInScope> { error("not signed in") }

/** Room the floating tab bar takes above the system navigation bar; lists end that much higher. */
val LocalBottomBar = compositionLocalOf<Dp> { 0.dp }

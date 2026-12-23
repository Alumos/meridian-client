package app.meridian.client.ui

import androidx.compose.runtime.compositionLocalOf
import androidx.compose.runtime.staticCompositionLocalOf
import androidx.compose.ui.unit.Dp
import androidx.compose.ui.unit.dp
import app.meridian.client.SignedInScope

val LocalSignedIn = staticCompositionLocalOf<SignedInScope> { error("not signed in") }

/** Room the floating tab bar takes above the system navigation bar; content ends that much higher. */
val LocalBottomBar = compositionLocalOf<Dp> { 0.dp }

/** Room the floating rail takes at the start of a wide window, a cut-out there included. */
val LocalSideBar = compositionLocalOf<Dp> { 0.dp }

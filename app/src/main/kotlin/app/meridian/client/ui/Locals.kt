package app.meridian.client.ui

import androidx.compose.runtime.staticCompositionLocalOf
import app.meridian.client.SignedInScope

val LocalSignedIn = staticCompositionLocalOf<SignedInScope> { error("not signed in") }

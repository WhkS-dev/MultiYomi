package multiyomi.ui

import androidx.compose.runtime.ProvidableCompositionLocal
import androidx.compose.runtime.staticCompositionLocalOf

/**
 * Set by HomeScreen for the screens shown in its bottom-bar tabs. When present, a top bar with no
 * back button shows a ☰ button in its place that opens the More page.
 */
val LocalHomeMenuAction: ProvidableCompositionLocal<(() -> Unit)?> = staticCompositionLocalOf { null }

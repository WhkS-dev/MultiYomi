package multiyomi.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.shape.CircleShape
import androidx.compose.foundation.text.BasicTextField
import androidx.compose.foundation.text.KeyboardActions
import androidx.compose.foundation.text.KeyboardOptions
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.Search
import androidx.compose.material.icons.outlined.TravelExplore
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.saveable.rememberSaveable
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.SolidColor
import androidx.compose.ui.platform.LocalFocusManager
import androidx.compose.ui.platform.LocalSoftwareKeyboardController
import androidx.compose.ui.text.input.ImeAction
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp

/**
 * Search bar shown under the title of the Novels, Manga and Anime library tabs.
 *
 * Off ("Library"): filters the saved entries of that tab as you type.
 * On ("Global"): pressing search looks the text up in every source of that type instead.
 */
@Composable
fun LibrarySearchBar(
    query: String?,
    onQueryChange: (String?) -> Unit,
    libraryHint: String,
    globalHint: String,
    onGlobalSearch: (String) -> Unit,
    modifier: Modifier = Modifier,
) {
    var global by rememberSaveable { mutableStateOf(false) }
    var globalText by rememberSaveable { mutableStateOf("") }
    val text = if (global) globalText else query.orEmpty()
    val focusManager = LocalFocusManager.current
    val keyboard = LocalSoftwareKeyboardController.current

    fun submit() {
        if (global && text.isNotBlank()) onGlobalSearch(text.trim())
        focusManager.clearFocus()
        keyboard?.hide()
    }

    Surface(
        shape = CircleShape,
        color = MaterialTheme.colorScheme.surfaceContainerHigh,
        modifier = modifier
            .fillMaxWidth()
            .padding(horizontal = 12.dp, vertical = 4.dp)
            .height(48.dp),
    ) {
        Row(
            verticalAlignment = Alignment.CenterVertically,
            modifier = Modifier.padding(start = 16.dp, end = 6.dp),
        ) {
            Icon(
                imageVector = if (global) Icons.Outlined.TravelExplore else Icons.Outlined.Search,
                contentDescription = null,
                tint = MaterialTheme.colorScheme.onSurfaceVariant,
            )
            Box(
                contentAlignment = Alignment.CenterStart,
                modifier = Modifier
                    .weight(1f)
                    .padding(horizontal = 12.dp),
            ) {
                if (text.isEmpty()) {
                    Text(
                        text = if (global) globalHint else libraryHint,
                        style = MaterialTheme.typography.bodyLarge,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                        maxLines = 1,
                        overflow = TextOverflow.Ellipsis,
                    )
                }
                BasicTextField(
                    value = text,
                    onValueChange = {
                        if (global) globalText = it else onQueryChange(it.ifEmpty { null })
                    },
                    singleLine = true,
                    textStyle = MaterialTheme.typography.bodyLarge.copy(color = MaterialTheme.colorScheme.onSurface),
                    cursorBrush = SolidColor(MaterialTheme.colorScheme.primary),
                    keyboardOptions = KeyboardOptions(imeAction = ImeAction.Search),
                    keyboardActions = KeyboardActions(onSearch = { submit() }),
                    modifier = Modifier.fillMaxWidth(),
                )
            }
            if (text.isNotEmpty()) {
                IconButton(onClick = { if (global) globalText = "" else onQueryChange(null) }) {
                    Icon(Icons.Outlined.Close, contentDescription = "Clear")
                }
            }
            FilterChip(
                selected = global,
                onClick = {
                    // Carry the text across so switching mode doesn't lose it.
                    if (global) {
                        onQueryChange(globalText.ifEmpty { null })
                    } else {
                        globalText = query.orEmpty()
                        onQueryChange(null)
                    }
                    global = !global
                },
                label = { Text("Global") },
            )
        }
    }
}

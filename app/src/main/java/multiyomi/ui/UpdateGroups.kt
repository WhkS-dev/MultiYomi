package multiyomi.ui

import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.lazy.LazyListScope
import androidx.compose.foundation.lazy.items
import androidx.compose.material3.Badge
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.Immutable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.alpha
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import eu.kanade.presentation.components.relativeDateText
import eu.kanade.presentation.entries.components.ItemCover
import tachiyomi.core.common.preference.PreferenceStore
import tachiyomi.presentation.core.components.ListGroupHeader
import uy.kohesive.injekt.Injekt
import uy.kohesive.injekt.api.get
import java.time.Instant
import java.time.LocalDate
import java.time.ZoneId

object UpdatesPreferences {
    private val store: PreferenceStore by lazy { Injekt.get<PreferenceStore>() }

    /** Updates tabs show one row per title ("3 new chapters") instead of one row per chapter. */
    fun groupByTitle() = store.getBoolean("multiyomi_updates_group_by_title", true)
}

/** One title that got new chapters or episodes on one day. */
@Immutable
data class UpdateGroup(
    val date: LocalDate,
    val entryId: Long,
    val title: String,
    /** Anything ItemCover/Coil can load: MangaCover, AnimeCover or a URL. */
    val cover: Any?,
    val newCount: Int,
    val unconsumedCount: Int,
)

sealed interface UpdateGroupUiModel {
    data class Header(val date: LocalDate) : UpdateGroupUiModel
    data class Group(val group: UpdateGroup) : UpdateGroupUiModel
}

fun epochMillisToLocalDate(millis: Long): LocalDate =
    Instant.ofEpochMilli(millis).atZone(ZoneId.systemDefault()).toLocalDate()

/**
 * Collapses per-chapter updates (newest first) into one row per title per day, with date headers.
 * The order of first appearance is kept, so the most recently updated title comes first.
 */
fun <T> groupUpdatesByTitle(
    updates: List<T>,
    dateFetch: (T) -> Long,
    entryId: (T) -> Long,
    title: (T) -> String,
    cover: (T) -> Any?,
    consumed: (T) -> Boolean,
): List<UpdateGroupUiModel> {
    val groups = LinkedHashMap<Pair<LocalDate, Long>, MutableList<T>>()
    updates.forEach { update ->
        val key = epochMillisToLocalDate(dateFetch(update)) to entryId(update)
        groups.getOrPut(key) { mutableListOf() }.add(update)
    }
    val result = mutableListOf<UpdateGroupUiModel>()
    var lastDate: LocalDate? = null
    groups.forEach { (key, items) ->
        val (date, id) = key
        if (date != lastDate) {
            result += UpdateGroupUiModel.Header(date)
            lastDate = date
        }
        val first = items.first()
        result += UpdateGroupUiModel.Group(
            UpdateGroup(
                date = date,
                entryId = id,
                title = title(first),
                cover = cover(first),
                newCount = items.size,
                unconsumedCount = items.count { !consumed(it) },
            ),
        )
    }
    return result
}

/**
 * @param unit "chapter" or "episode"; pluralised with an "s".
 */
fun LazyListScope.groupedUpdatesItems(
    keyPrefix: String,
    uiModels: List<UpdateGroupUiModel>,
    unit: String,
    onClick: (UpdateGroup) -> Unit,
) {
    items(
        items = uiModels,
        contentType = { if (it is UpdateGroupUiModel.Header) "header" else "group" },
        key = {
            when (it) {
                is UpdateGroupUiModel.Header -> "$keyPrefix-header-${it.date}"
                is UpdateGroupUiModel.Group -> "$keyPrefix-${it.group.date}-${it.group.entryId}"
            }
        },
    ) { model ->
        when (model) {
            is UpdateGroupUiModel.Header -> ListGroupHeader(text = relativeDateText(model.date))
            is UpdateGroupUiModel.Group -> UpdateGroupRow(model.group, unit, onClick = { onClick(model.group) })
        }
    }
}

@Composable
private fun UpdateGroupRow(
    group: UpdateGroup,
    unit: String,
    onClick: () -> Unit,
) {
    val allConsumed = group.unconsumedCount == 0
    Row(
        verticalAlignment = Alignment.CenterVertically,
        modifier = Modifier
            .fillMaxWidth()
            .clickable(onClick = onClick)
            .height(64.dp)
            .padding(horizontal = 16.dp, vertical = 6.dp),
    ) {
        ItemCover.Square(
            data = group.cover,
            modifier = Modifier
                .padding(vertical = 2.dp)
                .fillMaxHeight()
                .alpha(if (allConsumed) 0.5f else 1f),
        )
        Column(
            modifier = Modifier
                .weight(1f)
                .padding(horizontal = 16.dp)
                .alpha(if (allConsumed) 0.6f else 1f),
        ) {
            Text(
                text = group.title,
                style = MaterialTheme.typography.bodyMedium,
                maxLines = 1,
                overflow = TextOverflow.Ellipsis,
            )
            Text(
                text = "${group.newCount} new $unit${if (group.newCount == 1) "" else "s"}",
                style = MaterialTheme.typography.bodySmall,
                maxLines = 1,
                modifier = Modifier.alpha(0.7f),
            )
        }
        if (!allConsumed) {
            Badge { Text(group.unconsumedCount.toString()) }
        }
    }
}

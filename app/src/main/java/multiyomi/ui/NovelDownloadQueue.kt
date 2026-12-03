package multiyomi.ui

import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.items
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.outlined.Close
import androidx.compose.material.icons.outlined.ErrorOutline
import androidx.compose.material3.CircularProgressIndicator
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import eu.kanade.tachiyomi.data.download.manga.model.MangaDownload
import multiyomi.novel.NovelDownloadManager
import multiyomi.novel.NovelQueueItem

/** The novel part of the Downloads page: one row per queued chapter, grouped by novel. */
@Composable
fun NovelDownloadQueue(
    items: List<NovelQueueItem>,
    manager: NovelDownloadManager,
    contentPadding: PaddingValues = PaddingValues(),
) {
    if (items.isEmpty()) {
        EmptySection("No novel downloads")
        return
    }
    LazyColumn(Modifier.fillMaxSize(), contentPadding = contentPadding) {
        items.groupBy { it.novelId }.forEach { (novelId, chapters) ->
            item(key = "novel-$novelId") {
                Text(
                    text = "${chapters.first().novelTitle} (${chapters.size})",
                    style = MaterialTheme.typography.titleSmall,
                    maxLines = 1,
                    overflow = TextOverflow.Ellipsis,
                    modifier = Modifier.padding(start = 16.dp, end = 16.dp, top = 8.dp, bottom = 2.dp),
                )
            }
            items(chapters, key = { "chapter-${it.chapterId}" }) { item ->
                Row(
                    verticalAlignment = Alignment.CenterVertically,
                    modifier = Modifier
                        .fillMaxWidth()
                        .padding(start = 16.dp, end = 4.dp),
                ) {
                    Column(Modifier.weight(1f)) {
                        Text(item.chapterName, style = MaterialTheme.typography.bodyMedium, maxLines = 1, overflow = TextOverflow.Ellipsis)
                        Text(
                            text = when (item.state) {
                                MangaDownload.State.DOWNLOADING -> "Downloading…"
                                MangaDownload.State.ERROR -> "Failed"
                                else -> "Queued"
                            },
                            style = MaterialTheme.typography.bodySmall,
                            color = if (item.state == MangaDownload.State.ERROR) {
                                MaterialTheme.colorScheme.error
                            } else {
                                MaterialTheme.colorScheme.onSurfaceVariant
                            },
                        )
                    }
                    when (item.state) {
                        MangaDownload.State.DOWNLOADING -> CircularProgressIndicator(Modifier.padding(12.dp).size(20.dp), strokeWidth = 2.dp)
                        MangaDownload.State.ERROR -> Icon(
                            Icons.Outlined.ErrorOutline,
                            contentDescription = null,
                            tint = MaterialTheme.colorScheme.error,
                            modifier = Modifier.padding(12.dp),
                        )
                        else -> IconButton(onClick = { manager.cancel(listOf(item.chapterId)) }) {
                            Icon(Icons.Outlined.Close, contentDescription = "Cancel")
                        }
                    }
                }
            }
        }
    }
}

@Composable
fun EmptySection(text: String) {
    Box(Modifier.fillMaxSize(), contentAlignment = Alignment.Center) {
        Text(text, style = MaterialTheme.typography.bodyMedium, color = MaterialTheme.colorScheme.onSurfaceVariant)
    }
}

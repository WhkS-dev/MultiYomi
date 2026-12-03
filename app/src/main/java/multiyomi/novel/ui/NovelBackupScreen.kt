package multiyomi.novel.ui

import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.automirrored.outlined.ArrowBack
import androidx.compose.material3.Button
import androidx.compose.material3.Card
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Text
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.unit.dp
import cafe.adriel.voyager.navigator.LocalNavigator
import cafe.adriel.voyager.navigator.currentOrThrow
import eu.kanade.presentation.util.Screen
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch
import multiyomi.novel.backup.LNReaderImporter
import multiyomi.novel.backup.NovelBackupManager
import multiyomi.novel.backup.RestoreResult
import tachiyomi.presentation.core.components.material.Scaffold
import uy.kohesive.injekt.Injekt
import uy.kohesive.injekt.api.get
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

/** Novel backups and imports. Manga and anime backups stay in Settings → Data and storage. */
class NovelBackupScreen : Screen() {

    @OptIn(ExperimentalMaterial3Api::class)
    @Composable
    override fun Content() {
        val navigator = LocalNavigator.currentOrThrow
        val scope = rememberCoroutineScope()
        val backups = remember { Injekt.get<NovelBackupManager>() }
        val lnreader = remember { Injekt.get<LNReaderImporter>() }
        var busy by remember { mutableStateOf<String?>(null) }
        var message by remember { mutableStateOf<String?>(null) }

        fun run(label: String, block: suspend () -> String) {
            busy = label
            message = null
            scope.launch {
                message = try {
                    block()
                } catch (e: CancellationException) {
                    throw e
                } catch (e: Exception) {
                    "Failed: ${e.message ?: e}"
                }
                busy = null
            }
        }

        val exportLauncher = rememberLauncherForActivityResult(ActivityResultContracts.CreateDocument("application/octet-stream")) { uri ->
            uri ?: return@rememberLauncherForActivityResult
            run("Exporting…") { "Saved ${backups.export(uri)} novels" }
        }
        val restoreLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
            uri ?: return@rememberLauncherForActivityResult
            run("Restoring…") { backups.restore(uri).describe() }
        }
        val lnreaderLauncher = rememberLauncherForActivityResult(ActivityResultContracts.OpenDocument()) { uri ->
            uri ?: return@rememberLauncherForActivityResult
            run("Importing from LNReader…") { lnreader.import(uri).describe() }
        }

        Scaffold(
            topBar = {
                TopAppBar(
                    title = { Text("Novel backup & import") },
                    navigationIcon = {
                        IconButton(onClick = navigator::pop) {
                            Icon(Icons.AutoMirrored.Outlined.ArrowBack, contentDescription = "Back")
                        }
                    },
                )
            },
        ) { contentPadding ->
            Column(
                Modifier
                    .padding(contentPadding)
                    .verticalScroll(rememberScrollState())
                    .padding(16.dp),
                verticalArrangement = Arrangement.spacedBy(16.dp),
            ) {
                Section(
                    title = "Multiyomi novel backup",
                    text = "Your novel library, categories, read progress, bookmarks, history, plugin repos and " +
                        "installed plugins. Manga and anime are backed up separately in Settings → Data and storage.",
                ) {
                    Button(
                        onClick = {
                            val date = SimpleDateFormat("yyyy-MM-dd_HH-mm", Locale.US).format(Date())
                            exportLauncher.launch("multiyomi_novels_$date.mynovel")
                        },
                        enabled = busy == null,
                        modifier = Modifier.fillMaxWidth(),
                    ) { Text("Create novel backup") }
                    OutlinedButton(
                        onClick = { restoreLauncher.launch(arrayOf("*/*")) },
                        enabled = busy == null,
                        modifier = Modifier.fillMaxWidth(),
                    ) { Text("Restore novel backup") }
                }
                Section(
                    title = "Import from LNReader",
                    text = "Pick an LNReader backup (.zip from LNReader → Settings → Backup). Library novels, " +
                        "categories, read chapters, bookmarks and progress are added; existing novels are merged. " +
                        "Needed plugins are installed from the LNReader repository.",
                ) {
                    Button(
                        onClick = { lnreaderLauncher.launch(arrayOf("application/zip", "application/octet-stream", "*/*")) },
                        enabled = busy == null,
                        modifier = Modifier.fillMaxWidth(),
                    ) { Text("Import LNReader backup") }
                }
                Section(
                    title = "Tachiyomi, Mihon, Aniyomi",
                    text = "Their backups (.tachibk / .proto.gz) hold manga and anime and restore in " +
                        "Settings → Data and storage → Restore backup.",
                ) {}
                busy?.let {
                    Text(it)
                    LinearProgressIndicator(Modifier.fillMaxWidth())
                }
                message?.let { Text(it, style = MaterialTheme.typography.bodyMedium) }
            }
        }
    }
}

@Composable
private fun Section(title: String, text: String, content: @Composable () -> Unit) {
    Card(Modifier.fillMaxWidth()) {
        Column(Modifier.padding(16.dp), verticalArrangement = Arrangement.spacedBy(8.dp)) {
            Text(title, style = MaterialTheme.typography.titleMedium)
            Text(text, style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.onSurfaceVariant)
            content()
        }
    }
}

private fun RestoreResult.describe(): String = buildString {
    append("Added $novels novels ($chapters chapters).")
    if (missingPlugins.isNotEmpty()) {
        append(" Install these plugins to read them: ${missingPlugins.sorted().joinToString()}.")
    }
}

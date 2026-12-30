package dev.anilbeesetti.nextplayer.feature.player.ui

import android.content.ClipData
import android.content.ClipboardManager
import android.content.Context
import android.widget.Toast
import androidx.activity.compose.BackHandler
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.contract.ActivityResultContracts
import androidx.annotation.OptIn
import androidx.compose.animation.AnimatedVisibility
import androidx.compose.animation.slideInHorizontally
import androidx.compose.animation.slideOutHorizontally
import androidx.compose.foundation.background
import androidx.compose.foundation.clickable
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.BoxScope
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.WindowInsets
import androidx.compose.foundation.layout.asPaddingValues
import androidx.compose.foundation.layout.fillMaxHeight
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.safeDrawing
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.widthIn
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.lazy.rememberLazyListState
import androidx.compose.foundation.shape.RoundedCornerShape
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.rounded.Bookmark
import androidx.compose.material.icons.rounded.Close
import androidx.compose.material.icons.rounded.Delete
import androidx.compose.material.icons.rounded.Edit
import androidx.compose.material.icons.rounded.FileDownload
import androidx.compose.material.icons.rounded.FileUpload
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.FilledTonalButton
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.rememberCoroutineScope
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.draw.clip
import androidx.compose.ui.graphics.Color
import androidx.compose.ui.platform.LocalConfiguration
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.media3.common.Player
import androidx.media3.common.util.UnstableApi
import androidx.media3.common.util.Util.getStringForTime
import dev.anilbeesetti.nextplayer.core.model.LectureBookmark
import dev.anilbeesetti.nextplayer.core.ui.R as coreUiR
import dev.anilbeesetti.nextplayer.feature.player.service.exportBookmarksAsJson
import dev.anilbeesetti.nextplayer.feature.player.service.exportBookmarksAsMarkdown
import dev.anilbeesetti.nextplayer.feature.player.service.formatBookmarkTimestamp
import dev.anilbeesetti.nextplayer.feature.player.service.parseBookmarks
import dev.anilbeesetti.nextplayer.feature.player.state.CuesState
import kotlinx.coroutines.Dispatchers
import kotlinx.coroutines.delay
import kotlinx.coroutines.launch
import kotlinx.coroutines.withContext

@OptIn(UnstableApi::class)
@Composable
internal fun BoxScope.TranscriptSideDrawer(
    show: Boolean,
    mediaId: String?,
    player: Player,
    cuesState: CuesState,
    bookmarks: List<LectureBookmark>,
    onSeekTo: (Long) -> Unit,
    onRenameBookmark: (Long, String) -> Unit,
    onImportBookmarks: (List<Pair<Long, String>>, (Int) -> Unit) -> Unit,
    onDeleteBookmark: (Long) -> Unit,
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    val configuration = LocalConfiguration.current
    val coroutineScope = rememberCoroutineScope()
    val activeMediaId = mediaId ?: player.currentMediaItem?.mediaId
    val mediaTitle = player.currentMediaItem?.mediaMetadata?.title?.toString()
    val subtitleUris = remember(activeMediaId) {
        player.currentMediaItem?.localConfiguration?.subtitleConfigurations
            ?.map { it.uri }
            .orEmpty()
    }

    var fileCues by remember(activeMediaId) { mutableStateOf<List<TranscriptCue>>(emptyList()) }
    val liveFallbackCues = remember(activeMediaId) { mutableStateListOf<TranscriptCue>() }
    var searchQuery by remember(activeMediaId) { mutableStateOf("") }
    var autoScroll by remember { mutableStateOf(true) }
    var selectedTab by remember { mutableIntStateOf(0) }
    var currentPosMs by remember { mutableStateOf(0L) }
    var editingBookmark by remember { mutableStateOf<LectureBookmark?>(null) }
    var editLabelDraft by remember { mutableStateOf("") }
    var showImportDialog by remember { mutableStateOf(false) }
    var importDraft by remember { mutableStateOf("") }
    var showExportDialog by remember { mutableStateOf(false) }

    val importFileLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.OpenDocument(),
    ) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        coroutineScope.launch {
            val content = withContext(Dispatchers.IO) {
                runCatching {
                    context.contentResolver.openInputStream(uri)?.bufferedReader()?.use {
                        it.readText()
                    }
                }.getOrNull()
            }
            if (content != null) {
                importDraft = content
            } else {
                Toast.makeText(
                    context,
                    coreUiR.string.bookmarks_import_read_failed,
                    Toast.LENGTH_SHORT,
                ).show()
            }
        }
    }

    val exportJsonLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("application/json"),
    ) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        val payload = exportBookmarksAsJson(
            bookmarks = bookmarks,
            mediaUri = activeMediaId,
            title = mediaTitle,
        )
        coroutineScope.launch {
            val saved = withContext(Dispatchers.IO) {
                runCatching {
                    context.contentResolver.openOutputStream(uri)?.bufferedWriter()?.use {
                        it.write(payload)
                    } != null
                }.getOrDefault(false)
            }
            Toast.makeText(
                context,
                if (saved) {
                    coreUiR.string.bookmarks_exported_file
                } else {
                    coreUiR.string.bookmarks_export_failed
                },
                Toast.LENGTH_SHORT,
            ).show()
        }
    }

    val exportMarkdownLauncher = rememberLauncherForActivityResult(
        contract = ActivityResultContracts.CreateDocument("text/markdown"),
    ) { uri ->
        if (uri == null) return@rememberLauncherForActivityResult
        val payload = exportBookmarksAsMarkdown(
            bookmarks = bookmarks,
            title = mediaTitle,
        )
        coroutineScope.launch {
            val saved = withContext(Dispatchers.IO) {
                runCatching {
                    context.contentResolver.openOutputStream(uri)?.bufferedWriter()?.use {
                        it.write(payload)
                    } != null
                }.getOrDefault(false)
            }
            Toast.makeText(
                context,
                if (saved) {
                    coreUiR.string.bookmarks_exported_file
                } else {
                    coreUiR.string.bookmarks_export_failed
                },
                Toast.LENGTH_SHORT,
            ).show()
        }
    }

    LaunchedEffect(
        activeMediaId,
        subtitleUris,
    ) {
        fileCues = loadTranscriptCues(
            context = context,
            subtitleUris = subtitleUris,
        )
    }

    LaunchedEffect(cuesState.currentCues) {
        val text = cuesState.currentCues?.cues
            ?.mapNotNull { it.text?.toString()?.trim()?.takeIf { value -> value.isNotEmpty() } }
            ?.joinToString(separator = " ")
            ?: return@LaunchedEffect
        val pos = player.currentPosition.coerceAtLeast(0L)
        val last = liveFallbackCues.lastOrNull()
        if (last == null || last.text != text) {
            liveFallbackCues.add(
                TranscriptCue(
                    startMs = pos,
                    endMs = pos + 3000L,
                    text = text,
                ),
            )
            if (liveFallbackCues.size > 400) {
                liveFallbackCues.removeAt(0)
            }
        }
    }

    LaunchedEffect(
        show,
        player,
    ) {
        while (show) {
            currentPosMs = player.currentPosition.coerceAtLeast(0L)
            delay(500L)
        }
    }

    val allCues = fileCues.ifEmpty { liveFallbackCues.toList() }
    val filteredCues = remember(
        allCues,
        searchQuery,
    ) {
        val q = searchQuery.trim()
        if (q.isEmpty()) {
            allCues
        } else {
            allCues.filter {
                it.text.contains(
                    other = q,
                    ignoreCase = true,
                )
            }
        }
    }
    val activeCueIndex = remember(
        filteredCues,
        currentPosMs,
    ) {
        filteredCues.indexOfLast { it.startMs <= currentPosMs }
    }
    val listState = rememberLazyListState()

    LaunchedEffect(
        show,
        selectedTab,
        activeCueIndex,
        autoScroll,
    ) {
        if (show && selectedTab == 0 && autoScroll && activeCueIndex >= 0) {
            listState.animateScrollToItem(activeCueIndex)
        }
    }

    val maxDrawerWidth = (configuration.screenWidthDp * 0.42f).dp.coerceAtMost(380.dp)
    val safePadding = WindowInsets.safeDrawing.asPaddingValues()

    BackHandler(
        enabled = show,
        onBack = onDismiss,
    )

    AnimatedVisibility(
        visible = show,
        modifier = Modifier.align(Alignment.CenterEnd),
        enter = slideInHorizontally { it },
        exit = slideOutHorizontally { it },
    ) {
        Surface(
            modifier = Modifier
                .widthIn(max = maxDrawerWidth)
                .fillMaxWidth()
                .fillMaxHeight(),
            shape = RoundedCornerShape(
                topStart = 16.dp,
                bottomStart = 16.dp,
            ),
            color = MaterialTheme.colorScheme.surface.copy(alpha = 0.94f),
            tonalElevation = 6.dp,
        ) {
            Column(
                modifier = Modifier
                    .padding(safePadding)
                    .padding(12.dp),
            ) {
                Row(
                    modifier = Modifier.fillMaxWidth(),
                    verticalAlignment = Alignment.CenterVertically,
                ) {
                    Text(
                        text = stringResource(coreUiR.string.transcript_drawer_title),
                        style = MaterialTheme.typography.titleMedium,
                        modifier = Modifier.weight(1f),
                    )
                    if (selectedTab == 0) {
                        FilterChip(
                            selected = autoScroll,
                            onClick = { autoScroll = !autoScroll },
                            label = {
                                Text(text = stringResource(coreUiR.string.transcript_auto_scroll))
                            },
                        )
                    }
                    IconButton(onClick = onDismiss) {
                        Icon(
                            imageVector = Icons.Rounded.Close,
                            contentDescription = null,
                        )
                    }
                }

                Row(
                    modifier = Modifier.fillMaxWidth(),
                    horizontalArrangement = Arrangement.spacedBy(8.dp),
                ) {
                    FilterChip(
                        selected = selectedTab == 0,
                        onClick = { selectedTab = 0 },
                        label = {
                            Text(text = stringResource(coreUiR.string.transcript_tab_subtitles))
                        },
                    )
                    FilterChip(
                        selected = selectedTab == 1,
                        onClick = { selectedTab = 1 },
                        label = {
                            val tabLabel = stringResource(coreUiR.string.transcript_tab_bookmarks)
                            Text(text = "$tabLabel (${bookmarks.size})")
                        },
                    )
                }

                Spacer(modifier = Modifier.height(8.dp))

                if (selectedTab == 0) {
                    OutlinedTextField(
                        value = searchQuery,
                        onValueChange = { searchQuery = it },
                        placeholder = {
                            Text(text = stringResource(coreUiR.string.transcript_search_hint))
                        },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Spacer(modifier = Modifier.height(8.dp))

                    if (filteredCues.isEmpty()) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .weight(1f),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(
                                text = stringResource(coreUiR.string.transcript_empty),
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    } else {
                        LazyColumn(
                            state = listState,
                            modifier = Modifier.weight(1f),
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            itemsIndexed(filteredCues) { idx, cue ->
                                val isActive = idx == activeCueIndex
                                val bg = if (isActive) {
                                    MaterialTheme.colorScheme.primaryContainer.copy(alpha = 0.7f)
                                } else {
                                    Color.Transparent
                                }
                                Column(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clip(RoundedCornerShape(10.dp))
                                        .background(bg)
                                        .clickable { onSeekTo(cue.startMs) }
                                        .padding(
                                            horizontal = 10.dp,
                                            vertical = 8.dp,
                                        ),
                                ) {
                                    Text(
                                        text = getStringForTime(cue.startMs),
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.primary,
                                    )
                                    Text(
                                        text = cue.text,
                                        style = MaterialTheme.typography.bodyMedium,
                                        maxLines = 4,
                                        overflow = TextOverflow.Ellipsis,
                                    )
                                }
                            }
                        }
                    }
                } else {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        OutlinedButton(
                            onClick = {
                                importDraft = ""
                                showImportDialog = true
                            },
                            modifier = Modifier.weight(1f),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.FileUpload,
                                contentDescription = null,
                                modifier = Modifier.size(16.dp),
                            )
                            Spacer(modifier = Modifier.size(6.dp))
                            Text(text = stringResource(coreUiR.string.import_bookmarks))
                        }
                        OutlinedButton(
                            onClick = { showExportDialog = true },
                            enabled = bookmarks.isNotEmpty(),
                            modifier = Modifier.weight(1f),
                        ) {
                            Icon(
                                imageVector = Icons.Rounded.FileDownload,
                                contentDescription = null,
                                modifier = Modifier.size(16.dp),
                            )
                            Spacer(modifier = Modifier.size(6.dp))
                            Text(text = stringResource(coreUiR.string.export_bookmarks))
                        }
                    }

                    Spacer(modifier = Modifier.height(8.dp))

                    if (bookmarks.isEmpty()) {
                        Box(
                            modifier = Modifier
                                .fillMaxWidth()
                                .weight(1f),
                            contentAlignment = Alignment.Center,
                        ) {
                            Text(
                                text = stringResource(coreUiR.string.bookmarks_empty),
                                style = MaterialTheme.typography.bodyMedium,
                                color = MaterialTheme.colorScheme.onSurfaceVariant,
                            )
                        }
                    } else {
                        LazyColumn(
                            modifier = Modifier.weight(1f),
                            verticalArrangement = Arrangement.spacedBy(6.dp),
                        ) {
                            itemsIndexed(bookmarks) { _, bookmark ->
                                Row(
                                    modifier = Modifier
                                        .fillMaxWidth()
                                        .clip(RoundedCornerShape(10.dp))
                                        .background(
                                            MaterialTheme.colorScheme.surfaceVariant.copy(
                                                alpha = 0.4f,
                                            ),
                                        )
                                        .clickable { onSeekTo(bookmark.positionMs) }
                                        .padding(
                                            horizontal = 10.dp,
                                            vertical = 8.dp,
                                        ),
                                    verticalAlignment = Alignment.CenterVertically,
                                    horizontalArrangement = Arrangement.spacedBy(6.dp),
                                ) {
                                    Icon(
                                        imageVector = Icons.Rounded.Bookmark,
                                        contentDescription = null,
                                        tint = Color(0xFFFFD54F),
                                        modifier = Modifier.size(18.dp),
                                    )
                                    Column(modifier = Modifier.weight(1f)) {
                                        Text(
                                            text = getStringForTime(bookmark.positionMs),
                                            style = MaterialTheme.typography.labelSmall,
                                            color = MaterialTheme.colorScheme.primary,
                                        )
                                        val fallbackLabel = stringResource(
                                            coreUiR.string.bookmark_default_label,
                                            getStringForTime(bookmark.positionMs),
                                        )
                                        Text(
                                            text = bookmark.label.ifBlank { fallbackLabel },
                                            style = MaterialTheme.typography.bodyMedium,
                                            maxLines = 2,
                                            overflow = TextOverflow.Ellipsis,
                                        )
                                    }
                                    IconButton(
                                        onClick = {
                                            editingBookmark = bookmark
                                            editLabelDraft = bookmark.label
                                        },
                                    ) {
                                        Icon(
                                            imageVector = Icons.Rounded.Edit,
                                            contentDescription = stringResource(
                                                coreUiR.string.edit_bookmark,
                                            ),
                                            modifier = Modifier.size(18.dp),
                                        )
                                    }
                                    IconButton(
                                        onClick = { onDeleteBookmark(bookmark.id) },
                                    ) {
                                        Icon(
                                            imageVector = Icons.Rounded.Delete,
                                            contentDescription = stringResource(
                                                coreUiR.string.delete_bookmark,
                                            ),
                                            modifier = Modifier.size(18.dp),
                                        )
                                    }
                                }
                            }
                        }
                    }
                }
            }
        }
    }

    editingBookmark?.let { target ->
        AlertDialog(
            onDismissRequest = { editingBookmark = null },
            title = {
                Text(text = stringResource(coreUiR.string.rename_bookmark_title))
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Text(
                        text = formatBookmarkTimestamp(target.positionMs),
                        style = MaterialTheme.typography.labelMedium,
                        color = MaterialTheme.colorScheme.primary,
                    )
                    OutlinedTextField(
                        value = editLabelDraft,
                        onValueChange = { editLabelDraft = it },
                        placeholder = {
                            Text(text = stringResource(coreUiR.string.bookmark_label_hint))
                        },
                        singleLine = true,
                        modifier = Modifier.fillMaxWidth(),
                    )
                }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        onRenameBookmark(
                            target.id,
                            editLabelDraft,
                        )
                        editingBookmark = null
                    },
                ) {
                    Text(text = stringResource(coreUiR.string.save))
                }
            },
            dismissButton = {
                TextButton(onClick = { editingBookmark = null }) {
                    Text(text = stringResource(coreUiR.string.cancel))
                }
            },
        )
    }

    if (showImportDialog) {
        val parsedEntries = remember(importDraft) { parseBookmarks(importDraft) }
        AlertDialog(
            onDismissRequest = { showImportDialog = false },
            title = {
                Text(text = stringResource(coreUiR.string.import_bookmarks_title))
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    Row(
                        modifier = Modifier.fillMaxWidth(),
                        horizontalArrangement = Arrangement.spacedBy(8.dp),
                    ) {
                        OutlinedButton(
                            onClick = {
                                importFileLauncher.launch(
                                    arrayOf(
                                        "application/json",
                                        "text/plain",
                                        "text/markdown",
                                        "text/*",
                                        "*/*",
                                    ),
                                )
                            },
                            modifier = Modifier.weight(1f),
                        ) {
                            Text(text = stringResource(coreUiR.string.import_from_file))
                        }
                        OutlinedButton(
                            onClick = {
                                val clipboard = context.getSystemService(
                                    Context.CLIPBOARD_SERVICE,
                                ) as? ClipboardManager
                                val clipText = clipboard?.primaryClip
                                    ?.takeIf { it.itemCount > 0 }
                                    ?.getItemAt(0)
                                    ?.coerceToText(context)
                                    ?.toString()
                                if (!clipText.isNullOrBlank()) {
                                    importDraft = clipText
                                }
                            },
                            modifier = Modifier.weight(1f),
                        ) {
                            Text(text = stringResource(coreUiR.string.paste_clipboard))
                        }
                    }
                    OutlinedTextField(
                        value = importDraft,
                        onValueChange = { importDraft = it },
                        placeholder = {
                            Text(text = stringResource(coreUiR.string.import_bookmarks_hint))
                        },
                        minLines = 4,
                        maxLines = 8,
                        modifier = Modifier.fillMaxWidth(),
                    )
                    Text(
                        text = if (parsedEntries.isNotEmpty()) {
                            stringResource(
                                coreUiR.string.bookmarks_detected_count,
                                parsedEntries.size,
                            )
                        } else {
                            stringResource(coreUiR.string.bookmarks_import_empty)
                        },
                        style = MaterialTheme.typography.labelSmall,
                        color = MaterialTheme.colorScheme.onSurfaceVariant,
                    )
                }
            },
            confirmButton = {
                TextButton(
                    enabled = parsedEntries.isNotEmpty(),
                    onClick = {
                        val toImport = parsedEntries.map { it.positionMs to it.label }
                        onImportBookmarks(toImport) { importedCount ->
                            val msg = if (importedCount > 0) {
                                context.getString(
                                    coreUiR.string.bookmarks_imported_count,
                                    importedCount,
                                )
                            } else {
                                context.getString(coreUiR.string.bookmarks_import_none_new)
                            }
                            Toast.makeText(
                                context,
                                msg,
                                Toast.LENGTH_SHORT,
                            ).show()
                        }
                        showImportDialog = false
                    },
                ) {
                    Text(text = stringResource(coreUiR.string.import_action))
                }
            },
            dismissButton = {
                TextButton(onClick = { showImportDialog = false }) {
                    Text(text = stringResource(coreUiR.string.cancel))
                }
            },
        )
    }

    if (showExportDialog) {
        val baseExportName = remember(mediaTitle) {
            mediaTitle
                ?.substringBeforeLast('.')
                ?.replace(
                    regex = Regex("[^A-Za-z0-9._-]+"),
                    replacement = "_",
                )
                ?.trim('_')
                ?.take(40)
                ?.ifBlank { "bookmarks" }
                ?: "bookmarks"
        }
        AlertDialog(
            onDismissRequest = { showExportDialog = false },
            title = {
                Text(text = stringResource(coreUiR.string.export_bookmarks_title))
            },
            text = {
                Column(verticalArrangement = Arrangement.spacedBy(8.dp)) {
                    FilledTonalButton(
                        onClick = {
                            val jsonText = exportBookmarksAsJson(
                                bookmarks = bookmarks,
                                mediaUri = activeMediaId,
                                title = mediaTitle,
                            )
                            copyTextToClipboard(
                                context = context,
                                label = "Next Player Bookmarks JSON",
                                text = jsonText,
                            )
                            Toast.makeText(
                                context,
                                coreUiR.string.bookmarks_copied_json,
                                Toast.LENGTH_SHORT,
                            ).show()
                            showExportDialog = false
                        },
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text(text = stringResource(coreUiR.string.export_copy_json))
                    }
                    FilledTonalButton(
                        onClick = {
                            val mdText = exportBookmarksAsMarkdown(
                                bookmarks = bookmarks,
                                title = mediaTitle,
                            )
                            copyTextToClipboard(
                                context = context,
                                label = "Next Player Bookmarks Markdown",
                                text = mdText,
                            )
                            Toast.makeText(
                                context,
                                coreUiR.string.bookmarks_copied_markdown,
                                Toast.LENGTH_SHORT,
                            ).show()
                            showExportDialog = false
                        },
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text(text = stringResource(coreUiR.string.export_copy_markdown))
                    }
                    OutlinedButton(
                        onClick = {
                            showExportDialog = false
                            exportJsonLauncher.launch("${baseExportName}_bookmarks.json")
                        },
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text(text = stringResource(coreUiR.string.export_save_json))
                    }
                    OutlinedButton(
                        onClick = {
                            showExportDialog = false
                            exportMarkdownLauncher.launch("${baseExportName}_bookmarks.md")
                        },
                        modifier = Modifier.fillMaxWidth(),
                    ) {
                        Text(text = stringResource(coreUiR.string.export_save_markdown))
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = { showExportDialog = false }) {
                    Text(text = stringResource(coreUiR.string.cancel))
                }
            },
        )
    }
}

private fun copyTextToClipboard(context: Context, label: String, text: String) {
    val clipboard = context.getSystemService(Context.CLIPBOARD_SERVICE) as? ClipboardManager
        ?: return
    clipboard.setPrimaryClip(
        ClipData.newPlainText(
            label,
            text,
        ),
    )
}

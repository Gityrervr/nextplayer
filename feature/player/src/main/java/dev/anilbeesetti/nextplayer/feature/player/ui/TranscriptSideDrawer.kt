package dev.anilbeesetti.nextplayer.feature.player.ui

import androidx.activity.compose.BackHandler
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
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableIntStateOf
import androidx.compose.runtime.mutableStateListOf
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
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
import dev.anilbeesetti.nextplayer.feature.player.state.CuesState
import kotlinx.coroutines.delay

@OptIn(UnstableApi::class)
@Composable
internal fun BoxScope.TranscriptSideDrawer(
    show: Boolean,
    mediaId: String?,
    player: Player,
    cuesState: CuesState,
    bookmarks: List<LectureBookmark>,
    onSeekTo: (Long) -> Unit,
    onDeleteBookmark: (Long) -> Unit,
    onDismiss: () -> Unit,
) {
    val context = LocalContext.current
    val configuration = LocalConfiguration.current
    val activeMediaId = mediaId ?: player.currentMediaItem?.mediaId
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
                                    horizontalArrangement = Arrangement.spacedBy(8.dp),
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
}

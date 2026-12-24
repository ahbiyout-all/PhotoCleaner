package com.ahbiyout.photocleaner.ui

import android.Manifest
import android.app.Activity
import android.content.Intent
import android.os.Build
import android.widget.Toast
import androidx.activity.compose.rememberLauncherForActivityResult
import androidx.activity.result.IntentSenderRequest
import androidx.activity.result.contract.ActivityResultContracts
import androidx.compose.foundation.gestures.detectTransformGestures
import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.ColumnScope
import androidx.compose.foundation.layout.PaddingValues
import androidx.compose.foundation.layout.Row
import androidx.compose.foundation.layout.Spacer
import androidx.compose.foundation.layout.fillMaxSize
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.layout.height
import androidx.compose.foundation.layout.heightIn
import androidx.compose.foundation.layout.padding
import androidx.compose.foundation.layout.size
import androidx.compose.foundation.layout.width
import androidx.compose.foundation.lazy.LazyColumn
import androidx.compose.foundation.lazy.LazyRow
import androidx.compose.foundation.lazy.items
import androidx.compose.foundation.lazy.itemsIndexed
import androidx.compose.foundation.selection.toggleable
import androidx.compose.material.icons.Icons
import androidx.compose.material.icons.filled.Delete
import androidx.compose.material.icons.filled.Info
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.Card
import androidx.compose.material3.Checkbox
import androidx.compose.material3.DropdownMenu
import androidx.compose.material3.DropdownMenuItem
import androidx.compose.material3.ExperimentalMaterial3Api
import androidx.compose.material3.FilterChip
import androidx.compose.material3.Icon
import androidx.compose.material3.IconButton
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Scaffold
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.material3.TopAppBar
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.graphics.graphicsLayer
import androidx.compose.ui.input.pointer.pointerInput
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.platform.LocalContext
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.window.Dialog
import androidx.compose.ui.window.DialogProperties
import androidx.compose.ui.res.stringResource
import coil.compose.AsyncImage
import com.ahbiyout.photocleaner.data.Grouping
import com.ahbiyout.photocleaner.data.MediaKind
import com.ahbiyout.photocleaner.data.Photo
import com.ahbiyout.photocleaner.data.TrashEntry
import com.ahbiyout.photocleaner.data.WorkspaceEntry
import com.ahbiyout.photocleaner.data.VideoFormatFilter
import com.ahbiyout.photocleaner.data.videoFormatOf
import com.ahbiyout.photocleaner.data.detectVideoFormat
import com.ahbiyout.photocleaner.R
import java.io.File
import java.text.SimpleDateFormat
import java.util.Date
import java.util.Locale

@Composable
internal fun ColumnScope.PhotoListContent(
    state: PhotoViewModel.UiState,
    ui: PhotoScreenState,
    vm: PhotoViewModel,
    visibleGroups: List<Grouping.PhotoGroup<Photo>>,
    visiblePhotos: List<Photo>,
    hasActiveFilters: Boolean,
    allViewTitle: String
) {
            if (state.showAllPhotos) {
                LazyColumn(
                    modifier = Modifier.weight(1f).fillMaxWidth(),
                    contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 16.dp, bottom = 32.dp),
                    verticalArrangement = Arrangement.spacedBy(8.dp)
                ) {
                    item {
                        Text(
                            when {
                                ui.showSelectedOnly -> stringResource(R.string.selected_items_count, visiblePhotos.size)
                                hasActiveFilters -> stringResource(R.string.all_view_count_filtered, allViewTitle, visiblePhotos.size)
                                else -> stringResource(R.string.all_view_count, allViewTitle, visiblePhotos.size)
                            },
                            style = MaterialTheme.typography.titleMedium
                        )
                        Text(stringResource(R.string.workspace_select_hint),
                            style = MaterialTheme.typography.bodySmall,
                            color = MaterialTheme.colorScheme.onSurfaceVariant,
                            modifier = Modifier.padding(bottom = 4.dp)
                        )
                        if (hasActiveFilters && !ui.showSelectedOnly) {
                            TextButton(onClick = { vm.clearFiltersForAllView() }) {
                                Text(stringResource(R.string.action_clear_filters))
                            }
                        }
                    }
                    items(visiblePhotos.chunked(2), key = { row -> row.first().id }) { row ->
                        Row(
                            modifier = Modifier.fillMaxWidth(),
                            horizontalArrangement = Arrangement.spacedBy(8.dp)
                        ) {
                            row.forEach { photo ->
                                val checked = photo in ui.selected
                                Card(
                                    modifier = Modifier
                                        .weight(1f)
                                        .height(170.dp)
                                        .toggleable(value = checked, onValueChange = { on ->
                                            ui.selected = if (on) ui.selected + photo else ui.selected - photo
                                        })
                                ) {
                                    Box {
                                        AsyncImage(
                                            model = photo.uri,
                                            contentDescription = photo.name,
                                            contentScale = ContentScale.Crop,
                                            modifier = Modifier.fillMaxSize()
                                        )
                                        if (photo.mediaKind == MediaKind.VIDEO) {
                                            Surface(
                                                color = MaterialTheme.colorScheme.scrim.copy(alpha = 0.55f),
                                                modifier = Modifier.align(Alignment.BottomStart).padding(6.dp)
                                            ) {
                                                Text(
                                                    "${stringResource(videoFormatOf(photo).labelRes)} ${formatDuration(photo.durationMs)}",
                                                    style = MaterialTheme.typography.bodySmall,
                                                    color = MaterialTheme.colorScheme.onPrimary,
                                                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                                                )
                                            }
                                        }
                                        if (photo.mediaKind == MediaKind.IMAGE && photo.blurScore >= 0 && photo.blurScore < BLUR_THRESHOLD) {
                                            Surface(
                                                color = MaterialTheme.colorScheme.error.copy(alpha = 0.85f),
                                                modifier = Modifier.align(Alignment.BottomEnd).padding(6.dp)
                                            ) {
                                                Text(
                                                    stringResource(R.string.blur_score_short, photo.blurScore),
                                                    style = MaterialTheme.typography.bodySmall,
                                                    color = MaterialTheme.colorScheme.onError,
                                                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                                                )
                                            }
                                        }
                                        if (checked) {
                                            Surface(
                                                color = MaterialTheme.colorScheme.primary.copy(alpha = 0.28f),
                                                modifier = Modifier.fillMaxSize()
                                            ) {}
                                            Surface(
                                                color = MaterialTheme.colorScheme.primary,
                                                modifier = Modifier
                                                    .align(Alignment.TopStart)
                                                    .padding(6.dp)
                                            ) {
                                                Text(
                                                    "✓",
                                                    color = MaterialTheme.colorScheme.onPrimary,
                                                    style = MaterialTheme.typography.labelMedium,
                                                    modifier = Modifier.padding(horizontal = 6.dp, vertical = 2.dp)
                                                )
                                            }
                                        }
                                        IconButton(
                                            onClick = { ui.preview = photo },
                                            modifier = Modifier.align(Alignment.TopEnd)
                                        ) {
                                            Icon(Icons.Default.Info, contentDescription = stringResource(R.string.content_desc_info))
                                        }
                                    }
                                }
                            }
                            repeat(2 - row.size) {
                                Spacer(Modifier.weight(1f))
                            }
                        }
                    }
                }
            } else {
                LazyColumn(
                    modifier = Modifier.weight(1f).fillMaxWidth(),
                    contentPadding = PaddingValues(start = 16.dp, end = 16.dp, top = 16.dp, bottom = 32.dp),
                    verticalArrangement = Arrangement.spacedBy(12.dp)
                ) {
                    items(visibleGroups, key = { it.key }) { group ->
                        GroupCard(
                            group = group,
                            selected = ui.selected,
                            onToggle = { photo ->
                                ui.selected = if (photo in ui.selected) ui.selected - photo else ui.selected + photo
                            },
                            onPreview = { ui.preview = it },
                            onSelectOthers = { others -> ui.selected = ui.selected + others }
                        )
                    }
                }
            }
}

@Composable
internal fun GroupCard(
    group: Grouping.PhotoGroup<Photo>,
    selected: Set<Photo>,
    onToggle: (Photo) -> Unit,
    onPreview: (Photo) -> Unit,
    onSelectOthers: (List<Photo>) -> Unit
) {
    Card(modifier = Modifier.fillMaxWidth()) {
        Column(modifier = Modifier.padding(12.dp)) {
            val hasVideo = group.items.any { it.mediaKind == MediaKind.VIDEO }
            val label = when {
                hasVideo && group.isExact -> stringResource(R.string.group_video_duplicate)
                hasVideo -> stringResource(R.string.group_video_similar)
                group.isExact -> stringResource(R.string.group_exact_duplicate)
                else -> stringResource(R.string.group_similar)
            }
            val durationText = if (hasVideo) {
                val maxDur = group.items.maxOfOrNull { it.durationMs } ?: 0L
                if (maxDur > 0) stringResource(R.string.group_max_duration_suffix, formatDuration(maxDur)) else ""
            } else ""
            Text(
                text = stringResource(R.string.group_card_meta, label, group.items.size, formatBytes(group.items.sumOf { it.size }), durationText),
                style = MaterialTheme.typography.titleMedium
            )
            val best = group.items.maxWithOrNull(compareBy<Photo> { photoScoreForCard(it) }.thenByDescending { it.dateTaken })
            var expanded by remember(group.key) { mutableStateOf(false) }
            val visibleItems = if (expanded) group.items else group.items.take(30)
            if (best != null && group.items.size > 1) {
                TextButton(onClick = { onSelectOthers(group.items - best) }) {
                    Text(stringResource(R.string.action_keep_best_select_rest))
                }
            }
            Spacer(Modifier.height(8.dp))
            LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                items(visibleItems, key = { it.id }) { photo ->
                    val checked = photo in selected
                    Card(
                        modifier = Modifier
                            .size(124.dp)
                            .toggleable(value = checked, onValueChange = { onToggle(photo) })
                    ) {
                        Box {
                            AsyncImage(
                                model = photo.uri,
                                contentDescription = photo.name,
                                contentScale = ContentScale.Crop,
                                modifier = Modifier.fillMaxSize()
                            )
                            if (photo.mediaKind == MediaKind.VIDEO) {
                                Surface(
                                    color = MaterialTheme.colorScheme.scrim.copy(alpha = 0.55f),
                                    modifier = Modifier.align(Alignment.BottomEnd).padding(4.dp)
                                ) {
                                    val fmt = stringResource(videoFormatOf(photo).labelRes)
                                    Text(
                                        if (photo.durationMs > 0) "$fmt ${formatDuration(photo.durationMs)}" else fmt,
                                        style = MaterialTheme.typography.labelSmall,
                                        color = MaterialTheme.colorScheme.onPrimary,
                                        modifier = Modifier.padding(horizontal = 4.dp, vertical = 1.dp)
                                    )
                                }
                            }
                            if (checked) {
                                Surface(
                                    color = MaterialTheme.colorScheme.primary.copy(alpha = 0.28f),
                                    modifier = Modifier.fillMaxSize()
                                ) {}
                                Surface(
                                    color = MaterialTheme.colorScheme.primary,
                                    modifier = Modifier
                                        .align(Alignment.BottomStart)
                                        .padding(4.dp)
                                ) {
                                    Text(
                                        "✓",
                                        color = MaterialTheme.colorScheme.onPrimary,
                                        style = MaterialTheme.typography.labelSmall,
                                        modifier = Modifier.padding(horizontal = 5.dp, vertical = 1.dp)
                                    )
                                }
                            }
                            if (best != null && photo.id == best.id) {
                                Surface(
                                    color = MaterialTheme.colorScheme.tertiaryContainer,
                                    modifier = Modifier.align(Alignment.TopStart)
                                ) {
                                    Text(stringResource(R.string.label_keep_recommended),
                                        style = MaterialTheme.typography.labelSmall,
                                        modifier = Modifier.padding(horizontal = 4.dp, vertical = 2.dp)
                                    )
                                }
                            }
                            IconButton(
                                onClick = { onPreview(photo) },
                                modifier = Modifier.align(Alignment.TopEnd)
                            ) {
                                Icon(Icons.Default.Info, contentDescription = stringResource(R.string.content_desc_info))
                            }
                        }
                    }
                }
            }
            if (group.items.size > 30) {
                TextButton(onClick = { expanded = !expanded }) {
                    Text(if (expanded) stringResource(R.string.action_collapse) else stringResource(R.string.action_show_all_items, group.items.size))
                }
            }
        }
    }
}

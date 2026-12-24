package com.ahbiyout.photocleaner.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Box
import androidx.compose.foundation.layout.Column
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
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.OutlinedButton
import androidx.compose.material3.Card
import androidx.compose.material3.Checkbox
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.Surface
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.ui.Alignment
import androidx.compose.ui.Modifier
import androidx.compose.ui.layout.ContentScale
import androidx.compose.ui.text.style.TextOverflow
import androidx.compose.ui.unit.dp
import androidx.compose.ui.res.stringResource
import coil.compose.AsyncImage
import com.ahbiyout.photocleaner.data.Grouping
import com.ahbiyout.photocleaner.data.MediaKind
import com.ahbiyout.photocleaner.data.Photo
import com.ahbiyout.photocleaner.data.videoFormatOf
import com.ahbiyout.photocleaner.R

@Composable
internal fun PhotoReviewDialog(
    ui: PhotoScreenState,
    vm: PhotoViewModel,
    visibleGroups: List<Grouping.PhotoGroup<Photo>>
) {
    if (ui.showReview && visibleGroups.isNotEmpty()) {
        val safeIndex = ui.reviewGroupIndex.coerceIn(0, visibleGroups.lastIndex)
        val group = visibleGroups[safeIndex]
        val best = vm.pickBestPhoto(group.items)
        AlertDialog(
            onDismissRequest = { ui.showReview = false },
            title = { Text("그룹 검토 ${safeIndex + 1}/${visibleGroups.size}") },
            text = {
                Column {
                    Text(
                        if (group.isExact) "완전 중복 · ${group.items.size}장" else "유사 사진 · ${group.items.size}장",
                        style = MaterialTheme.typography.bodySmall
                    )
                    best?.let { Text("추천 유지: ${it.name}", style = MaterialTheme.typography.bodySmall) }
                    Spacer(Modifier.height(8.dp))
                    LazyRow(horizontalArrangement = Arrangement.spacedBy(8.dp)) {
                        items(group.items, key = { it.id }) { photo ->
                            val isSelected = photo in ui.selected
                            Column(modifier = Modifier.width(140.dp)) {
                                Box(modifier = Modifier.size(140.dp).toggleable(value = isSelected, onValueChange = { checked ->
                                    ui.selected = if (checked) ui.selected + photo else ui.selected - photo
                                })) {
                                    AsyncImage(
                                        model = photo.uri,
                                        contentDescription = photo.name,
                                        contentScale = ContentScale.Crop,
                                        modifier = Modifier.fillMaxSize()
                                    )
                                    Checkbox(
                                        checked = isSelected,
                                        onCheckedChange = null,
                                        modifier = Modifier.align(Alignment.TopEnd).padding(4.dp)
                                    )
                                    if (photo.mediaKind == MediaKind.IMAGE && photo.blurScore >= 0 && photo.blurScore < BLUR_THRESHOLD) {
                                        Surface(
                                            color = MaterialTheme.colorScheme.error.copy(alpha = 0.85f),
                                            modifier = Modifier.align(Alignment.BottomStart).padding(4.dp)
                                        ) {
                                            Text(
                                                "흐림 %.0f".format(photo.blurScore),
                                                style = MaterialTheme.typography.bodySmall,
                                                color = MaterialTheme.colorScheme.onError,
                                                modifier = Modifier.padding(horizontal = 5.dp, vertical = 1.dp)
                                            )
                                        }
                                    }
                                }
                                Text(photo.name, maxLines = 1, overflow = TextOverflow.Ellipsis, style = MaterialTheme.typography.bodySmall)
                                val meta = if (photo.mediaKind == MediaKind.VIDEO) {
                                    "${videoFormatOf(photo).label} · ${formatBytes(photo.size)} · ${formatDuration(photo.durationMs)}"
                                } else {
                                    formatBytes(photo.size)
                                }
                                Text(meta, style = MaterialTheme.typography.bodySmall)
                                if (best?.id == photo.id) {
                                    Text(stringResource(R.string.label_keep_best), style = MaterialTheme.typography.bodySmall, color = MaterialTheme.colorScheme.primary)
                                }
                            }
                        }
                    }
                    Spacer(Modifier.height(8.dp))
                    Row(horizontalArrangement = Arrangement.spacedBy(6.dp)) {
                        OutlinedButton(onClick = {
                            val b = vm.pickBestPhoto(group.items) ?: return@OutlinedButton
                            ui.selected = ui.selected + group.items.filter { it.id != b.id }
                        }) { Text(stringResource(R.string.action_keep_best_only)) }
                        OutlinedButton(onClick = {
                            ui.selected = ui.selected - group.items.toSet()
                        }) { Text(stringResource(R.string.action_unselect_group)) }
                    }
                }
            },
            confirmButton = {
                TextButton(onClick = {
                    if (safeIndex < visibleGroups.lastIndex) ui.reviewGroupIndex = safeIndex + 1 else ui.showReview = false
                }) { Text(if (safeIndex < visibleGroups.lastIndex) "다음 그룹" else "완료") }
            },
            dismissButton = {
                Row {
                    TextButton(onClick = { if (safeIndex > 0) ui.reviewGroupIndex = safeIndex - 1 }, enabled = safeIndex > 0) { Text(stringResource(R.string.action_previous)) }
                    TextButton(onClick = { ui.showReview = false }) { Text(stringResource(R.string.action_close)) }
                }
            }
        )
    }
}

@Composable
internal fun PhotoSequenceDialog(
    ui: PhotoScreenState,
    vm: PhotoViewModel
) {
    if (ui.showSequences) {
        AlertDialog(
            onDismissRequest = { ui.showSequences = false },
            title = { Text(stringResource(R.string.title_sequence_preview)) },
            text = {
                LazyColumn(modifier = Modifier.heightIn(max = 420.dp)) {
                    itemsIndexed(ui.sequenceChoices, key = { index, _ -> index }) { index, sequence ->
                        val first = sequence.first()
                        Column(modifier = Modifier.padding(vertical = 6.dp)) {
                            Row(
                                modifier = Modifier
                                    .fillMaxWidth()
                                    .toggleable(
                                        value = index in ui.checkedSequences,
                                        onValueChange = { on ->
                                            ui.checkedSequences = if (on) {
                                                ui.checkedSequences + index
                                            } else {
                                                ui.checkedSequences - index
                                            }
                                        }
                                    ),
                                verticalAlignment = Alignment.CenterVertically
                            ) {
                                Checkbox(
                                    checked = index in ui.checkedSequences,
                                    onCheckedChange = null
                                )
                                Text(
                                    "${formatClock(first.dateTaken)} · ${sequence.size}장",
                                    modifier = Modifier.weight(1f)
                                )
                                TextButton(onClick = {
                                    ui.editingSequence = sequence
                                    ui.includedInEdit = sequence.toSet()
                                }) { Text(stringResource(R.string.action_edit)) }
                            }
                            LazyRow(
                                horizontalArrangement = Arrangement.spacedBy(6.dp),
                                modifier = Modifier.padding(start = 40.dp, top = 4.dp)
                            ) {
                                items(sequence, key = { it.id }) { photo ->
                                    AsyncImage(
                                        model = photo.uri,
                                        contentDescription = photo.name,
                                        contentScale = ContentScale.Crop,
                                        modifier = Modifier.size(56.dp)
                                    )
                                }
                            }
                        }
                    }
                }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        val combined = ui.checkedSequences
                            .flatMap { index -> ui.sequenceChoices.getOrNull(index).orEmpty() }
                            .toSet()
                        ui.selected = combined
                        ui.sequenceInfo = "연속 묶음 ${ui.checkedSequences.size}개를 합쳐 ${combined.size}장을 모았습니다. GIF 버튼을 누르면 동영상이 됩니다."
                        ui.showSequences = false
                        vm.setShowAllPhotos(true)
                    },
                    enabled = ui.checkedSequences.isNotEmpty()
                ) { Text(stringResource(R.string.action_merge_sequences)) }
            },
            dismissButton = {
                TextButton(onClick = { ui.showSequences = false }) { Text(stringResource(R.string.action_close)) }
            }
        )
    }
}

@Composable
internal fun PhotoSequenceEditDialog(
    ui: PhotoScreenState,
    vm: PhotoViewModel
) {
    ui.editingSequence?.let { sequence ->
        AlertDialog(
            onDismissRequest = { ui.editingSequence = null },
            title = { Text(stringResource(R.string.title_edit_sequence)) },
            text = {
                Column {
                    Text(
                        "사진을 탭하면 포함/제외가 바뀝니다. 포함 ${ui.includedInEdit.size}장",
                        style = MaterialTheme.typography.bodySmall,
                        modifier = Modifier.padding(bottom = 8.dp)
                    )
                    LazyColumn(
                        modifier = Modifier.heightIn(max = 400.dp),
                        verticalArrangement = Arrangement.spacedBy(8.dp)
                    ) {
                        items(sequence.chunked(3), key = { row -> row.first().id }) { row ->
                            Row(
                                modifier = Modifier.fillMaxWidth(),
                                horizontalArrangement = Arrangement.spacedBy(8.dp)
                            ) {
                                row.forEach { photo ->
                                    val included = photo in ui.includedInEdit
                                    Card(
                                        modifier = Modifier
                                            .weight(1f)
                                            .height(96.dp)
                                            .toggleable(
                                                value = included,
                                                onValueChange = { on ->
                                                    ui.includedInEdit = if (on) {
                                                        ui.includedInEdit + photo
                                                    } else {
                                                        ui.includedInEdit - photo
                                                    }
                                                }
                                            )
                                    ) {
                                        Box {
                                            AsyncImage(
                                                model = photo.uri,
                                                contentDescription = photo.name,
                                                contentScale = ContentScale.Crop,
                                                modifier = Modifier.fillMaxSize()
                                            )
                                            Surface(
                                                color = MaterialTheme.colorScheme.primaryContainer,
                                                modifier = Modifier.align(Alignment.TopStart)
                                            ) {
                                                Text(
                                                    "${sequence.indexOf(photo) + 1}",
                                                    style = MaterialTheme.typography.labelSmall,
                                                    modifier = Modifier.padding(horizontal = 4.dp, vertical = 2.dp)
                                                )
                                            }
                                            if (!included) {
                                                Surface(
                                                    color = MaterialTheme.colorScheme.surface.copy(alpha = 0.55f),
                                                    modifier = Modifier.fillMaxSize()
                                                ) {}
                                                Text(stringResource(R.string.label_excluded),
                                                    color = MaterialTheme.colorScheme.error,
                                                    style = MaterialTheme.typography.labelLarge,
                                                    modifier = Modifier.align(Alignment.Center)
                                                )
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
                }
            },
            confirmButton = {
                TextButton(
                    onClick = {
                        ui.selected = ui.includedInEdit
                        ui.sequenceInfo = "연속 사진 ${ui.includedInEdit.size}장을 모았습니다. GIF/MP4 버튼으로 움직이는 파일을 만들 수 있습니다."
                        ui.editingSequence = null
                        ui.showSequences = false
                        vm.setShowAllPhotos(true)
                    },
                    enabled = ui.includedInEdit.isNotEmpty()
                ) { Text(stringResource(R.string.action_select_sequence)) }
            },
            dismissButton = {
                TextButton(onClick = { ui.editingSequence = null }) { Text(stringResource(R.string.action_cancel)) }
            }
        )
    }
}

package com.ahbiyout.photocleaner.ui

import androidx.compose.foundation.layout.Arrangement
import androidx.compose.foundation.layout.Column
import androidx.compose.foundation.layout.fillMaxWidth
import androidx.compose.foundation.rememberScrollState
import androidx.compose.foundation.verticalScroll
import androidx.compose.material3.AlertDialog
import androidx.compose.material3.Button
import androidx.compose.material3.ButtonDefaults
import androidx.compose.material3.LinearProgressIndicator
import androidx.compose.material3.MaterialTheme
import androidx.compose.material3.OutlinedTextField
import androidx.compose.material3.Text
import androidx.compose.material3.TextButton
import androidx.compose.runtime.Composable
import androidx.compose.runtime.LaunchedEffect
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import androidx.compose.ui.Modifier
import androidx.compose.ui.res.stringResource
import androidx.compose.ui.unit.dp
import androidx.lifecycle.compose.collectAsStateWithLifecycle
import com.ahbiyout.photocleaner.R
import com.ahbiyout.photocleaner.data.MediaKind
import com.ahbiyout.photocleaner.data.MetadataDate
import com.ahbiyout.photocleaner.data.MetadataFields
import com.ahbiyout.photocleaner.data.Photo

/**
 * 미리보기에서 여는 메타데이터 수정·삭제 대화상자입니다.
 * 원본은 유지하고 수정본/삭제본을 새 사본으로 저장합니다.
 */
@Composable
internal fun MetadataEditorDialog(
    photo: Photo,
    vm: PhotoViewModel,
    onDismiss: () -> Unit
) {
    val state by vm.uiState.collectAsStateWithLifecycle()
    val supported = remember(photo.id) { vm.supportsMetadata(photo) }
    val isVideo = photo.mediaKind == MediaKind.VIDEO
    var fields by remember(photo.id) { mutableStateOf(MetadataFields()) }
    var loading by remember(photo.id) { mutableStateOf(true) }
    var confirmDelete by remember(photo.id) { mutableStateOf(false) }
    var wasBusy by remember(photo.id) { mutableStateOf(false) }
    var finishedByState by remember(photo.id) { mutableStateOf(false) }
    val readyAtOpen = remember(photo.id) { state.metadataReady }

    LaunchedEffect(photo.id) {
        fields = vm.metadataFieldsFor(photo)
        loading = false
    }
    LaunchedEffect(state.metadataBusy) {
        if (wasBusy && !state.metadataBusy) finishedByState = true
        wasBusy = state.metadataBusy
    }

    val dateValid = MetadataDate.isValidInput(fields.dateTime)
    val busy = state.metadataBusy
    val total = state.metadataTotal.coerceAtLeast(1)
    val finished = finishedByState || state.metadataReady != readyAtOpen

    AlertDialog(
        onDismissRequest = { if (!busy) onDismiss() },
        title = { Text(stringResource(R.string.metadata_dialog_title)) },
        text = {
            Column(
                verticalArrangement = Arrangement.spacedBy(8.dp),
                modifier = Modifier.verticalScroll(rememberScrollState())
            ) {
                when {
                    !supported -> Text(stringResource(R.string.msg_metadata_unsupported))
                    loading -> Text(stringResource(R.string.metadata_loading))
                    finished -> Text(state.message ?: stringResource(R.string.msg_metadata_cancelled))
                    else -> {
                        Text(
                            stringResource(
                                if (isVideo) R.string.metadata_hint_video else R.string.metadata_hint_photo
                            ),
                            style = MaterialTheme.typography.bodySmall
                        )
                        OutlinedTextField(
                            value = fields.dateTime,
                            onValueChange = { fields = fields.copy(dateTime = it) },
                            label = { Text(stringResource(R.string.metadata_date_label)) },
                            placeholder = { Text(stringResource(R.string.metadata_date_placeholder)) },
                            singleLine = true,
                            enabled = !busy,
                            isError = !dateValid,
                            modifier = Modifier.fillMaxWidth()
                        )
                        if (!dateValid) {
                            Text(
                                stringResource(R.string.error_metadata_invalid_date),
                                color = MaterialTheme.colorScheme.error,
                                style = MaterialTheme.typography.bodySmall
                            )
                        }
                        if (isVideo) {
                            OutlinedTextField(
                                value = fields.title,
                                onValueChange = { fields = fields.copy(title = it) },
                                label = { Text(stringResource(R.string.metadata_title_label)) },
                                singleLine = true,
                                enabled = !busy,
                                modifier = Modifier.fillMaxWidth()
                            )
                        } else {
                            OutlinedTextField(
                                value = fields.description,
                                onValueChange = { fields = fields.copy(description = it) },
                                label = { Text(stringResource(R.string.metadata_description_label)) },
                                singleLine = true,
                                enabled = !busy,
                                modifier = Modifier.fillMaxWidth()
                            )
                            OutlinedTextField(
                                value = fields.cameraModel,
                                onValueChange = { fields = fields.copy(cameraModel = it) },
                                label = { Text(stringResource(R.string.metadata_camera_label)) },
                                singleLine = true,
                                enabled = !busy,
                                modifier = Modifier.fillMaxWidth()
                            )
                        }
                        if (busy) {
                            LinearProgressIndicator(
                                progress = {
                                    (state.metadataProgress.toFloat() / total).coerceIn(0f, 1f)
                                },
                                modifier = Modifier.fillMaxWidth()
                            )
                            Text(
                                stringResource(
                                    R.string.metadata_progress,
                                    state.metadataProgress.coerceAtMost(total),
                                    total
                                ),
                                style = MaterialTheme.typography.bodySmall
                            )
                        }
                        Text(
                            stringResource(
                                if (isVideo) R.string.metadata_output_hint_video else R.string.metadata_output_hint_photo
                            ),
                            style = MaterialTheme.typography.bodySmall
                        )
                    }
                }
            }
        },
        confirmButton = {
            when {
                !supported || loading || finished -> Button(onClick = onDismiss) {
                    Text(stringResource(R.string.action_close))
                }
                busy -> TextButton(onClick = { vm.cancelMetadataJob() }) {
                    Text(stringResource(R.string.action_stop))
                }
                else -> {
                    Button(
                        onClick = { vm.saveMetadataCopy(photo, fields, removeAll = false) },
                        enabled = !busy && dateValid
                    ) {
                        Text(stringResource(R.string.action_metadata_save))
                    }
                }
            }
        },
        dismissButton = {
            if (supported && !loading && !finished && !busy) {
                TextButton(onClick = { confirmDelete = true }) {
                    Text(
                        stringResource(R.string.action_metadata_remove),
                        color = MaterialTheme.colorScheme.error
                    )
                }
            }
        }
    )

    if (confirmDelete) {
        AlertDialog(
            onDismissRequest = { confirmDelete = false },
            title = { Text(stringResource(R.string.metadata_remove_confirm_title)) },
            text = {
                Text(
                    stringResource(
                        if (isVideo) R.string.metadata_remove_confirm_video else R.string.metadata_remove_confirm_photo
                    )
                )
            },
            confirmButton = {
                Button(
                    onClick = {
                        confirmDelete = false
                        vm.saveMetadataCopy(photo, MetadataFields(), removeAll = true)
                    },
                    enabled = !busy,
                    colors = ButtonDefaults.buttonColors(
                        containerColor = MaterialTheme.colorScheme.error
                    )
                ) {
                    Text(stringResource(R.string.action_metadata_remove_confirm))
                }
            },
            dismissButton = {
                TextButton(onClick = { confirmDelete = false }) {
                    Text(stringResource(R.string.action_cancel))
                }
            }
        )
    }
}

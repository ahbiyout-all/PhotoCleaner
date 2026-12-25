package com.ahbiyout.photocleaner.ui

import androidx.lifecycle.viewModelScope
import com.ahbiyout.photocleaner.R
import com.ahbiyout.photocleaner.data.MetadataDate
import com.ahbiyout.photocleaner.data.MetadataFields
import com.ahbiyout.photocleaner.data.Photo
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

internal fun PhotoViewModel.supportsMetadata(photo: Photo): Boolean = metadataEditor.supports(photo)

internal suspend fun PhotoViewModel.metadataFieldsFor(photo: Photo): MetadataFields =
    metadataEditor.readFields(photo)

/**
 * 메타데이터를 수정하거나 전체 삭제한 새 사본을 저장합니다.
 * 원본은 그대로 두며, 성공 시 새 사본의 이름과 크기를 메시지로 안내합니다.
 */
internal fun PhotoViewModel.saveMetadataCopy(
    photo: Photo,
    fields: MetadataFields,
    removeAll: Boolean
) {
    if (_uiState.value.metadataBusy) return
    if (!metadataEditor.supports(photo)) {
        _uiState.value = _uiState.value.copy(message = context.getString(R.string.msg_metadata_unsupported))
        return
    }
    if (!removeAll && !MetadataDate.isValidInput(fields.dateTime)) {
        _uiState.value = _uiState.value.copy(message = context.getString(R.string.error_metadata_invalid_date))
        return
    }
    metadataJob = viewModelScope.launch {
        _uiState.value = _uiState.value.copy(
            metadataBusy = true,
            metadataProgress = 0,
            metadataTotal = 1,
            message = null
        )
        try {
            val result = metadataEditor.saveCopy(photo, fields, removeAll) { done, total ->
                _uiState.value = _uiState.value.copy(
                    metadataProgress = done,
                    metadataTotal = total
                )
            }
            val kind = context.getString(
                if (result.isVideo) R.string.media_video else R.string.media_image
            )
            _uiState.value = _uiState.value.copy(
                metadataBusy = false,
                metadataReady = _uiState.value.metadataReady + 1,
                needsRescan = _uiState.value.allPhotos.isNotEmpty(),
                message = context.getString(
                    if (removeAll) R.string.msg_metadata_removed else R.string.msg_metadata_saved,
                    kind,
                    result.displayName,
                    formatBytes(result.size.coerceAtLeast(0L))
                )
            )
        } catch (e: CancellationException) {
            _uiState.value = _uiState.value.copy(
                metadataBusy = false,
                message = context.getString(R.string.msg_metadata_cancelled)
            )
        } catch (e: Exception) {
            repository.recordIssue(context.getString(R.string.scope_metadata), e)
            _uiState.value = _uiState.value.copy(
                metadataBusy = false,
                message = context.getString(R.string.msg_metadata_failed, e.message.orEmpty())
            )
        } finally {
            metadataJob = null
        }
    }
}

internal fun PhotoViewModel.cancelMetadataJob() {
    metadataJob?.cancel()
}

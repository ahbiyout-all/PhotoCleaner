package com.ahbiyout.photocleaner.ui

import androidx.lifecycle.viewModelScope
import com.ahbiyout.photocleaner.data.MediaKind
import com.ahbiyout.photocleaner.data.Photo
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

/**
 * GIF/MP4 생성 대상 순서 결정.
 * preserveOrder=true(작업공간)면 입력 순서를 그대로 유지하고,
 * 아니면 촬영 시각순으로 정렬합니다.
 */
internal fun <T> creationOrder(
    items: List<T>,
    isImage: (T) -> Boolean,
    dateTaken: (T) -> Long,
    preserveOrder: Boolean
): List<T> {
    val images = items.filter(isImage)
    return if (preserveOrder) images else images.sortedBy(dateTaken)
}

internal fun PhotoViewModel.makeGif(photos: List<Photo>, preserveOrder: Boolean = false) {
    if (photos.isEmpty() || _uiState.value.makingGif || _uiState.value.makingVideo) return
    val targets = creationOrder(
        items = photos,
        isImage = { it.mediaKind == MediaKind.IMAGE },
        dateTaken = { it.dateTaken },
        preserveOrder = preserveOrder
    )
    if (targets.isEmpty()) {
        _uiState.value = _uiState.value.copy(message = "GIF는 사진만 만들 수 있습니다. 사진을 선택해 주세요.")
        return
    }
    creationJob = viewModelScope.launch {
        _uiState.value = _uiState.value.copy(
            makingGif = true,
            gifProgress = 0,
            gifTotal = 0,
            message = null
        )
        try {
            val result = gifCreator.createGif(targets) { done, total ->
                _uiState.value = _uiState.value.copy(gifProgress = done, gifTotal = total)
            }
            _uiState.value = _uiState.value.copy(
                makingGif = false,
                gifReady = _uiState.value.gifReady + 1,
                message = "움직이는 GIF 저장 완료 · ${targets.size}장 · ${formatBytes(result.bytes.coerceAtLeast(0L))}"
            )
        } catch (e: CancellationException) {
            _uiState.value = _uiState.value.copy(
                makingGif = false,
                message = "GIF 만들기를 취소했습니다."
            )
        } catch (e: Exception) {
            repository.recordIssue("GIF", e)
            _uiState.value = _uiState.value.copy(
                makingGif = false,
                message = "GIF 만들기에 실패했습니다: ${e.message}"
            )
        } finally {
            creationJob = null
        }
    }
}

internal fun PhotoViewModel.makeMp4(photos: List<Photo>, preserveOrder: Boolean = false) {
    if (photos.isEmpty() || _uiState.value.makingVideo || _uiState.value.makingGif) return
    val targets = creationOrder(
        items = photos,
        isImage = { it.mediaKind == MediaKind.IMAGE },
        dateTaken = { it.dateTaken },
        preserveOrder = preserveOrder
    )
    if (targets.isEmpty()) {
        _uiState.value = _uiState.value.copy(message = "MP4는 사진만 만들 수 있습니다. 사진을 선택해 주세요.")
        return
    }
    creationJob = viewModelScope.launch {
        _uiState.value = _uiState.value.copy(
            makingVideo = true,
            videoProgress = 0,
            videoTotal = 0,
            message = null
        )
        try {
            val result = mp4Creator.createMp4(targets) { done, total ->
                _uiState.value = _uiState.value.copy(videoProgress = done, videoTotal = total)
            }
            _uiState.value = _uiState.value.copy(
                makingVideo = false,
                videoReady = _uiState.value.videoReady + 1,
                message = "동영상 MP4 저장 완료 · ${targets.size}장 · ${formatBytes(result.bytes.coerceAtLeast(0L))}"
            )
        } catch (e: CancellationException) {
            _uiState.value = _uiState.value.copy(
                makingVideo = false,
                message = "MP4 만들기를 취소했습니다."
            )
        } catch (e: Exception) {
            repository.recordIssue("MP4", e)
            _uiState.value = _uiState.value.copy(
                makingVideo = false,
                message = "MP4 만들기에 실패했습니다: ${e.message}"
            )
        } finally {
            creationJob = null
        }
    }
}

internal fun PhotoViewModel.cancelCreation() {
    creationJob?.cancel()
}

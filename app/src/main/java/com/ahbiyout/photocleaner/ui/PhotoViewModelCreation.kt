package com.ahbiyout.photocleaner.ui

import androidx.lifecycle.viewModelScope
import com.ahbiyout.photocleaner.data.MediaKind
import com.ahbiyout.photocleaner.data.Photo
import kotlinx.coroutines.launch

internal fun PhotoViewModel.makeGif(photos: List<Photo>) {
    if (photos.isEmpty() || _uiState.value.makingGif || _uiState.value.makingVideo) return
    val targets = photos.filter { it.mediaKind == MediaKind.IMAGE }.sortedBy { it.dateTaken }
    if (targets.isEmpty()) {
        _uiState.value = _uiState.value.copy(message = "GIF는 사진만 만들 수 있습니다. 사진을 선택해 주세요.")
        return
    }
    viewModelScope.launch {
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
        } catch (e: Exception) {
            _uiState.value = _uiState.value.copy(
                makingGif = false,
                message = "GIF 만들기에 실패했습니다: ${e.message}"
            )
        }
    }
}

internal fun PhotoViewModel.makeMp4(photos: List<Photo>) {
    if (photos.isEmpty() || _uiState.value.makingVideo || _uiState.value.makingGif) return
    val targets = photos.filter { it.mediaKind == MediaKind.IMAGE }.sortedBy { it.dateTaken }
    if (targets.isEmpty()) {
        _uiState.value = _uiState.value.copy(message = "MP4는 사진만 만들 수 있습니다. 사진을 선택해 주세요.")
        return
    }
    viewModelScope.launch {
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
        } catch (e: Exception) {
            _uiState.value = _uiState.value.copy(
                makingVideo = false,
                message = "MP4 만들기에 실패했습니다: ${e.message}"
            )
        }
    }
}

internal fun PhotoViewModel.makeWorkspaceGif() {
    if (_uiState.value.copyingToWorkspace) return
    makeGif(_uiState.value.workspaceEntries.map { it.toPhoto() })
}

internal fun PhotoViewModel.makeWorkspaceMp4() {
    if (_uiState.value.copyingToWorkspace) return
    makeMp4(_uiState.value.workspaceEntries.map { it.toPhoto() })
}


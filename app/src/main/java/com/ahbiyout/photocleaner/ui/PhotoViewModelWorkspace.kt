package com.ahbiyout.photocleaner.ui

import android.net.Uri
import androidx.lifecycle.viewModelScope
import com.ahbiyout.photocleaner.data.Photo
import com.ahbiyout.photocleaner.data.WorkspaceEntry
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

internal fun PhotoViewModel.refreshWorkspace() {
    viewModelScope.launch {
        try {
            workspaceRepository.initialize()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            repository.recordIssue("작업공간", e)
        }
    }
}

/** 선택한 사진들을 임시 작업공간으로 복사합니다. */
internal fun PhotoViewModel.copySelectionToWorkspace(photos: List<Photo>) {
    if (photos.isEmpty() || _uiState.value.copyingToWorkspace) return
    if (_uiState.value.makingGif || _uiState.value.makingVideo) return
    _uiState.value = _uiState.value.copy(
        copyingToWorkspace = true,
        workspaceProgress = 0,
        workspaceTotal = photos.size,
        workspaceMessage = null,
        message = null
    )
    workspaceCopyJob = viewModelScope.launch {
        try {
            val entries = workspaceRepository.importPhotos(photos) { done, total ->
                _uiState.value = _uiState.value.copy(
                    workspaceProgress = done,
                    workspaceTotal = total
                )
            }
            _uiState.value = _uiState.value.copy(
                copyingToWorkspace = false,
                workspaceReady = _uiState.value.workspaceReady + 1,
                workspaceMessage = "작업공간 준비 완료 · ${entries.size}장 · 다음 작업을 선택하세요.",
                message = "작업공간에 ${entries.size}장을 복사했습니다."
            )
        } catch (e: CancellationException) {
            _uiState.value = _uiState.value.copy(
                copyingToWorkspace = false,
                workspaceMessage = "작업공간 복사를 취소했습니다. 취소된 복사는 저장되지 않았습니다.",
                message = "작업공간 복사를 취소했습니다."
            )
        } catch (e: Exception) {
            repository.recordIssue("작업공간", e)
            _uiState.value = _uiState.value.copy(
                copyingToWorkspace = false,
                workspaceMessage = "작업공간 복사 실패: ${e.message}",
                message = "작업공간 복사에 실패했습니다: ${e.message}"
            )
        } finally {
            workspaceCopyJob = null
        }
    }
}

internal fun PhotoViewModel.cancelWorkspaceCopy() {
    workspaceCopyJob?.cancel()
}

/** 현재 앨범(폴더) 전체를 작업공간으로 복사합니다. */
internal fun PhotoViewModel.copyAlbumToWorkspace() {
    if (_uiState.value.copyingToWorkspace) return
    if (_uiState.value.makingGif || _uiState.value.makingVideo) return
    val bucket = _uiState.value.bucket
    if (bucket == null) {
        _uiState.value = _uiState.value.copy(
            workspaceMessage = "먼저 앨범(폴더)을 선택하세요."
        )
        return
    }
    val all = _uiState.value.allPhotos
    if (all.isEmpty()) {
        _uiState.value = _uiState.value.copy(
            workspaceMessage = "먼저 사진을 스캔하세요."
        )
        return
    }
    val photos = all.filter { it.bucket == bucket }
    if (photos.isEmpty()) {
        _uiState.value = _uiState.value.copy(
            workspaceMessage = "선택한 앨범에 복사할 사진이 없습니다."
        )
        return
    }
    copySelectionToWorkspace(photos)
}

/** SAF 폴더 선택 결과를 작업공간으로 복사합니다. */
internal fun PhotoViewModel.importFolderToWorkspace(treeUri: Uri) {
    if (_uiState.value.copyingToWorkspace) return
    if (_uiState.value.makingGif || _uiState.value.makingVideo) return
    _uiState.value = _uiState.value.copy(
        copyingToWorkspace = true,
        workspaceProgress = 0,
        workspaceTotal = 0,
        workspaceMessage = null,
        message = null
    )
    workspaceCopyJob = viewModelScope.launch {
        try {
            val entries = workspaceRepository.importTree(treeUri) { done, total ->
                _uiState.value = _uiState.value.copy(
                    workspaceProgress = done,
                    workspaceTotal = total
                )
            }
            _uiState.value = _uiState.value.copy(
                copyingToWorkspace = false,
                workspaceReady = _uiState.value.workspaceReady + 1,
                workspaceMessage = "폴더 복사 완료 · ${entries.size}장 · 다음 작업을 선택하세요.",
                message = "선택한 폴더의 ${entries.size}장을 작업공간에 복사했습니다."
            )
        } catch (e: CancellationException) {
            _uiState.value = _uiState.value.copy(
                copyingToWorkspace = false,
                workspaceMessage = "폴더 복사를 취소했습니다. 취소된 복사는 저장되지 않았습니다.",
                message = "폴더 복사를 취소했습니다."
            )
        } catch (e: Exception) {
            repository.recordIssue("작업공간", e)
            _uiState.value = _uiState.value.copy(
                copyingToWorkspace = false,
                workspaceMessage = "폴더 복사 실패: ${e.message}",
                message = "폴더 복사에 실패했습니다: ${e.message}"
            )
        } finally {
            workspaceCopyJob = null
        }
    }
}

internal fun PhotoViewModel.removeWorkspaceEntry(entry: WorkspaceEntry) {
    if (_uiState.value.copyingToWorkspace) return
    if (_uiState.value.makingGif || _uiState.value.makingVideo) return
    viewModelScope.launch {
        workspaceRepository.remove(entry)
        _uiState.value = _uiState.value.copy(
            workspaceMessage = "작업공간에서 제거했습니다: ${entry.fileName}"
        )
    }
}

internal fun PhotoViewModel.removeWorkspaceEntries(entries: List<WorkspaceEntry>) {
    if (entries.isEmpty()) return
    if (_uiState.value.copyingToWorkspace) return
    if (_uiState.value.makingGif || _uiState.value.makingVideo) return
    viewModelScope.launch {
        entries.forEach { workspaceRepository.remove(it) }
        _uiState.value = _uiState.value.copy(
            workspaceMessage = "작업공간에서 ${entries.size}개를 제거했습니다."
        )
    }
}

internal fun PhotoViewModel.clearWorkspace() {
    if (_uiState.value.copyingToWorkspace) return
    if (_uiState.value.makingGif || _uiState.value.makingVideo) return
    viewModelScope.launch {
        workspaceRepository.clear()
        _uiState.value = _uiState.value.copy(workspaceMessage = "작업공간을 비웠습니다.")
    }
}

internal fun PhotoViewModel.moveWorkspaceEntry(entryId: String, delta: Int) {
    if (_uiState.value.copyingToWorkspace || _uiState.value.makingGif || _uiState.value.makingVideo) return
    viewModelScope.launch { workspaceRepository.move(entryId, delta) }
}

/** 작업공간 복사본을 갤러리에서 보이는 완료 폴더로 저장합니다. */
internal fun PhotoViewModel.saveWorkspaceToOutputFolder(entries: List<WorkspaceEntry>) {
    if (entries.isEmpty() || _uiState.value.copyingToWorkspace) return
    if (_uiState.value.makingGif || _uiState.value.makingVideo) return
    _uiState.value = _uiState.value.copy(
        copyingToWorkspace = true,
        workspaceProgress = 0,
        workspaceTotal = entries.size,
        workspaceMessage = "완료 폴더에 저장 중… (날짜/작업별 하위 폴더)",
        message = null
    )
    workspaceCopyJob = viewModelScope.launch {
        try {
            val saved = workspaceRepository.exportToOutputFolder(entries) { done, total ->
                _uiState.value = _uiState.value.copy(
                    workspaceProgress = done,
                    workspaceTotal = total
                )
            }
            _uiState.value = _uiState.value.copy(
                copyingToWorkspace = false,
                workspaceMessage = "완료 폴더의 날짜/작업별 폴더에 ${saved}개를 저장했습니다. 작업공간 복사본은 그대로 있습니다.",
                message = "완료 폴더에 ${saved}개를 저장했습니다."
            )
        } catch (e: CancellationException) {
            val done = _uiState.value.workspaceProgress
            _uiState.value = _uiState.value.copy(
                copyingToWorkspace = false,
                workspaceMessage = "완료 폴더 저장을 취소했습니다. 이미 저장된 ${done}개는 유지됩니다.",
                message = "완료 폴더 저장을 취소했습니다."
            )
        } catch (e: Exception) {
            repository.recordIssue("완료 폴더 저장", e)
            val done = _uiState.value.workspaceProgress
            _uiState.value = _uiState.value.copy(
                copyingToWorkspace = false,
                workspaceMessage = "완료 폴더 저장 실패 (저장된 ${done}개 이전 항목은 유지됨): ${e.message}",
                message = "완료 폴더 저장에 실패했습니다: ${e.message}"
            )
        } finally {
            workspaceCopyJob = null
        }
    }
}


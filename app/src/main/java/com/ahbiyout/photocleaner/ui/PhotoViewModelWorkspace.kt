package com.ahbiyout.photocleaner.ui

import android.net.Uri
import androidx.lifecycle.viewModelScope
import com.ahbiyout.photocleaner.R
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
            repository.recordIssue(context.getString(R.string.scope_workspace), e)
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
                workspaceMessage = context.getString(R.string.msg_workspace_ready, entries.size),
                message = context.getString(R.string.msg_workspace_copied_count, entries.size)
            )
        } catch (e: CancellationException) {
            _uiState.value = _uiState.value.copy(
                copyingToWorkspace = false,
                workspaceMessage = context.getString(R.string.msg_workspace_copy_cancelled_detail),
                message = context.getString(R.string.msg_workspace_copy_cancelled)
            )
        } catch (e: Exception) {
            repository.recordIssue(context.getString(R.string.scope_workspace), e)
            _uiState.value = _uiState.value.copy(
                copyingToWorkspace = false,
                workspaceMessage = context.getString(R.string.msg_workspace_copy_failed_detail, e.message.orEmpty()),
                message = context.getString(R.string.msg_workspace_copy_failed, e.message.orEmpty())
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
            workspaceMessage = context.getString(R.string.msg_workspace_select_album_first)
        )
        return
    }
    val all = _uiState.value.allPhotos
    if (all.isEmpty()) {
        _uiState.value = _uiState.value.copy(
            workspaceMessage = context.getString(R.string.msg_workspace_scan_first)
        )
        return
    }
    val photos = all.filter { it.bucket == bucket }
    if (photos.isEmpty()) {
        _uiState.value = _uiState.value.copy(
            workspaceMessage = context.getString(R.string.msg_workspace_album_empty)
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
                workspaceMessage = context.getString(R.string.msg_folder_copy_done, entries.size),
                message = context.getString(R.string.msg_folder_copied_count, entries.size)
            )
        } catch (e: CancellationException) {
            _uiState.value = _uiState.value.copy(
                copyingToWorkspace = false,
                workspaceMessage = context.getString(R.string.msg_folder_copy_cancelled_detail),
                message = context.getString(R.string.msg_folder_copy_cancelled)
            )
        } catch (e: Exception) {
            repository.recordIssue(context.getString(R.string.scope_workspace), e)
            _uiState.value = _uiState.value.copy(
                copyingToWorkspace = false,
                workspaceMessage = context.getString(R.string.msg_folder_copy_failed_detail, e.message.orEmpty()),
                message = context.getString(R.string.msg_folder_copy_failed, e.message.orEmpty())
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
            workspaceMessage = context.getString(R.string.msg_workspace_removed_item, entry.fileName)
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
            workspaceMessage = context.getString(R.string.msg_workspace_removed_count, entries.size)
        )
    }
}

internal fun PhotoViewModel.clearWorkspace() {
    if (_uiState.value.copyingToWorkspace) return
    if (_uiState.value.makingGif || _uiState.value.makingVideo) return
    viewModelScope.launch {
        workspaceRepository.clear()
        _uiState.value = _uiState.value.copy(workspaceMessage = context.getString(R.string.msg_workspace_emptied))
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
        workspaceMessage = context.getString(R.string.msg_workspace_saving_to_output),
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
                workspaceMessage = context.getString(R.string.msg_output_saved_detail, saved),
                message = context.getString(R.string.msg_output_saved, saved)
            )
        } catch (e: CancellationException) {
            val done = _uiState.value.workspaceProgress
            _uiState.value = _uiState.value.copy(
                copyingToWorkspace = false,
                workspaceMessage = context.getString(R.string.msg_output_save_cancelled_detail, done),
                message = context.getString(R.string.msg_output_save_cancelled)
            )
        } catch (e: Exception) {
            repository.recordIssue(context.getString(R.string.scope_export_output), e)
            val done = _uiState.value.workspaceProgress
            _uiState.value = _uiState.value.copy(
                copyingToWorkspace = false,
                workspaceMessage = context.getString(R.string.msg_output_save_failed_detail, done, e.message.orEmpty()),
                message = context.getString(R.string.msg_output_save_failed, e.message.orEmpty())
            )
        } finally {
            workspaceCopyJob = null
        }
    }
}


package com.ahbiyout.photocleaner.ui

import android.os.Build
import androidx.lifecycle.viewModelScope
import com.ahbiyout.photocleaner.R
import com.ahbiyout.photocleaner.data.Photo
import com.ahbiyout.photocleaner.data.TrashEntry
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

internal fun PhotoViewModel.undoLastTrashMove() {
    val entries = lastCommittedTrashEntries.filter { entry ->
        _uiState.value.trashEntries.any { it.id == entry.id }
    }
    if (entries.isEmpty()) {
        _uiState.value = _uiState.value.copy(message = context.getString(R.string.msg_undo_no_recent_trash))
        return
    }
    viewModelScope.launch {
        var restored = 0
        entries.forEach { entry ->
            val current = _uiState.value.trashEntries.find { it.id == entry.id } ?: return@forEach
            if (trashRepository.restore(current)) restored++
        }
        lastCommittedTrashEntries = emptyList()
        _uiState.value = _uiState.value.copy(
            lastTrashBatchCount = 0,
            message = if (restored > 0) context.getString(R.string.msg_restored_trash_count, restored) else context.getString(R.string.msg_nothing_to_restore)
        )
        if (restored > 0) scan()
    }
}

internal fun PhotoViewModel.delete(photos: List<Photo>) {
    if (photos.isEmpty() || _uiState.value.movingToTrash) return
    viewModelScope.launch {
        _uiState.value = _uiState.value.copy(
            movingToTrash = true,
            trashProgress = 0,
            trashTotal = photos.size,
            message = null
        )
        var entries: List<TrashEntry> = emptyList()
        try {
            // 원본을 지우기 전에 휴지통에 복사해 둡니다.
            entries = trashRepository.prepareTrash(
                photos = photos,
                retentionDays = _uiState.value.trashRetentionDays
            ) { done, total ->
                _uiState.value = _uiState.value.copy(trashProgress = done, trashTotal = total)
            }
            pendingDelete = photos
            pendingTrashEntries = entries
            _uiState.value = _uiState.value.copy(
                movingToTrash = false,
                message = context.getString(R.string.msg_trash_confirm_system)
            )
            val sender = try {
                repository.createDeleteIntentSender(photos)
            } catch (e: Exception) {
                repository.recordIssue(context.getString(R.string.scope_trash), e)
                null
            }
            when {
                sender != null -> _deleteRequest.tryEmit(sender)
                Build.VERSION.SDK_INT < Build.VERSION_CODES.R -> {
                    // 구버전: 앱이 직접 삭제합니다.
                    val records = repository.deleteLegacy(photos)
                    val succeeded = mutableListOf<TrashEntry>()
                    val failed = mutableListOf<TrashEntry>()
                    entries.forEachIndexed { index, entry ->
                        if (records.getOrNull(index)?.success == true) {
                            succeeded += entry
                        } else {
                            failed += entry
                        }
                    }
                    trashRepository.commitTrash(succeeded)
                    trashRepository.discardTrash(failed)
                    lastCommittedTrashEntries = succeeded
                    pendingDelete = emptyList()
                    pendingTrashEntries = emptyList()
                    _uiState.value = _uiState.value.copy(
                        lastTrashBatchCount = succeeded.size,
                        message = context.getString(R.string.msg_moved_to_trash, succeeded.size, _uiState.value.trashRetentionDays)
                    )
                    scan()
                }
                else -> {
                    // 시스템 삭제 요청을 만들지 못했습니다. 휴지통 사본을 정리합니다.
                    trashRepository.discardTrash(entries)
                    pendingDelete = emptyList()
                    pendingTrashEntries = emptyList()
                    _uiState.value = _uiState.value.copy(
                        message = context.getString(R.string.msg_delete_request_failed)
                    )
                }
            }
        } catch (e: Exception) {
            repository.recordIssue(context.getString(R.string.scope_trash), e)
            if (entries.isNotEmpty()) trashRepository.discardTrash(entries)
            pendingDelete = emptyList()
            pendingTrashEntries = emptyList()
            _uiState.value = _uiState.value.copy(
                movingToTrash = false,
                message = context.getString(R.string.msg_trash_move_failed, e.message.orEmpty())
            )
        }
    }
}

/** 시스템 삭제 창 결과를 받은 뒤 호출합니다. */
internal fun PhotoViewModel.onDeleteResult(success: Boolean) {
    val photos = pendingDelete
    val entries = pendingTrashEntries
    pendingDelete = emptyList()
    pendingTrashEntries = emptyList()
    if (photos.isEmpty()) return
    viewModelScope.launch {
        if (success) {
            trashRepository.commitTrash(entries)
            repository.recordDeleteResult(photos, true)
            lastCommittedTrashEntries = entries
            _uiState.value = _uiState.value.copy(
                lastTrashBatchCount = entries.size,
                message = context.getString(R.string.msg_moved_to_trash, photos.size, _uiState.value.trashRetentionDays)
            )
        } else {
            trashRepository.discardTrash(entries)
            _uiState.value = _uiState.value.copy(message = context.getString(R.string.msg_delete_cancelled))
        }
        scan()
    }
}

internal fun PhotoViewModel.restoreTrash(entry: TrashEntry) {
    viewModelScope.launch {
        var issueRecorded = false
        val ok = try {
            trashRepository.restore(entry)
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            issueRecorded = true
            repository.recordIssue(context.getString(R.string.scope_trash), e)
            false
        }
        if (!ok && !issueRecorded) {
            repository.recordIssue(context.getString(R.string.scope_trash), IllegalStateException(context.getString(R.string.issue_trash_restore_failed)))
        }
        _uiState.value = _uiState.value.copy(
            message = if (ok) context.getString(R.string.msg_restore_success, entry.fileName) else context.getString(R.string.msg_restore_failed, entry.fileName)
        )
        if (ok) scan()
    }
}

internal fun PhotoViewModel.deleteTrashPermanently(entry: TrashEntry) {
    viewModelScope.launch {
        trashRepository.deletePermanently(entry)
        _uiState.value = _uiState.value.copy(message = context.getString(R.string.msg_trash_permanent_deleted, entry.fileName))
    }
}

internal fun PhotoViewModel.emptyTrash() {
    viewModelScope.launch {
        trashRepository.emptyTrash()
        _uiState.value = _uiState.value.copy(message = context.getString(R.string.msg_trash_emptied))
    }
}

/** 휴지통을 열 때 만료된 항목을 정리하고 목록을 새로고칩니다. */
internal fun PhotoViewModel.refreshTrash() {
    viewModelScope.launch {
        try {
            trashRepository.initialize()
        } catch (e: CancellationException) {
            throw e
        } catch (e: Exception) {
            repository.recordIssue(context.getString(R.string.scope_trash), e)
        }
    }
}


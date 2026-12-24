package com.ahbiyout.photocleaner.ui

import android.os.Build
import androidx.lifecycle.viewModelScope
import com.ahbiyout.photocleaner.data.Photo
import com.ahbiyout.photocleaner.data.TrashEntry
import kotlinx.coroutines.CancellationException
import kotlinx.coroutines.launch

internal fun PhotoViewModel.undoLastTrashMove() {
    val entries = lastCommittedTrashEntries.filter { entry ->
        _uiState.value.trashEntries.any { it.id == entry.id }
    }
    if (entries.isEmpty()) {
        _uiState.value = _uiState.value.copy(message = "되돌릴 최근 휴지통 이동이 없습니다.")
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
            message = if (restored > 0) "최근 휴지통 이동 ${restored}장을 복원했습니다." else "복원할 항목이 없습니다."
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
                message = "휴지통으로 옮겼습니다. 시스템 확인 창에서 삭제를 승인해 주세요."
            )
            val sender = try {
                repository.createDeleteIntentSender(photos)
            } catch (e: Exception) {
                repository.recordIssue("휴지통", e)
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
                        message = "휴지통으로 이동했습니다 · ${succeeded.size}장 · ${_uiState.value.trashRetentionDays}일 후 자동 삭제"
                    )
                    scan()
                }
                else -> {
                    // 시스템 삭제 요청을 만들지 못했습니다. 휴지통 사본을 정리합니다.
                    trashRepository.discardTrash(entries)
                    pendingDelete = emptyList()
                    pendingTrashEntries = emptyList()
                    _uiState.value = _uiState.value.copy(
                        message = "삭제 요청을 만들지 못했습니다. 사진은 그대로 남아 있습니다."
                    )
                }
            }
        } catch (e: Exception) {
            repository.recordIssue("휴지통", e)
            if (entries.isNotEmpty()) trashRepository.discardTrash(entries)
            pendingDelete = emptyList()
            pendingTrashEntries = emptyList()
            _uiState.value = _uiState.value.copy(
                movingToTrash = false,
                message = "휴지통으로 이동하지 못했습니다: ${e.message}"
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
                message = "휴지통으로 이동했습니다 · ${photos.size}장 · ${_uiState.value.trashRetentionDays}일 후 자동 삭제"
            )
        } else {
            trashRepository.discardTrash(entries)
            _uiState.value = _uiState.value.copy(message = "삭제를 취소했습니다. 사진은 그대로 남아 있습니다.")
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
            repository.recordIssue("휴지통", e)
            false
        }
        if (!ok && !issueRecorded) {
            repository.recordIssue("휴지통", IllegalStateException("휴지통 항목 복원 실패"))
        }
        _uiState.value = _uiState.value.copy(
            message = if (ok) "복원했습니다: ${entry.fileName}" else "복원하지 못했습니다: ${entry.fileName}"
        )
        if (ok) scan()
    }
}

internal fun PhotoViewModel.deleteTrashPermanently(entry: TrashEntry) {
    viewModelScope.launch {
        trashRepository.deletePermanently(entry)
        _uiState.value = _uiState.value.copy(message = "휴지통에서 완전 삭제했습니다: ${entry.fileName}")
    }
}

internal fun PhotoViewModel.emptyTrash() {
    viewModelScope.launch {
        trashRepository.emptyTrash()
        _uiState.value = _uiState.value.copy(message = "휴지통을 비웠습니다.")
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
            repository.recordIssue("휴지통", e)
        }
    }
}


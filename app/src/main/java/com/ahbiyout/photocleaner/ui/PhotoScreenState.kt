package com.ahbiyout.photocleaner.ui

import androidx.compose.runtime.Composable
import androidx.compose.runtime.getValue
import androidx.compose.runtime.mutableStateOf
import androidx.compose.runtime.remember
import androidx.compose.runtime.setValue
import com.ahbiyout.photocleaner.data.Photo
import com.ahbiyout.photocleaner.data.VideoFormatFilter
import com.ahbiyout.photocleaner.data.WorkspaceEntry

/** 화면 상태 홀더. PhotoScreen과 하위 컴포저블이 같은 인스턴스를 공유합니다. */
internal class PhotoScreenState {
    var selected by mutableStateOf(setOf<Photo>())
    var preview by mutableStateOf<Photo?>(null)
    var confirmDelete by mutableStateOf(false)
    var showLog by mutableStateOf(false)
    var showTrash by mutableStateOf(false)
    var showWorkspace by mutableStateOf(false)
    var showReset by mutableStateOf(false)
    var showPrivacy by mutableStateOf(false)
    var showIssues by mutableStateOf(false)
    var showReview by mutableStateOf(false)
    var reviewGroupIndex by mutableStateOf(0)
    var bucketExpanded by mutableStateOf(false)
    var sequenceChoices by mutableStateOf<List<List<Photo>>>(emptyList())
    var showSequences by mutableStateOf(false)
    var sequenceInfo by mutableStateOf<String?>(null)
    var checkedSequences by mutableStateOf<Set<Int>>(emptySet())
    var editingSequence by mutableStateOf<List<Photo>?>(null)
    var includedInEdit by mutableStateOf<Set<Photo>>(emptySet())
    var advancedFiltersExpanded by mutableStateOf(false)
    var showSelectedOnly by mutableStateOf(false)

    var workspaceSelected by mutableStateOf(setOf<String>())
    var workspaceSort by mutableStateOf("added") // added, name, size
    var workspaceFormatFilter by mutableStateOf(VideoFormatFilter.ALL)
    var workspacePreview by mutableStateOf<WorkspaceEntry?>(null)
}

@Composable
internal fun rememberPhotoScreenState(): PhotoScreenState = remember { PhotoScreenState() }

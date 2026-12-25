package com.ahbiyout.photocleaner

import android.app.Application
import com.ahbiyout.photocleaner.data.GifCreator
import com.ahbiyout.photocleaner.data.MetadataEditor
import com.ahbiyout.photocleaner.data.Mp4Creator
import com.ahbiyout.photocleaner.data.PhotoRepository
import com.ahbiyout.photocleaner.data.PhotoStore
import com.ahbiyout.photocleaner.data.TrashRepository
import com.ahbiyout.photocleaner.data.WorkspaceRepository

/**
 * 저장소들을 앱 생명주기 동안 한 번만 만들어 보유합니다.
 * Activity 재생성 시에도 같은 인스턴스를 재사용하고,
 * 생성기에는 Activity가 아닌 Application 컨텍스트를 전달합니다.
 */
class PhotoCleanerApp : Application() {

    val photoStore: PhotoStore by lazy { PhotoStore(this) }
    val photoRepository: PhotoRepository by lazy { PhotoRepository(this, photoStore) }
    val trashRepository: TrashRepository by lazy { TrashRepository(this) }
    val workspaceRepository: WorkspaceRepository by lazy { WorkspaceRepository(this) }
    val gifCreator: GifCreator by lazy { GifCreator(this) }
    val mp4Creator: Mp4Creator by lazy { Mp4Creator(this) }
    val metadataEditor: MetadataEditor by lazy { MetadataEditor(this) }
}

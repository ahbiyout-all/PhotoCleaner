package com.ahbiyout.photocleaner.data

/**
 * ContentResolver가 MIME 타입을 주지 않을 때 파일명 확장자로 추정합니다.
 * 휴지통/작업공간 복사본이 원본 형식을 잃지 않도록 사진·동영상 확장자를 모두 다룹니다.
 */
fun guessMimeType(name: String): String {
    val lower = name.lowercase()
    val ext = lower.substringAfterLast('.', "")
    return when {
        // 이미지
        ext == "png" -> "image/png"
        ext == "webp" -> "image/webp"
        ext == "heic" || ext == "heif" -> "image/heic"
        ext == "gif" -> "image/gif"
        // 동영상 (제조사 기본 카메라/가져온 파일 포함)
        ext == "mp4" || ext == "m4v" -> "video/mp4"
        ext == "mov" || ext == "qt" -> "video/quicktime"
        ext == "mkv" -> "video/x-matroska"
        ext == "webm" -> "video/webm"
        ext == "3gp" -> "video/3gpp"
        ext == "3g2" -> "video/3gpp2"
        ext == "avi" -> "video/x-msvideo"
        ext == "ts" || ext == "mts" || ext == "m2ts" -> "video/mp2t"
        ext == "wmv" || ext == "asf" -> "video/x-ms-wmv"
        // 알 수 없으면 기존 동작 유지(이미지로 간주)
        else -> "image/jpeg"
    }
}

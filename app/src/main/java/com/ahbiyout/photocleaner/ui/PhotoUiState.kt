package com.ahbiyout.photocleaner.ui

enum class SortMode(val label: String) {
    DATE_DESC("최신순"),
    SIZE_DESC("용량순"),
    DURATION_DESC("길이순"),
    NAME_ASC("이름순"),
    FORMAT_ASC("형식순")
}

enum class DateFilter(val label: String, val days: Long?) {
    ALL("전체기간", null),
    TODAY("오늘", 1),
    WEEK("7일", 7),
    MONTH("30일", 30)
}

enum class GroupFilter(val label: String) {
    ALL("모든 그룹"),
    EXACT("완전중복"),
    SIMILAR("유사")
}

enum class SizeFilter(val label: String, val minBytes: Long) {
    ALL("전체 크기", 0L),
    MB1("1MB+", 1_000_000L),
    MB5("5MB+", 5_000_000L),
    MB10("10MB+", 10_000_000L)
}

enum class BlurMode(val label: String) {
    ALL("선명도 전체"),
    BLURRY_ONLY("흐린 사진만"),
    SHARP_ONLY("선명한 사진만")
}

enum class MediaFilter(val label: String) {
    ALL("전체 미디어"),
    PHOTOS("사진만"),
    VIDEOS("동영상만")
}



const val BLUR_THRESHOLD = 600.0

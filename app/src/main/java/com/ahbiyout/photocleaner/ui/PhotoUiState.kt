package com.ahbiyout.photocleaner.ui

import androidx.annotation.StringRes
import com.ahbiyout.photocleaner.R

enum class SortMode(@StringRes val labelRes: Int) {
    DATE_DESC(R.string.sort_mode_date_desc),
    SIZE_DESC(R.string.sort_mode_size_desc),
    DURATION_DESC(R.string.sort_mode_duration_desc),
    NAME_ASC(R.string.sort_mode_name_asc),
    FORMAT_ASC(R.string.sort_mode_format_asc)
}

enum class DateFilter(@StringRes val labelRes: Int, val days: Long?) {
    ALL(R.string.date_filter_all, null),
    TODAY(R.string.date_filter_today, 1),
    WEEK(R.string.date_filter_week, 7),
    MONTH(R.string.date_filter_month, 30)
}

enum class GroupFilter(@StringRes val labelRes: Int) {
    ALL(R.string.group_filter_all),
    EXACT(R.string.group_filter_exact),
    SIMILAR(R.string.group_filter_similar)
}

enum class SizeFilter(@StringRes val labelRes: Int, val minBytes: Long) {
    ALL(R.string.size_filter_all, 0L),
    MB1(R.string.size_filter_1mb, 1_000_000L),
    MB5(R.string.size_filter_5mb, 5_000_000L),
    MB10(R.string.size_filter_10mb, 10_000_000L)
}

enum class BlurMode(@StringRes val labelRes: Int) {
    ALL(R.string.blur_mode_all),
    BLURRY_ONLY(R.string.blur_mode_blurry_only),
    SHARP_ONLY(R.string.blur_mode_sharp_only)
}

enum class MediaFilter(@StringRes val labelRes: Int) {
    ALL(R.string.media_filter_all),
    PHOTOS(R.string.media_filter_photos),
    VIDEOS(R.string.media_filter_videos)
}



const val BLUR_THRESHOLD = 600.0

package com.ahbiyout.photocleaner.data

import android.net.Uri

data class ExifInfo(
    val camera: String? = null,
    val dateTime: String? = null,
    val latitude: Double? = null,
    val longitude: Double? = null,
    val iso: String? = null,
    val aperture: String? = null,
    val exposure: String? = null
)

enum class MediaKind { IMAGE, VIDEO }

data class Photo(
    val id: Long,
    val uri: Uri,
    val name: String,
    val size: Long,
    val dateAdded: Long,
    val dateModified: Long,
    val dateTaken: Long,
    val width: Int,
    val height: Int,
    val bucket: String?,
    val sha256: String = "",
    val dHash: Long = 0L,
    val exif: ExifInfo = ExifInfo(),
    val blurScore: Double = -1.0,
    val mediaKind: MediaKind = MediaKind.IMAGE,
    val durationMs: Long = 0L,
    val mimeType: String = "",
    val dHash2: Long = 0L,
    val dHash3: Long = 0L,
    val dHash4: Long = 0L,
    val dHash5: Long = 0L
)

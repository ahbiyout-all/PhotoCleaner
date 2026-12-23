package com.ahbiyout.photocleaner.data

import android.content.ContentResolver
import android.net.Uri
import androidx.exifinterface.media.ExifInterface

object ExifReader {
    fun read(resolver: ContentResolver, uri: Uri): ExifInfo = try {
        resolver.openInputStream(uri)?.use { stream ->
            val exif = ExifInterface(stream)
            ExifInfo(
                camera = exif.getAttribute(ExifInterface.TAG_MODEL)?.takeIf { it.isNotBlank() },
                dateTime = exif.getAttribute(ExifInterface.TAG_DATETIME_ORIGINAL)
                    ?: exif.getAttribute(ExifInterface.TAG_DATETIME),
                iso = exif.getAttribute(ExifInterface.TAG_ISO_SPEED_RATINGS),
                aperture = exif.getAttribute(ExifInterface.TAG_F_NUMBER),
                exposure = exif.getAttribute(ExifInterface.TAG_EXPOSURE_TIME)
            )
        } ?: ExifInfo()
    } catch (e: Exception) {
        ExifInfo()
    }
}

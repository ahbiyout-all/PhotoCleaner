package com.ahbiyout.photocleaner.data

import android.content.ContentResolver
import android.net.Uri
import androidx.exifinterface.media.ExifInterface

object ExifReader {
    fun readEditable(resolver: ContentResolver, uri: Uri): MetadataFields = try {
        resolver.openInputStream(uri)?.use { stream ->
            val exif = ExifInterface(stream)
            val date = exif.getAttribute(ExifInterface.TAG_DATETIME_ORIGINAL)
                ?: exif.getAttribute(ExifInterface.TAG_DATETIME)
            MetadataFields(
                dateTime = MetadataDate.fromExif(date),
                description = exif.getAttribute(ExifInterface.TAG_IMAGE_DESCRIPTION).orEmpty(),
                cameraModel = exif.getAttribute(ExifInterface.TAG_MODEL).orEmpty()
            )
        } ?: MetadataFields()
    } catch (e: Exception) {
        MetadataFields()
    }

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

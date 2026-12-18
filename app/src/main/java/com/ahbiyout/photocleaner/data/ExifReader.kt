package com.ahbiyout.photocleaner.data

import android.content.ContentResolver
import android.net.Uri
import android.os.Build
import android.provider.MediaStore
import androidx.exifinterface.media.ExifInterface
import java.io.InputStream

object ExifReader {
    fun read(resolver: ContentResolver, uri: Uri): ExifInfo = try {
        openMediaStream(resolver, uri)?.use { stream ->
            val exif = ExifInterface(stream)
            val latLong = FloatArray(2)
            val hasLocation = exif.getLatLong(latLong)
            ExifInfo(
                camera = exif.getAttribute(ExifInterface.TAG_MODEL)?.takeIf { it.isNotBlank() },
                dateTime = exif.getAttribute(ExifInterface.TAG_DATETIME_ORIGINAL)
                    ?: exif.getAttribute(ExifInterface.TAG_DATETIME),
                latitude = if (hasLocation) latLong[0].toDouble() else null,
                longitude = if (hasLocation) latLong[1].toDouble() else null,
                iso = exif.getAttribute(ExifInterface.TAG_ISO_SPEED_RATINGS),
                aperture = exif.getAttribute(ExifInterface.TAG_F_NUMBER),
                exposure = exif.getAttribute(ExifInterface.TAG_EXPOSURE_TIME)
            )
        } ?: ExifInfo()
    } catch (e: Exception) {
        ExifInfo()
    }

    /**
     * Android 10(API 29)+에서는 MediaStore가 사진의 위치 EXIF를 기본적으로 감춥니다.
     * ACCESS_MEDIA_LOCATION이 허용되면 원본 스트림을 요청해 GPS를 읽고,
     * 거부되었거나 MediaStore URI가 아니면 일반 스트림으로 폴백합니다.
     * 폴백하면 위치만 비어 갈 뿐 카메라/촬영시각 등 나머지 EXIF는 그대로 읽힙니다.
     */
    private fun openMediaStream(resolver: ContentResolver, uri: Uri): InputStream? {
        if (Build.VERSION.SDK_INT >= Build.VERSION_CODES.Q &&
            uri.scheme == ContentResolver.SCHEME_CONTENT &&
            uri.authority == MediaStore.AUTHORITY
        ) {
            try {
                val original = MediaStore.setRequireOriginal(uri)
                return resolver.openInputStream(original)
            } catch (e: SecurityException) {
                // 위치 권한이 없으면 아래 일반 스트림으로 폴백
            } catch (e: Exception) {
                // 일부 제공자/제조사에서 지원하지 않는 경우도 폴백
            }
        }
        return resolver.openInputStream(uri)
    }
}

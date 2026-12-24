package com.ahbiyout.photocleaner.data

import java.io.File

/**
 * 인덱스 JSON 같은 작은 텍스트 파일을 임시 파일에 쓴 뒤 교체합니다.
 * 쓰는 도중 앱이 종료되어도 기존 파일이 잘린 채로 남지 않습니다.
 */
internal fun writeTextAtomically(file: File, text: String) {
    val target = file.absoluteFile
    val parent = target.parentFile
    if (parent != null && !parent.exists()) parent.mkdirs()
    val tmp = File(parent, target.name + ".tmp")
    try {
        tmp.writeText(text)
        if (!tmp.renameTo(target)) {
            target.delete()
            if (!tmp.renameTo(target)) {
                tmp.copyTo(target, overwrite = true)
                tmp.delete()
            }
        }
    } catch (e: Exception) {
        runCatching { tmp.delete() }
        throw e
    }
}

package com.mistbell.tavern.data.backup

import java.io.ByteArrayInputStream
import java.io.ByteArrayOutputStream
import java.util.zip.ZipEntry
import java.util.zip.ZipInputStream
import java.util.zip.ZipOutputStream

/**
 * ZIP 容器的基本动作。
 *
 * 单独一个文件：备份文件本身的事归 [BackupArchive]，
 * 怎么摆弄 ZIP 归这里，两边都不越界。
 */
internal object BackupContainer {
    /** ZIP 本地文件头的头四个字节。 */
    const val SIGNATURE = "PK\u0003\u0004"

    /** 备份文件与解压后内容的体积上限。超过就当损坏处理，不往内存里灌。 */
    const val MAX_ARCHIVE_BYTES = 64 * 1024 * 1024
    const val MAX_ENTRY_BYTES = 32 * 1024 * 1024
    const val MAX_ENTRIES = 4096

    /** 看头四个字节是不是 ZIP。 */
    fun looksLikeZip(bytes: ByteArray): Boolean =
        bytes.size >= SIGNATURE.length &&
            String(bytes, 0, SIGNATURE.length, Charsets.ISO_8859_1) == SIGNATURE

    /**
     * 解开 ZIP。
     *
     * 解压后的总量也有上限：压缩包可以很小，解开后很大。
     */
    fun unzip(bytes: ByteArray): Map<String, ByteArray> {
        val entries = mutableMapOf<String, ByteArray>()
        var total = 0
        ZipInputStream(ByteArrayInputStream(bytes)).use { zip ->
            while (true) {
                val entry = zip.nextEntry ?: break
                val content = zip.readBytes()
                total += content.size
                if (entries.size >= MAX_ENTRIES) {
                    throw BackupFormatException(BackupFailure.DAMAGED, "备份条目太多")
                }
                if (content.size > MAX_ENTRY_BYTES || total > MAX_ARCHIVE_BYTES) {
                    throw BackupFormatException(BackupFailure.TOO_LARGE, "备份文件太大")
                }
                entries[entry.name] = content
            }
        }
        return entries
    }

    /** 往压缩包里写一个条目。 */
    fun ZipOutputStream.writeEntry(
        name: String,
        bytes: ByteArray,
    ) {
        putNextEntry(ZipEntry(name))
        write(bytes)
        closeEntry()
    }

    /** 新建一个空压缩包。 */
    fun newOutput(): ByteArrayOutputStream = ByteArrayOutputStream()
}

package com.mistbell.tavern.data.backup

import com.mistbell.tavern.data.backup.BackupContainer.writeEntry
import kotlinx.serialization.json.Json
import java.io.IOException
import java.util.zip.ZipOutputStream

/**
 * 备份文件的读写。
 *
 * 容器是 ZIP：里面放三样东西——
 * - `manifest.json`：格式版本、导出时间、数据段摘要、每张立绘的摘要；
 * - `data.json`：全部结构化数据；
 * - `avatars/<立绘标识>.png`：立绘原图。
 *
 * 为什么不把立绘塞进 JSON：base64 会让体积涨三分之一，
 * 一张卡几百 KB，几十张卡就能撑到几十 MB。
 *
 * 条目名只当 map 的键用，不拼成文件路径：备份里的路径不能写到本机磁盘上。
 */
object BackupArchive {
    /** 当前格式版本。读到的版本对不上就拒绝，不猜。 */
    const val FORMAT_VERSION = 1

    const val MANIFEST_ENTRY = "manifest.json"
    const val DATA_ENTRY = "data.json"
    const val AVATAR_PREFIX = "avatars/"
    const val PNG_SUFFIX = ".png"
    const val MIME_TYPE = "application/zip"

    private val json =
        Json {
            encodeDefaults = true
            ignoreUnknownKeys = true
        }

    /**
     * 写出一份备份。
     *
     * [portraits] 的键是立绘标识，值是 PNG 字节。清单里的摘要就是这些字节的 SHA-256。
     */
    fun write(
        payload: BackupPayload,
        portraits: Map<String, ByteArray>,
        exportedAt: Long,
        appVersion: String,
    ): ByteArray {
        val data = json.encodeToString(BackupPayload.serializer(), payload).encodeToByteArray()
        val entries =
            portraits.keys.sorted().map { key ->
                BackupAvatarEntry(AVATAR_PREFIX + key + PNG_SUFFIX, BackupDigests.hex(portraits.getValue(key)))
            }
        val manifest =
            BackupManifest(
                formatVersion = FORMAT_VERSION,
                exportedAt = exportedAt,
                appVersion = appVersion,
                dataSha256 = BackupDigests.hex(data),
                avatars = entries,
            )
        val manifestBytes = json.encodeToString(BackupManifest.serializer(), manifest).encodeToByteArray()
        val output = BackupContainer.newOutput()
        ZipOutputStream(output).use { zip ->
            zip.writeEntry(MANIFEST_ENTRY, manifestBytes)
            zip.writeEntry(DATA_ENTRY, data)
            for (key in portraits.keys.sorted()) {
                zip.writeEntry(AVATAR_PREFIX + key + PNG_SUFFIX, portraits.getValue(key))
            }
        }
        return output.toByteArray()
    }

    /**
     * 读一份备份。
     *
     * 顺序：先看是不是 ZIP，再看版本，再对摘要，最后查内容自洽。
     * 任何一步不过都返回失败原因，一个字节都不往库里写。
     */
    fun read(bytes: ByteArray): BackupReadResult =
        try {
            BackupReadResult.Ok(readArchive(bytes))
        } catch (failure: BackupFormatException) {
            BackupReadResult.Failed(failure.reason, failure.message)
        } catch (ignored: IOException) {
            BackupReadResult.Failed(BackupFailure.NOT_A_BACKUP, "这不是备份文件")
        }

    /**
     * 按顺序检查备份的每一层。
     *
     * 检查不过就抛 [BackupFormatException]：原因与一句人话都在异常里，
     * 上层统一翻译成界面上的提示。
     */
    private fun readArchive(bytes: ByteArray): BackupArchiveData {
        val entries = readEntries(bytes)
        val manifest = readManifest(entries)
        checkVersion(manifest)
        val payload = readPayload(entries, manifest)
        val portraits = readPortraits(entries, manifest)
        BackupValidator.validate(payload)
        return BackupArchiveData(manifest, payload, portraits)
    }

    private fun readEntries(bytes: ByteArray): Map<String, ByteArray> {
        if (!BackupContainer.looksLikeZip(bytes)) {
            throw BackupFormatException(BackupFailure.NOT_A_BACKUP, "这不是备份文件")
        }
        return BackupContainer.unzip(bytes)
    }

    private fun readManifest(entries: Map<String, ByteArray>): BackupManifest {
        val bytes =
            entries[MANIFEST_ENTRY]
                ?: throw BackupFormatException(BackupFailure.MISSING_PART, "备份里没有清单")
        return decode(bytes) { json.decodeFromString(BackupManifest.serializer(), it) }
            ?: throw BackupFormatException(BackupFailure.DAMAGED, "清单读不出来")
    }

    private fun checkVersion(manifest: BackupManifest) {
        if (manifest.formatVersion != FORMAT_VERSION) {
            throw BackupFormatException(
                BackupFailure.UNSUPPORTED_VERSION,
                "备份格式版本是 " + manifest.formatVersion + "，当前只支持 " + FORMAT_VERSION,
            )
        }
    }

    private fun readPayload(
        entries: Map<String, ByteArray>,
        manifest: BackupManifest,
    ): BackupPayload {
        val dataBytes =
            entries[DATA_ENTRY]
                ?: throw BackupFormatException(BackupFailure.MISSING_PART, "备份里没有数据")
        if (BackupDigests.hex(dataBytes) != manifest.dataSha256) {
            throw BackupFormatException(BackupFailure.DAMAGED, "数据摘要对不上，文件可能损坏")
        }
        return decodePayload(dataBytes)
    }

    private fun decodePayload(bytes: ByteArray): BackupPayload =
        decode(bytes) { json.decodeFromString(BackupPayload.serializer(), it) }
            ?: throw BackupFormatException(BackupFailure.DAMAGED, "数据读不出来")

    /**
     * 读立绘。条目不在或摘要对不上都算损坏。
     */
    private fun readPortraits(
        entries: Map<String, ByteArray>,
        manifest: BackupManifest,
    ): Map<String, ByteArray> {
        val portraits = mutableMapOf<String, ByteArray>()
        for (entry in manifest.avatars) {
            val content =
                entries[entry.name]
                    ?: throw BackupFormatException(BackupFailure.MISSING_PART, "备份里少了 " + entry.name)
            if (BackupDigests.hex(content) != entry.sha256) {
                throw BackupFormatException(BackupFailure.DAMAGED, entry.name + " 摘要对不上，文件可能损坏")
            }
            val key = entry.name.removePrefix(AVATAR_PREFIX).removeSuffix(PNG_SUFFIX)
            portraits[key] = content
        }
        return portraits
    }

    private fun <T> decode(
        bytes: ByteArray,
        parser: (String) -> T,
    ): T? = runCatching { parser(bytes.decodeToString()) }.getOrNull()
}

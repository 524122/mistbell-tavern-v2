package com.mistbell.tavern.data.interop

import java.io.ByteArrayOutputStream
import java.util.Base64
import java.util.zip.CRC32

/**
 * PNG 块的底层读写：签名、块头、CRC、tEXt 正文编码。
 *
 * 为什么单独放一个文件：PngCodec（占位图 + 读文本块）与 PngTextRewriter（在原图上换文本块）
 * 都要用同一套块读写。分开放既避免两处各写一份 CRC，也让两个对象的函数数量都在 detekt 阈值内。
 */
internal object PngChunks {
    const val IHDR = "IHDR"
    const val TEXT = "tEXt"
    const val IDAT = "IDAT"
    const val IEND = "IEND"

    /** 带文本的块类型：卡数据可能出现在其中任何一种里。 */
    val TEXT_TYPES = setOf(TEXT, "iTXt", "zTXt")

    const val INT_BYTES = 4
    const val HEADER_BYTES = 8

    private const val SIGNATURE_TEXT = "\u0089PNG\r\n\u001A\n"
    private const val BYTE_MASK = 0xFF
    private const val SHIFT_8 = 8
    private const val KEYWORD_SEPARATOR: Byte = 0

    val signature: ByteArray = SIGNATURE_TEXT.toByteArray(Charsets.ISO_8859_1)

    /** 是不是 PNG：只看签名。 */
    fun hasSignature(bytes: ByteArray): Boolean {
        return bytes.size >= signature.size && signature.indices.all { bytes[it] == signature[it] }
    }

    fun readInt(
        bytes: ByteArray,
        offset: Int,
    ): Int {
        var value = 0
        for (index in 0 until INT_BYTES) {
            val byte = bytes[offset + index].toInt() and BYTE_MASK
            value = (value shl SHIFT_8) or byte
        }
        return value
    }

    fun writeInt(
        out: ByteArrayOutputStream,
        value: Int,
    ) {
        for (index in 0 until INT_BYTES) {
            val shift = (INT_BYTES - 1 - index) * SHIFT_8
            out.write((value ushr shift) and BYTE_MASK)
        }
    }

    fun writeChunk(
        out: ByteArrayOutputStream,
        type: String,
        data: ByteArray,
    ) {
        writeInt(out, data.size)
        val typeBytes = type.toByteArray(Charsets.ISO_8859_1)
        out.write(typeBytes)
        out.write(data)
        val crc = CRC32()
        crc.update(typeBytes)
        crc.update(data)
        writeInt(out, crc.value.toInt())
    }

    /**
     * tEXt 数据：关键词 + NUL + base64(正文的 UTF-8)。
     *
     * 正文必须 base64：酒馆的 character-card-parser 读写 `chara` / `ccv3` 时都是
     * `Buffer.from(text, 'base64')`，写明文进去它解出来是垃圾，卡会导不进去。
     */
    fun textChunk(
        keyword: String,
        text: String,
    ): ByteArray {
        val encoded = Base64.getEncoder().encodeToString(text.toByteArray(Charsets.UTF_8))
        val keywordBytes = keyword.toByteArray(Charsets.ISO_8859_1)
        val encodedBytes = encoded.toByteArray(Charsets.ISO_8859_1)
        return keywordBytes + byteArrayOf(KEYWORD_SEPARATOR) + encodedBytes
    }

    /**
     * 块数据里到第一个 NUL 为止的关键词（tEXt / iTXt / zTXt 的关键词都在最前面）。
     *
     * 不整块拷贝：IDAT 有几百 KB，为了认关键词复制一遍不值。认不出就返回空串。
     */
    fun keywordAt(
        bytes: ByteArray,
        dataStart: Int,
        length: Int,
    ): String {
        val end = dataStart + length
        var separator = -1
        var index = dataStart
        while (index < end && separator < 0) {
            if (bytes[index] == KEYWORD_SEPARATOR) separator = index
            index++
        }
        val keywordLength = separator - dataStart
        return if (keywordLength > 0) String(bytes, dataStart, keywordLength, Charsets.ISO_8859_1) else ""
    }
}

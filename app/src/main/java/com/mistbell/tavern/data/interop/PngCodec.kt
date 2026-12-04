package com.mistbell.tavern.data.interop

import java.io.ByteArrayOutputStream
import java.util.zip.CRC32
import java.util.zip.Deflater

/**
 * 最小 PNG 编解码：只认签名、IHDR、tEXt、IDAT、IEND。
 *
 * 角色卡只需要在 PNG 里塞两段 tEXt 文本，所以按 PNG 规范自己实现，
 * 不引额外依赖（licenseGuard 只扫得到 Gradle 依赖，参考纪律也要求格式自己写）。
 */
object PngCodec {
    private const val SIGNATURE_TEXT = "\u0089PNG\r\n\u001A\n"
    private const val CHUNK_IHDR = "IHDR"
    private const val CHUNK_TEXT = "tEXt"
    private const val CHUNK_IDAT = "IDAT"
    private const val CHUNK_IEND = "IEND"

    private const val BYTE_MASK = 0xFF
    private const val SHIFT_8 = 8
    private const val INT_BYTE_COUNT = 4
    private const val CHUNK_HEADER_BYTES = 8
    private const val BYTES_PER_PIXEL = 3
    private const val BIT_DEPTH = 8
    private const val COLOR_TYPE_TRUE_COLOR = 2
    private const val COMPRESSION_NONE = 0
    private const val FILTER_NONE = 0
    private const val INTERLACE_NONE = 0
    private const val FILTER_BYTE = 0
    private const val IMAGE_SIZE = 64
    private const val BASE_TONE = 120
    private const val TONE_MASK = 0x3F
    private const val BUFFER_SIZE = 8192

    private val signature = SIGNATURE_TEXT.toByteArray(Charsets.ISO_8859_1)

    /**
     * 写一张 PNG：灰度占位图 + 若干 tEXt 文本。
     *
     * 块序遵循酒馆的 character-card-parser 策略：`chara` 在前、`ccv3` 在后。
     */
    fun write(
        textChunks: List<Pair<String, String>>,
        seed: Int,
    ): ByteArray {
        val out = ByteArrayOutputStream()
        out.write(signature)
        writeChunk(out, CHUNK_IHDR, header(IMAGE_SIZE, IMAGE_SIZE))
        textChunks.forEach { (keyword, text) -> writeChunk(out, CHUNK_TEXT, textChunk(keyword, text)) }
        writeChunk(out, CHUNK_IDAT, compressedImage(seed))
        writeChunk(out, CHUNK_IEND, ByteArray(0))
        return out.toByteArray()
    }

    /**
     * 读 PNG 里的 tEXt 文本。返回按块序排列的 Map（LinkedHashMap 保持插入序）。
     *
     * 不是 PNG 就返回空 Map——导入器据此判定"这不是卡"。
     */
    fun readTextChunks(bytes: ByteArray): Map<String, String> {
        val valid = bytes.size >= signature.size && signature.indices.all { bytes[it] == signature[it] }
        if (!valid) return emptyMap()
        val result = LinkedHashMap<String, String>()
        var offset = signature.size
        var finished = false
        while (!finished && offset + CHUNK_HEADER_BYTES <= bytes.size) {
            val chunk = readChunk(bytes, offset)
            if (chunk == null) {
                finished = true
            } else {
                chunk.text?.let { text -> result[text.first] = text.second }
                finished = chunk.type == CHUNK_IEND
                offset = chunk.nextOffset
            }
        }
        return result
    }

    private fun readChunk(
        bytes: ByteArray,
        offset: Int,
    ): Chunk? {
        val length = readInt(bytes, offset)
        val type = String(bytes, offset + INT_BYTE_COUNT, INT_BYTE_COUNT, Charsets.ISO_8859_1)
        val dataStart = offset + CHUNK_HEADER_BYTES
        if (length < 0 || dataStart + length > bytes.size) return null
        var text: Pair<String, String>? = null
        if (type == CHUNK_TEXT) {
            val data = bytes.copyOfRange(dataStart, dataStart + length)
            val separator = data.indexOf(0)
            if (separator > 0) {
                val keyword = String(data, 0, separator, Charsets.ISO_8859_1)
                val body = String(data, separator + 1, data.size - separator - 1, Charsets.UTF_8)
                text = keyword to body
            }
        }
        return Chunk(type, text, dataStart + length + INT_BYTE_COUNT)
    }

    private fun textChunk(
        keyword: String,
        text: String,
    ): ByteArray =
        keyword.toByteArray(Charsets.ISO_8859_1) +
            byteArrayOf(0) +
            text.toByteArray(Charsets.UTF_8)

    private fun header(
        width: Int,
        height: Int,
    ): ByteArray {
        val data = ByteArrayOutputStream()
        writeInt(data, width)
        writeInt(data, height)
        data.write(BIT_DEPTH)
        data.write(COLOR_TYPE_TRUE_COLOR)
        data.write(COMPRESSION_NONE)
        data.write(FILTER_NONE)
        data.write(INTERLACE_NONE)
        return data.toByteArray()
    }

    private fun compressedImage(seed: Int): ByteArray {
        val tone = BASE_TONE + (seed and TONE_MASK)
        val row = ByteArray(1 + IMAGE_SIZE * BYTES_PER_PIXEL)
        row[0] = FILTER_BYTE.toByte()
        for (index in 0 until IMAGE_SIZE) {
            val offset = 1 + index * BYTES_PER_PIXEL
            row[offset] = tone.toByte()
            row[offset + 1] = tone.toByte()
            row[offset + 2] = tone.toByte()
        }
        val raw = ByteArray(row.size * IMAGE_SIZE)
        for (line in 0 until IMAGE_SIZE) {
            System.arraycopy(row, 0, raw, line * row.size, row.size)
        }
        val deflater = Deflater()
        deflater.setInput(raw)
        deflater.finish()
        val out = ByteArrayOutputStream()
        val buffer = ByteArray(BUFFER_SIZE)
        while (!deflater.finished()) {
            out.write(buffer, 0, deflater.deflate(buffer))
        }
        deflater.end()
        return out.toByteArray()
    }

    private fun writeChunk(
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

    private fun writeInt(
        out: ByteArrayOutputStream,
        value: Int,
    ) {
        for (index in 0 until INT_BYTE_COUNT) {
            val shift = (INT_BYTE_COUNT - 1 - index) * SHIFT_8
            out.write((value ushr shift) and BYTE_MASK)
        }
    }

    private fun readInt(
        bytes: ByteArray,
        offset: Int,
    ): Int {
        var value = 0
        for (index in 0 until INT_BYTE_COUNT) {
            val byte = bytes[offset + index].toInt() and BYTE_MASK
            value = (value shl SHIFT_8) or byte
        }
        return value
    }

    private data class Chunk(
        val type: String,
        val text: Pair<String, String>?,
        val nextOffset: Int,
    )
}

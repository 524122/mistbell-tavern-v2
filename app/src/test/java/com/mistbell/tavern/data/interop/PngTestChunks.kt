package com.mistbell.tavern.data.interop

import java.io.ByteArrayOutputStream
import java.util.zip.CRC32

/**
 * 测试用：按 PNG 规范手工拼一张最小 PNG，以及把 tEXt 正文原样取出来。
 *
 * 为什么要手工拼：修好编码之后 PngCodec.write 只会写 base64，
 * 想构造"酒馆那样写 base64 的卡"和"旧版本写明文的卡"两种输入，只能绕过它自己拼。
 */

private val SIGNATURE = byteArrayOf(0x89.toByte(), 0x50, 0x4E, 0x47, 0x0D, 0x0A, 0x1A, 0x0A)

private const val CHUNK_HEADER_BYTES = 8
private const val CRC_BYTES = 4
private const val INT_BYTES = 4
private const val BIT_DEPTH = 8
private const val COLOR_TYPE_TRUE_COLOR = 2
private const val NO_COMPRESSION = 0
private const val FILTER_NONE = 0
private const val INTERLACE_NONE = 0

/** 一张只带一个 tEXt 块的 PNG；正文按 UTF-8 写（base64 是 ASCII，不受影响）。 */
internal fun pngWithTextChunk(
    keyword: String,
    body: String,
): ByteArray {
    val out = ByteArrayOutputStream()
    out.write(SIGNATURE)
    writeChunk(out, "IHDR", ByteArray(13))
    val text = keyword.toByteArray(Charsets.ISO_8859_1) + byteArrayOf(0) + body.toByteArray(Charsets.UTF_8)
    writeChunk(out, "tEXt", text)
    writeChunk(out, "IDAT", byteArrayOf(0x78, 0x9C.toByte()))
    writeChunk(out, "IEND", ByteArray(0))
    return out.toByteArray()
}

/**
 * 在现有字节后面再接一个只有长度和类型、没有数据和 CRC 的块头。
 * 用来造“长度字段大到 Int 相加会回绕”的损坏 PNG。
 */
internal fun withChunkHeader(
    bytes: ByteArray,
    length: Int,
    type: String,
): ByteArray {
    val out = ByteArrayOutputStream()
    out.write(bytes)
    writeInt(out, length)
    out.write(type.toByteArray(Charsets.ISO_8859_1))
    return out.toByteArray()
}

/** 按给定块序拼一张 PNG：块数据原样写，测试要把"图像 + 其他文本块 + 卡数据块"混在一起时用它。 */
internal fun pngWithRawChunks(chunks: List<Pair<String, ByteArray>>): ByteArray {
    val out = ByteArrayOutputStream()
    out.write(SIGNATURE)
    chunks.forEach { (type, data) -> writeChunk(out, type, data) }
    return out.toByteArray()
}

/** 13 字节的 IHDR：宽高 + 位深 8 + 真彩色 + 不压缩、不隔行。 */
internal fun headerChunk(
    width: Int,
    height: Int,
): ByteArray {
    val out = ByteArrayOutputStream()
    writeInt(out, width)
    writeInt(out, height)
    out.write(BIT_DEPTH)
    out.write(COLOR_TYPE_TRUE_COLOR)
    out.write(NO_COMPRESSION)
    out.write(FILTER_NONE)
    out.write(INTERLACE_NONE)
    return out.toByteArray()
}

/** 文本块的数据：关键词 + NUL + 正文（按 ISO-8859-1 写，测试里只放 ASCII）。 */
internal fun textChunkData(
    keyword: String,
    body: String,
): ByteArray = keyword.toByteArray(Charsets.ISO_8859_1) + byteArrayOf(0) + body.toByteArray(Charsets.ISO_8859_1)

/** 走一遍块：按出现顺序给出（类型, 数据）。 */
internal fun chunksOf(bytes: ByteArray): List<Pair<String, ByteArray>> {
    val result = mutableListOf<Pair<String, ByteArray>>()
    var offset = SIGNATURE.size
    var finished = false
    while (!finished && offset + CHUNK_HEADER_BYTES <= bytes.size) {
        val length = readInt(bytes, offset)
        val type = String(bytes, offset + INT_BYTES, INT_BYTES, Charsets.ISO_8859_1)
        val dataStart = offset + CHUNK_HEADER_BYTES
        if (length < 0 || dataStart + length > bytes.size) break
        result += type to bytes.copyOfRange(dataStart, dataStart + length)
        offset = dataStart + length + CRC_BYTES
        finished = type == "IEND"
    }
    return result
}

/** IHDR 里的宽高（IHDR 必须是第一块，数据紧跟在签名 + 块头之后）。 */
internal fun ihdrSize(bytes: ByteArray): Pair<Int, Int> {
    val dataStart = SIGNATURE.size + CHUNK_HEADER_BYTES
    return readInt(bytes, dataStart) to readInt(bytes, dataStart + INT_BYTES)
}

/** tEXt 正文在磁盘上的原样：按 ISO-8859-1 还原，base64 长什么样这里就长什么样。 */
internal fun rawTextBodies(bytes: ByteArray): Map<String, String> {
    val result = LinkedHashMap<String, String>()
    var offset = SIGNATURE.size
    var finished = false
    while (!finished && offset + CHUNK_HEADER_BYTES <= bytes.size) {
        val length = readInt(bytes, offset)
        val type = String(bytes, offset + 4, 4, Charsets.ISO_8859_1)
        val dataStart = offset + CHUNK_HEADER_BYTES
        if (length < 0 || dataStart + length > bytes.size) break
        if (type == "tEXt") {
            val data = bytes.copyOfRange(dataStart, dataStart + length)
            val separator = data.indexOf(0)
            if (separator > 0) {
                val keyword = String(data, 0, separator, Charsets.ISO_8859_1)
                result[keyword] = String(data, separator + 1, data.size - separator - 1, Charsets.ISO_8859_1)
            }
        }
        offset = dataStart + length + CRC_BYTES
        finished = type == "IEND"
    }
    return result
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
    for (index in 0 until 4) {
        val shift = (3 - index) * 8
        out.write((value ushr shift) and 0xFF)
    }
}

private fun readInt(
    bytes: ByteArray,
    offset: Int,
): Int {
    var value = 0
    for (index in 0 until 4) {
        value = (value shl 8) or (bytes[offset + index].toInt() and 0xFF)
    }
    return value
}
